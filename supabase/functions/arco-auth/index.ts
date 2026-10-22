// arco-auth · Supabase Edge Function（v6 · 2026-10-21 上线）
// 契约：POST /functions/v1/arco-auth  body { cookieToken, accountId, gameUid, version?, platform? }
//   200 → { token, expiresAt }   4xx/5xx → { error: '<短码>' }
//
// 🔴 v6 变更（依据 2026-10-20 湖北 IP / UID 318557423 客诉取证）：
//   ① **上游预算 22s → 13s**（8s + 5s）。v5 的 12s+10s=22s **超过客户端 OkHttp readTimeout=20s**
//      ⇒ 服务端的 503 根本送不到客户端，客户端只看到「云请求失败（无 HTTP 码）」，
//      且该请求在 function_edge_logs 里**没有任何 HTTP 记录**（客户端先断开）。
//      证据：2026-10-21 11:31/11:33/11:34 三次 `upstream timeout` 均无 HTTP 层记录。
//   ② **错误码按「谁能修」分层**（v5 的 `mihoyo_verify_failed` 把四种事实糊成一个码）：
//      · 上游网络/超时/5xx/坏响应 ⇒ **503** ⇒ 客户端 `status in 500..599` 判 Transport
//        ⇒ 显示「云请求失败（HTTP 503）」，**不再误导用户去重扫码**（现有 1.0.1 客户端即生效，无需改版）。
//      · 上游明确拒绝凭据（retcode≠0）⇒ **401** ⇒ 显示「云登录凭据无效」⇒ 这次才是真的该重扫。
//      · 归属不符 ⇒ 403（不变）。
//   ③ **失败缓存只留确定性拒绝**：网络/超时/5xx/坏响应**不写** 60s 防重放缓存
//      （v5 会写 ⇒ 一次抖动把该账号 60 秒内所有重试全挡回同一个错 ⇒ 用户「重试无效」）。
//   ④ **auth_fail 也带 uid_hash**（v5 传空串 ⇒ 无法按账号归因，T7）。
//      并在失败日志里同时打 `uid=<sha256前8>` 与 `hash=<hmac前16>`，建立两个掩码的映射，
//      这样服务端算出的 HMAC 可被本地反查（不泄漏 uid 本体）。
//
// 🔴 纪律：凭据（cookieToken/accountId/请求体）绝不落日志与响应；上游失败绝不落 retcode 原文
//   （可能含账号信息），只落短码；统计绝不阻断鉴权主流程。

import { SignJWT, importPKCS8 } from 'npm:jose@5.9.6';

// ---- 常量 ----
const TOKEN_TTL_SECONDS = 12 * 60 * 60;
// 🔴 上游预算必须 < 客户端 readTimeout(20s)，否则客户端先断开、拿不到任何状态码。
//    观测：成功 0.6~1.7s，旧 5s 超时线命中时总耗时 5.3~6.4s ⇒ 8s 足以覆盖尾部。
const UPSTREAM_TIMEOUT_MS = 8_000;
const UPSTREAM_RETRY_TIMEOUT_MS = 5_000;
const REPLAY_CACHE_TTL_MS = 60_000;
const MAX_BODY_BYTES = 4_096;
const MIHOYO_ROLES_URL =
  'https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn';
const JWT_AUD = 'authenticated';
const JWT_ROLE = 'authenticated';
const USAGE_RPC_PATH = '/rest/v1/rpc/arco_usage_bump';
const USAGE_TIMEOUT_MS = 1_500;

// ---- 错误短码（响应体只出现短码，不含任何凭据）----
// 5xx = 通道/上游侧问题（重试有意义）；4xx = 凭据侧问题（重扫/改配置才有意义）。
const ERR_BAD_REQUEST = 'bad_request';
const ERR_NOT_OWNED = 'game_uid_not_owned'; // 403：gameUid 不属于该账号
const ERR_CREDENTIALS_REJECTED = 'mihoyo_credentials_rejected'; // 401：上游明确拒绝凭据
const ERR_UPSTREAM_TIMEOUT = 'mihoyo_upstream_timeout'; // 503：上游超时/网络不可达
const ERR_UPSTREAM_UNAVAILABLE = 'mihoyo_upstream_unavailable'; // 503：上游 5xx 或非 2xx
const ERR_UPSTREAM_BAD_PAYLOAD = 'mihoyo_upstream_bad_payload'; // 503：上游响应无法解析
const ERR_CONFIG_MISSING = 'server_config_missing'; // 500：服务端配置缺失

type CachedResult =
  | { kind: 'ok'; token: string; expiresAt: number }
  | { kind: 'err'; status: number; code: string };

const replayCache = new Map<string, { expireAtMs: number; result: CachedResult }>();

function jsonResponse(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

async function maskGameUid(gameUid: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(gameUid));
  const hex = Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
  return hex.slice(0, 8);
}

async function cacheKey(accountId: string, gameUid: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${accountId}|${gameUid}`));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('').slice(0, 32);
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
  if (replayCache.size > 1000) {
    const now = Date.now();
    for (const [k, v] of replayCache) if (now >= v.expireAtMs) replayCache.delete(k);
  }
  replayCache.set(key, { expireAtMs: Date.now() + REPLAY_CACHE_TTL_MS, result });
}

/**
 * 🔴 v6：只有「上游明确拒绝」这一类**确定性**失败才允许进防重放缓存。
 *    网络/超时/上游 5xx/坏响应属**瞬时**故障，不缓存 —— 否则一次抖动会把该账号
 *    60 秒内的所有重试全挡回同一个错误码（用户侧表现＝「重试无效」）。
 */
function isCacheableFailure(code: string): boolean {
  return code === ERR_CREDENTIALS_REJECTED || code === ERR_NOT_OWNED;
}

function statusForFailure(code: string): number {
  if (code === ERR_NOT_OWNED) return 403;
  if (code === ERR_CREDENTIALS_REJECTED) return 401;
  return 503; // 其余全是上游侧瞬时故障
}

async function usageUidHash(gameUid: string): Promise<string> {
  const salt = Deno.env.get('ARCO_USAGE_SALT') ?? '';
  if (!salt) return '';
  try {
    const key = await crypto.subtle.importKey(
      'raw',
      new TextEncoder().encode(salt),
      { name: 'HMAC', hash: 'SHA-256' },
      false,
      ['sign'],
    );
    const mac = await crypto.subtle.sign('HMAC', key, new TextEncoder().encode(gameUid));
    return Array.from(new Uint8Array(mac), (b) => b.toString(16).padStart(2, '0')).join('').slice(0, 16);
  } catch {
    return '';
  }
}

async function bumpUsage(
  kind: 'auth_ok' | 'auth_fail',
  uidHash: string,
  version: string,
  platform: string,
): Promise<void> {
  const url = Deno.env.get('SUPABASE_URL') ?? '';
  const serviceKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') ?? '';
  if (!url || !serviceKey) return;
  try {
    await fetch(`${url}${USAGE_RPC_PATH}`, {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        apikey: serviceKey,
        Authorization: `Bearer ${serviceKey}`,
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
    // 统计失败一律忽略
  }
}

function sanitizeStat(raw: unknown, maxLen: number): string {
  if (typeof raw !== 'string') return '';
  return raw.trim().replace(/[^A-Za-z0-9._-]/g, '').slice(0, maxLen);
}

function validateBody(
  raw: unknown,
): { cookieToken: string; accountId: string; gameUid: string; version: string; platform: string } | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) return null;
  const b = raw as Record<string, unknown>;
  const cookieToken = typeof b.cookieToken === 'string' ? b.cookieToken.trim() : '';
  const accountId = typeof b.accountId === 'string' ? b.accountId.trim() : '';
  const gameUid = typeof b.gameUid === 'string' ? b.gameUid.trim() : '';
  if (cookieToken.length < 8 || cookieToken.length > 256) return null;
  if (!/^\d{6,20}$/.test(accountId)) return null;
  if (!/^\d{6,12}$/.test(gameUid)) return null;
  return {
    cookieToken,
    accountId,
    gameUid,
    version: sanitizeStat(b.version, 32),
    platform: sanitizeStat(b.platform, 16),
  };
}

type UpstreamResult = { ok: true; roles: Array<Record<string, unknown>> } | { ok: false; code: string };

/**
 * 🔴 v6 重构：把「谁能修」写进返回值。
 *   · 瞬时（网络/超时/5xx/坏响应）→ 503 短码，**不缓存**，重试有意义；
 *   · 确定性（上游明确拒绝 retcode≠0 / 归属不符）→ 401 / 403，可缓存。
 */
async function verifyRolesWithMihoyo(cookieToken: string, accountId: string): Promise<UpstreamResult> {
  const timeouts = [UPSTREAM_TIMEOUT_MS, UPSTREAM_RETRY_TIMEOUT_MS];
  let lastTransient: string = ERR_UPSTREAM_UNAVAILABLE;
  for (let attempt = 0; attempt < timeouts.length; attempt++) {
    let resp: Response;
    try {
      resp = await fetch(MIHOYO_ROLES_URL, {
        method: 'GET',
        headers: {
          Cookie: `account_id=${accountId}; cookie_token=${cookieToken}`,
          Accept: 'application/json',
        },
        signal: AbortSignal.timeout(timeouts[attempt]),
      });
    } catch {
      // 网络错误 / 超时 / DNS 失败 ⇒ 瞬时，尝试下一次
      lastTransient = ERR_UPSTREAM_TIMEOUT;
      continue;
    }

    if (resp.status >= 500) {
      // 上游自身故障 ⇒ 瞬时，值得重试
      lastTransient = ERR_UPSTREAM_UNAVAILABLE;
      continue;
    }
    if (!resp.ok) {
      if (resp.status === 401 || resp.status === 403) {
        // 上游明确拒绝这枚 cookie ⇒ 确定性失败，重试无意义
        return { ok: false, code: ERR_CREDENTIALS_REJECTED };
      }
      // 其他 4xx：上游路径/参数层问题，视为不可用（可重试 + 不缓存）
      lastTransient = ERR_UPSTREAM_UNAVAILABLE;
      continue;
    }

    let data: { retcode?: number; message?: string; data?: { list?: unknown } };
    try {
      data = await resp.json();
    } catch {
      lastTransient = ERR_UPSTREAM_BAD_PAYLOAD;
      continue;
    }

    if (data.retcode !== 0) {
      const sig = `${data.retcode ?? ''} ${data.message ?? ''}`.toLowerCase();
      if (sig.includes('not_owned') || sig.includes('game_uid')) {
        return { ok: false, code: ERR_NOT_OWNED };
      }
      // retcode≠0 且非归属问题 ⇒ 上游明确拒绝凭据（确定性）
      return { ok: false, code: ERR_CREDENTIALS_REJECTED };
    }
    const list = Array.isArray(data.data?.list) ? data.data!.list as Array<Record<string, unknown>> : [];
    return { ok: true, roles: list };
  }
  return { ok: false, code: lastTransient };
}

function rolesContainUid(roles: Array<Record<string, unknown>>, gameUid: string): boolean {
  return roles.some((r) => {
    if (String(r.game_uid ?? '') !== gameUid) return false;
    const biz = r.game_biz;
    return biz === undefined || biz === null || biz === 'hk4e_cn';
  });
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
    const { cookieToken, accountId, gameUid, version, platform } = input;
    const uidMask = await maskGameUid(gameUid);

    const ck = await cacheKey(accountId, gameUid);
    const cached = cacheGet(ck);
    if (cached) {
      if (cached.kind === 'ok') {
        return jsonResponse(200, { token: cached.token, expiresAt: cached.expiresAt });
      }
      return jsonResponse(cached.status, { error: cached.code });
    }

    const upstream = await verifyRolesWithMihoyo(cookieToken, accountId);
    if (!upstream.ok) {
      const status = statusForFailure(upstream.code);
      const uidHash = await usageUidHash(gameUid);
      if (isCacheableFailure(upstream.code)) {
        cacheSet(ck, { kind: 'err', status, code: upstream.code });
      }
      // 🔴 同时打两个掩码：uid(sha256前8) 与 hash(HMAC前16) ⇒ 建立映射后可反查账号。
      //    两个都是掩码，不泄漏 uid 本体。
      console.log(
        `[arco-auth] verify failed code=${upstream.code} status=${status} uid=${uidMask} hash=${uidHash}`,
      );
      await bumpUsage('auth_fail', uidHash, version, platform);
      return jsonResponse(status, { error: upstream.code });
    }

    if (!rolesContainUid(upstream.roles, gameUid)) {
      const uidHash = await usageUidHash(gameUid);
      cacheSet(ck, { kind: 'err', status: 403, code: ERR_NOT_OWNED });
      console.log(
        `[arco-auth] verify failed code=${ERR_NOT_OWNED} status=403 uid=${uidMask} hash=${uidHash}`,
      );
      await bumpUsage('auth_fail', uidHash, version, platform);
      return jsonResponse(403, { error: ERR_NOT_OWNED });
    }

    const signed = await signToken(gameUid);
    if ('code' in signed) {
      console.error(`[arco-auth] signing failed code=${signed.code} uid=${uidMask}`);
      return jsonResponse(500, { error: signed.code });
    }

    cacheSet(ck, { kind: 'ok', token: signed.token, expiresAt: signed.expiresAt });
    await bumpUsage('auth_ok', await usageUidHash(gameUid), version, platform);
    console.log(`[arco-auth] verify ok uid=${uidMask} exp=${signed.expiresAt}`);
    return jsonResponse(200, { token: signed.token, expiresAt: signed.expiresAt });
  } catch {
    console.error('[arco-auth] internal error');
    return jsonResponse(500, { error: 'internal_error' });
  }
});
