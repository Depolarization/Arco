// arco-auth · Supabase Edge Function（T17 阶段2 / P1）
// 契约：POST /functions/v1/arco-auth  body { cookieToken, accountId, gameUid, version?, platform? }
//   200 → { token, expiresAt }   4xx → { error: "<短码>" }
// 验证链：cookieToken+accountId 调米哈游 getUserGameRolesByCookie → 校验 gameUid 归属 → ES256 自签 JWT。
// 🔴 纪律：凭据（cookieToken/accountId/请求体）绝不落日志与响应；上游 5s 超时且不重试；60s 防重放缓存。
//
// 匿名使用统计（2026-10-15 用户批准「轻量统计」）：
//   · 仅在**新鲜验证路径**上计一次数（缓存命中不计，避免 60s 防重放把数字吹大）：
//     成功 → kind='auth_ok' + uid_hash；失败（米哈游拒/归属不符）→ kind='auth_fail'（不带 uid_hash）。
//   · uid_hash = HMAC-SHA256(ARCO_USAGE_SALT, gameUid) 前 16 位；**盐缺失则退化为空串**
//     （只统计总量与版本分布，绝不落无盐 hash——9 位 uid 的裸 sha256 可秒级爆破）。
//   · 写入走 arco_usage_bump RPC（service_role），1.5s 超时、失败静默 —— 🔴 统计绝不阻断鉴权主流程。
//   · 需要的环境变量：ARCO_USAGE_SALT（可选，缺失则 DAU 维度不可得）。

// 直写 npm: 完整 specifier（edge runtime 对 deno.json import map 的支持历史上不稳定，避免部署期意外）
import { SignJWT, importPKCS8 } from "npm:jose@5.9.6";

// ---- 常量（可调） ----
const TOKEN_TTL_SECONDS = 12 * 60 * 60; // exp 默认 12h
const UPSTREAM_TIMEOUT_MS = 5_000; // 5s 超时，失败不重试
const REPLAY_CACHE_TTL_MS = 60_000; // 同一 (accountId+gameUid) 60s 内复用结果
const MAX_BODY_BYTES = 4_096; // 请求体上限（方案 §5.1：本接口只需三个短字符串）
const MIHOYO_ROLES_URL =
  "https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn";
const JWT_AUD = "authenticated"; // Supabase 角色口径：aud=authenticated
const JWT_ROLE = "authenticated";
const USAGE_RPC_PATH = "/rest/v1/rpc/arco_usage_bump"; // 匿名计数（service_role）
const USAGE_TIMEOUT_MS = 1_500; // 计数超时上限：绝不让统计拖慢鉴权

// ---- 错误码（响应体只出现短码，不含任何凭据） ----
const ERR_BAD_REQUEST = "bad_request"; // 请求体无效
const ERR_VERIFY_FAILED = "mihoyo_verify_failed"; // 凭据验证失败（含上游不可达/非零 retcode）
const ERR_NOT_OWNED = "game_uid_not_owned"; // gameUid 不属于该账号（核心拒绝分支）
const ERR_CONFIG_MISSING = "server_config_missing"; // 服务端配置缺失（私钥/kid 环境变量）

type CachedResult =
  | { kind: "ok"; token: string; expiresAt: number }
  | { kind: "err"; code: string };

// 模块级内存缓存（Edge Function 实例内存，够用；跨实例不共享 = 最坏多打一次上游）
const replayCache = new Map<string, { expireAtMs: number; result: CachedResult }>();

function jsonResponse(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

// gameUid 打码：只输出 sha256 前 8 位，绝不输出原值以外的可关联信息
async function maskGameUid(gameUid: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(gameUid));
  const hex = Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
  return hex.slice(0, 8);
}

async function cacheKey(accountId: string, gameUid: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${accountId}|${gameUid}`));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("").slice(0, 32);
}

function cacheGet(key: string): CachedResult | undefined {
  const hit = replayCache.get(key);
  if (!hit) return undefined;
  if (Date.now() >= hit.expireAtMs) {
    replayCache.delete(key);
    return undefined;
  }
  return hit.result;
}

function cacheSet(key: string, result: CachedResult): void {
  // 机会性清扫：防止长期运行后过期条目堆积（内存滥用兜底）
  if (replayCache.size > 1000) {
    const now = Date.now();
    for (const [k, v] of replayCache) if (now >= v.expireAtMs) replayCache.delete(k);
  }
  replayCache.set(key, { expireAtMs: Date.now() + REPLAY_CACHE_TTL_MS, result });
}

// ---- 匿名使用统计（轻量；失败静默，绝不阻断鉴权） ----

/**
 * uid_hash = HMAC-SHA256(ARCO_USAGE_SALT, gameUid) 前 16 位十六进制。
 * 🔴 盐缺失 ⇒ 返回空串（只统计总量与版本分布）：**绝不回退到无盐 hash** ——
 *    game_uid 是 9–10 位数字，裸 sha256 可被秒级枚举反推。
 */
async function usageUidHash(gameUid: string): Promise<string> {
  const salt = Deno.env.get("ARCO_USAGE_SALT") ?? "";
  if (!salt) return "";
  try {
    const key = await crypto.subtle.importKey(
      "raw",
      new TextEncoder().encode(salt),
      { name: "HMAC", hash: "SHA-256" },
      false,
      ["sign"],
    );
    const mac = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(gameUid));
    return Array.from(new Uint8Array(mac), (b) => b.toString(16).padStart(2, "0")).join("").slice(0, 16);
  } catch {
    return "";
  }
}

/** 计数 +1（arco_usage_bump RPC，service_role）。任何失败都静默 —— 统计不是鉴权的前置条件。 */
async function bumpUsage(
  kind: "auth_ok" | "auth_fail",
  uidHash: string,
  version: string,
  platform: string,
): Promise<void> {
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!url || !serviceKey) return; // 环境变量缺失（本地/自托管）⇒ 跳过，不报错
  try {
    await fetch(`${url}${USAGE_RPC_PATH}`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "apikey": serviceKey,
        "Authorization": `Bearer ${serviceKey}`,
      },
      body: JSON.stringify({
        p_kind: kind,
        p_uid_hash: uidHash,
        p_version: version,
        p_platform: platform,
      }),
      signal: AbortSignal.timeout(USAGE_TIMEOUT_MS),
    });
  } catch {
    // 统计失败一律忽略（超时/网络/权限），鉴权结果照常返回
  }
}

// ---- 请求体校验 ----
/** 统计字段白名单化：只留 [A-Za-z0-9._-]，超长截断；异常输入**降级为空串**而不是拒绝请求（统计不该挡登录）。 */
function sanitizeStat(raw: unknown, maxLen: number): string {
  if (typeof raw !== "string") return "";
  return raw.trim().replace(/[^A-Za-z0-9._-]/g, "").slice(0, maxLen);
}

function validateBody(
  raw: unknown,
): { cookieToken: string; accountId: string; gameUid: string; version: string; platform: string } | null {
  if (typeof raw !== "object" || raw === null || Array.isArray(raw)) return null;
  const b = raw as Record<string, unknown>;
  const cookieToken = typeof b.cookieToken === "string" ? b.cookieToken.trim() : "";
  const accountId = typeof b.accountId === "string" ? b.accountId.trim() : "";
  const gameUid = typeof b.gameUid === "string" ? b.gameUid.trim() : "";
  // 宽松但有界：cookie_token 实际约 48 字符；上下界防超长注入与空值
  if (cookieToken.length < 8 || cookieToken.length > 256) return null;
  if (!/^\d{6,20}$/.test(accountId)) return null;
  if (!/^\d{6,12}$/.test(gameUid)) return null; // 方案 §4.2 伪代码同口径
  return {
    cookieToken,
    accountId,
    gameUid,
    version: sanitizeStat(b.version, 32), // 旧客户端不带 ⇒ ''
    platform: sanitizeStat(b.platform, 16), // 旧客户端不带 ⇒ ''
  };
}

type UpstreamResult = { ok: true; roles: Array<Record<string, unknown>> } | { ok: false; code: string };

// ---- 米哈游验证（纯 GET，无签名；5s 超时；不重试） ----
async function verifyRolesWithMihoyo(cookieToken: string, accountId: string): Promise<UpstreamResult> {
  let resp: Response;
  try {
    resp = await fetch(MIHOYO_ROLES_URL, {
      method: "GET",
      headers: {
        // 工程内实测（.task/progress/T2b.md / 方案 §4.2）：cookie_token/account_id 两枚即可，无 DS 签名
        "Cookie": `account_id=${accountId}; cookie_token=${cookieToken}`,
        "Accept": "application/json",
      },
      signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS), // 超时即失败，绝不重试（防放大器）
    });
  } catch {
    // 网络错误 / 超时 / DNS 失败，一律归「验证失败」；异常消息可能含 URL，不打
    return { ok: false, code: ERR_VERIFY_FAILED };
  }
  if (!resp.ok) return { ok: false, code: ERR_VERIFY_FAILED };

  let data: { retcode?: number; message?: string; data?: { list?: unknown } };
  try {
    data = await resp.json();
  } catch {
    return { ok: false, code: ERR_VERIFY_FAILED };
  }

  if (data.retcode !== 0) {
    // 🔴 显式区分「不属于该账号」类返回：retcode/message 含 not_owned / game_uid 标识时单独归类，
    // 不得笼统当验证失败。实际触发该分支的官方 retcode 取值未实测 → 见 C2.md 现场验证清单。
    const sig = `${data.retcode ?? ""} ${data.message ?? ""}`.toLowerCase();
    if (sig.includes("not_owned") || sig.includes("game_uid")) {
      return { ok: false, code: ERR_NOT_OWNED };
    }
    return { ok: false, code: ERR_VERIFY_FAILED };
  }
  const list = Array.isArray(data.data?.list) ? data.data!.list as Array<Record<string, unknown>> : [];
  return { ok: true, roles: list };
}

// 归属校验：retcode 0 且角色列表命中 gameUid 才算通过
function rolesContainUid(roles: Array<Record<string, unknown>>, gameUid: string): boolean {
  return roles.some((r) => {
    if (String(r.game_uid ?? "") !== gameUid) return false;
    // game_biz 若下发则必须匹配 hk4e_cn；未下发不否决（上游查询已按 game_biz 过滤）
    const biz = r.game_biz;
    return biz === undefined || biz === null || biz === "hk4e_cn";
  });
}

// ---- JWT 签发（ES256 非对称；🔴 禁 HS256） ----
function normalizePem(envValue: string): string | null {
  const v = envValue.trim();
  if (v.startsWith("-----BEGIN")) {
    // 兼容单行 PEM 里 \n 被写成字面量 "\\n" 的情况
    return v.includes("\\n") ? v.replace(/\\n/g, "\n") : v;
  }
  // 兼容整份 PEM 先做 base64 再塞进环境变量的情况
  try {
    const decoded = atob(v);
    return decoded.includes("-----BEGIN") ? decoded : null;
  } catch {
    return null;
  }
}

async function signToken(gameUid: string): Promise<{ token: string; expiresAt: number } | { code: string }> {
  const privateKeyPem = Deno.env.get("ARCO_JWT_PRIVATE_KEY") ?? "";
  const kid = Deno.env.get("ARCO_JWT_KID") ?? "";
  if (!privateKeyPem || !kid) return { code: ERR_CONFIG_MISSING }; // 🔴 配置缺失 → 错误码，禁止 panic

  const pem = normalizePem(privateKeyPem);
  if (!pem) return { code: ERR_CONFIG_MISSING };

  let key: Awaited<ReturnType<typeof importPKCS8>>;
  try {
    key = await importPKCS8(pem, "ES256");
  } catch {
    return { code: ERR_CONFIG_MISSING }; // key 格式/算法不符也是配置问题；异常消息可能含材料，不打
  }

  const iat = Math.floor(Date.now() / 1000);
  const expiresAt = iat + TOKEN_TTL_SECONDS;
  const builder = new SignJWT({ role: JWT_ROLE })
    .setProtectedHeader({ alg: "ES256", kid, typ: "JWT" })
    .setSubject(`u${gameUid}`)
    .setAudience(JWT_AUD)
    .setIssuedAt(iat)
    .setExpirationTime(expiresAt);

  // iss 是否被网关要求未定（见 C2.md）；提供可选环境变量，未设置则不带
  const iss = Deno.env.get("ARCO_JWT_ISSUER");
  if (iss) builder.setIssuer(iss);

  try {
    const token = await builder.sign(key);
    return { token, expiresAt };
  } catch {
    return { code: ERR_CONFIG_MISSING };
  }
}

// ---- 入口 ----
Deno.serve(async (req: Request): Promise<Response> => {
  try {
    if (req.method !== "POST") {
      return jsonResponse(405, { error: ERR_BAD_REQUEST });
    }

    const buf = await req.arrayBuffer();
    if (buf.byteLength > MAX_BODY_BYTES) {
      return jsonResponse(400, { error: ERR_BAD_REQUEST });
    }
    let body: unknown;
    try {
      body = JSON.parse(new TextDecoder().decode(buf));
    } catch {
      return jsonResponse(400, { error: ERR_BAD_REQUEST });
    }
    const input = validateBody(body);
    if (!input) {
      return jsonResponse(400, { error: ERR_BAD_REQUEST });
    }
    const { cookieToken, accountId, gameUid, version, platform } = input;
    const uidMask = await maskGameUid(gameUid); // 日志只允许打这一级信息

    // 60s 防重放：同 (accountId, gameUid) 命中 → 直接复用上次结果，不再打米哈游
    const ck = await cacheKey(accountId, gameUid);
    const cached = cacheGet(ck);
    if (cached) {
      if (cached.kind === "ok") {
        return jsonResponse(200, { token: cached.token, expiresAt: cached.expiresAt });
      }
      return cached.code === ERR_NOT_OWNED
        ? jsonResponse(403, { error: cached.code })
        : jsonResponse(401, { error: cached.code });
    }

    const upstream = await verifyRolesWithMihoyo(cookieToken, accountId);
    if (!upstream.ok) {
      cacheSet(ck, { kind: "err", code: upstream.code });
      console.log(`[arco-auth] verify failed code=${upstream.code} uid=${uidMask}`);
      await bumpUsage("auth_fail", "", version, platform); // 新鲜失败路径才计数（缓存命中不重复计）
      return upstream.code === ERR_NOT_OWNED
        ? jsonResponse(403, { error: upstream.code })
        : jsonResponse(401, { error: upstream.code });
    }

    if (!rolesContainUid(upstream.roles, gameUid)) {
      cacheSet(ck, { kind: "err", code: ERR_NOT_OWNED });
      console.log(`[arco-auth] verify failed code=${ERR_NOT_OWNED} uid=${uidMask}`);
      await bumpUsage("auth_fail", "", version, platform);
      return jsonResponse(403, { error: ERR_NOT_OWNED });
    }

    const signed = await signToken(gameUid);
    if ("code" in signed) {
      // 配置缺失不缓存（修好配置后应立即恢复，而不是再等 60s）
      console.error(`[arco-auth] signing failed code=${signed.code} uid=${uidMask}`);
      return jsonResponse(500, { error: signed.code });
    }

    cacheSet(ck, { kind: "ok", token: signed.token, expiresAt: signed.expiresAt });
    // 计数放在返回前（Edge 实例可能在响应后被冻结）；失败静默，绝不影响上面的 200。
    await bumpUsage("auth_ok", await usageUidHash(gameUid), version, platform);
    console.log(`[arco-auth] verify ok uid=${uidMask} exp=${signed.expiresAt}`);
    return jsonResponse(200, { token: signed.token, expiresAt: signed.expiresAt });
  } catch {
    // 兜底：任何未预期异常都不允许把进程/请求炸掉，也不回显异常内容（可能含凭据）
    console.error("[arco-auth] internal error");
    return jsonResponse(500, { error: "internal_error" });
  }
});
