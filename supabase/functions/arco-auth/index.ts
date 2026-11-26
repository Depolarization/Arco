// arco-auth · Supabase Edge Function（v11「纯签名机」· 2026-11-19）
// 契约：POST /functions/v1/arco-auth  body { cookieToken, accountId, gameUid, version?, platform?, build?,
//         evidence?: any }   ← evidence 字段仅为旧客户端兼容，服务端完全忽略。
//   200 → { token, expiresAt }   4xx/5xx → { error: '<短码>' }
//
// 🔴 v11 变更（依据 docs/ARCO-v10.1-后端复查与运维决策-2026-11-19.md，用户批准方案 B「全栈极简」）：
//   ① 删除 evidence 解析/校验、绑定查找/落库、attested/av claim、上游验证整段、ARCO_UPSTREAM_VERIFY
//      回滚杆、usage 统计链。本函数只做：build 闸 → body 形状校验 → 60s 防重放 → ES256 签发。
//   ② **对米哈游零出站请求**（连可选的验证路径也已移除）。
//   ③ 任意形状合法的 (accountId, gameUid) 都签发 sub=u<gameUid> 的 12h JWT。身份锚点不再存在于
//      服务端；残余风险（可伪造任意 uid 的会话/榜分）已由用户明确接受，见报告 §3.4。
//      天梯 RPC 已恢复无闸版（M4），所有 UID 自动可提交。
//   ④ 保留 v9 语义：build 闸（ARCO_MIN_BUILD）、60s 防重放 token 缓存、双掩码日志、短码分层、
//      凭据（cookieToken/accountId/请求体）绝不落日志与响应。
//
// 🔴 纪律：凭据绝不落日志与响应；日志只出现 uid 的 sha256 前 8 位与 build。

import { SignJWT, importPKCS8 } from 'npm:jose@5.9.6';

// ---- 常量 ----
const TOKEN_TTL_SECONDS = 12 * 60 * 60;
const REPLAY_CACHE_TTL_MS = 60_000;
const MAX_BODY_BYTES = 4_096;
const JWT_AUD = 'authenticated';
const JWT_ROLE = 'authenticated';
const GAME_UID_RE = /^\d{6,12}$/;

// ---- 错误短码（响应体只出现短码，不含任何凭据）----
// 5xx = 通道/服务端侧问题（重试有意义）；4xx = 请求侧问题（改请求才有意义）。
const ERR_BAD_REQUEST = 'bad_request';
const ERR_CONFIG_MISSING = 'server_config_missing'; // 500：服务端配置缺失
const ERR_UPDATE_REQUIRED = 'update_required'; // 503：旧版 build 被闸（ARCO_MIN_BUILD 未设置时恒不触发）

type CachedToken = { token: string; expiresAt: number };

const replayCache = new Map<string, { expireAtMs: number; result: CachedToken }>();

function jsonResponse(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

async function maskGameUid(gameUid: string): Promise<string> {
  return (await sha256Hex(gameUid)).slice(0, 8);
}

async function cacheKey(accountId: string, gameUid: string): Promise<string> {
  return (await sha256Hex(`${accountId}|${gameUid}`)).slice(0, 32);
}

function cacheGet(key: string): CachedToken | undefined {
  const hit = replayCache.get(key);
  if (!hit) return undefined;
  if (Date.now() >= hit.expireAtMs) {
    replayCache.delete(key);
    return undefined;
  }
  return hit.result;
}

function cacheSet(key: string, result: CachedToken): void {
  if (replayCache.size > 1000) {
    const now = Date.now();
    for (const [k, v] of replayCache) if (now >= v.expireAtMs) replayCache.delete(k);
  }
  replayCache.set(key, { expireAtMs: Date.now() + REPLAY_CACHE_TTL_MS, result });
}

/**
 * v9 build 字段清洗：客户端（kotlinx `put("build", Int)`）发的是 **JSON 数字**，
 * 旧客户端无此字段 ⇒ 两者都要归一成数字字符串，否则合法新版会被 build 闸误杀。
 */
function sanitizeBuild(raw: unknown): string {
  if (typeof raw === 'number' && Number.isFinite(raw)) {
    const s = String(Math.trunc(raw));
    return /^\d{1,8}$/.test(s) ? s : '';
  }
  if (typeof raw === 'string') {
    const s = raw.trim();
    return /^\d{1,8}$/.test(s) ? s : '';
  }
  return '';
}

/**
 * 只校验形状，不校验归属（v11 纯签名机：归属由客户端预检承担，服务端不再有身份锚点）。
 * evidence 字段即使存在也不读取。
 */
function validateBody(
  raw: unknown,
): { accountId: string; gameUid: string; build: string } | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) return null;
  const b = raw as Record<string, unknown>;
  const cookieToken = typeof b.cookieToken === 'string' ? b.cookieToken.trim() : '';
  const accountId = typeof b.accountId === 'string' ? b.accountId.trim() : '';
  const gameUid = typeof b.gameUid === 'string' ? b.gameUid.trim() : '';
  if (cookieToken.length < 8 || cookieToken.length > 256) return null;
  if (!/^\d{6,20}$/.test(accountId)) return null;
  if (!GAME_UID_RE.test(gameUid)) return null;
  return { accountId, gameUid, build: sanitizeBuild(b.build) };
}

/** v9 build 闸：ARCO_MIN_BUILD 未设置 ⇒ 闸不存在（默认关闭）。返回 null = 通过。 */
function buildGate(build: string): Response | null {
  const min = (Deno.env.get('ARCO_MIN_BUILD') ?? '').trim();
  if (!/^\d{1,8}$/.test(min)) return null; // 未配置/非法配置 ⇒ 闸关闭
  if (/^\d{1,8}$/.test(build) && Number(build) >= Number(min)) return null;
  return jsonResponse(503, { error: ERR_UPDATE_REQUIRED });
}

function normalizePem(envValue: string): string | null {
  const v = envValue.trim();
  if (v.startsWith('-----BEGIN')) {
    return v.includes('\\n') ? v.replace(/\\n/g, '\n') : v;
  }
  try {
    const decoded = atob(v);
    return decoded.includes('-----BEGIN') ? decoded : null;
  } catch {
    return null;
  }
}

/** v11：纯签发。sub=u<gameUid>，无 av/attested claim。 */
async function signToken(gameUid: string): Promise<{ token: string; expiresAt: number } | { code: string }> {
  const privateKeyPem = Deno.env.get('ARCO_JWT_PRIVATE_KEY') ?? '';
  const kid = Deno.env.get('ARCO_JWT_KID') ?? '';
  if (!privateKeyPem || !kid) return { code: ERR_CONFIG_MISSING };

  const pem = normalizePem(privateKeyPem);
  if (!pem) return { code: ERR_CONFIG_MISSING };

  let key: Awaited<ReturnType<typeof importPKCS8>>;
  try {
    key = await importPKCS8(pem, 'ES256');
  } catch {
    return { code: ERR_CONFIG_MISSING };
  }

  const iat = Math.floor(Date.now() / 1000);
  const expiresAt = iat + TOKEN_TTL_SECONDS;
  const builder = new SignJWT({ role: JWT_ROLE })
    .setProtectedHeader({ alg: 'ES256', kid, typ: 'JWT' })
    .setSubject(`u${gameUid}`)
    .setAudience(JWT_AUD)
    .setIssuedAt(iat)
    .setExpirationTime(expiresAt);

  const iss = Deno.env.get('ARCO_JWT_ISSUER');
  if (iss) builder.setIssuer(iss);

  try {
    const token = await builder.sign(key);
    return { token, expiresAt };
  } catch {
    return { code: ERR_CONFIG_MISSING };
  }
}

Deno.serve(async (req: Request): Promise<Response> => {
  try {
    if (req.method !== 'POST') {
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
    const { accountId, gameUid, build } = input;

    // v9 build 闸（ARCO_MIN_BUILD 未设置 ⇒ 恒通过；开闸须在覆盖新版之后，见加固报告 §13.2）
    const gated = buildGate(build);
    if (gated) return gated;

    const ck = await cacheKey(accountId, gameUid);
    const cached = cacheGet(ck);
    if (cached) {
      return jsonResponse(200, { token: cached.token, expiresAt: cached.expiresAt });
    }

    const signed = await signToken(gameUid);
    if ('code' in signed) {
      console.error(`[arco-auth] signing failed code=${signed.code} uid=${await maskGameUid(gameUid)}`);
      return jsonResponse(500, { error: signed.code });
    }

    cacheSet(ck, { token: signed.token, expiresAt: signed.expiresAt });
    console.log(
      `[arco-auth] mint ok uid=${await maskGameUid(gameUid)} build=${build || '-'} exp=${signed.expiresAt}`,
    );
    return jsonResponse(200, { token: signed.token, expiresAt: signed.expiresAt });
  } catch {
    console.error('[arco-auth] internal error');
    return jsonResponse(500, { error: 'internal_error' });
  }
});
