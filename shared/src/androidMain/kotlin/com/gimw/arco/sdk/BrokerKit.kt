package com.gimw.arco.sdk

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialState
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.auth.DeviceIdStore
import com.gimw.arco.data.auth.UgcCredentialFailure
import com.gimw.arco.data.auth.UgcRenewal
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudException
import com.gimw.arco.data.cloud.CloudToken
import com.gimw.arco.data.cloud.CloudTokens
import com.gimw.arco.data.cloud.credentialSourceFromAuth
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.appContextOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android 中枢的**组件装配点**（报告 §3.2「复用注入面」）：AuthManager 照 SyncOrchestrator.android /
 * AvatarToolSheet 的既有形态在进程内再立一份（仓库既有 4 实例共存是注释明言的设计，本类是第 5 份，
 * 不引入新实例模式）；vault/grants/core 三态经 [BrokerKit] 单例共享给 Provider 与授权 Activity——
 * 两者必然同进程（同包名默认进程），内存里的 pending/code 才能跨通道寻址。
 *
 * 🔴 全部装配惰性到首个调用：ContentProvider 在进程启动即被实例化，onCreate 里若立刻建
 * AuthManager/CredentialStore，等于给每次冷启动加一段 Keystore 往返——那是壳启动路径上的纯税。
 */
object BrokerKit {

    private const val TAG = "ArcoBroker"

    @Volatile
    private var wired: Wired? = null

    private class Wired(
        val app: Context,
        val core: BrokerCore,
        val vault: CodeVault,
        val grants: GrantStore,
        val admin: BrokerAdmin,
        val auth: AuthManager,
    )

    /** 首次调用装配；`context` 只在第一次生效（后续沿用 applicationContext）。 */
    fun core(context: Context): BrokerCore = wire(context).core

    fun vault(context: Context): CodeVault = wire(context).vault

    fun grants(context: Context): GrantStore = wire(context).grants

    fun admin(context: Context): BrokerAdmin = wire(context).admin

    private fun wire(context: Context): Wired {
        wired?.let { return it }
        return synchronized(this) {
            wired?.let { return it }
            val app = appContextOf(context)
            val deviceId = DeviceIdProvider(app)
            val auth = AuthManager(app, deviceId, CredentialStore(app), AuthHttp())
            // 云通道凭据源与 SyncOrchestrator 同构（首个生效、其余等价）：保证「消费方来要 cloud 票」
            // 不必等一次同步发生才可用——拿不到凭据时 CloudAccess 自己按 Disabled 报。
            CloudAccess.Shared.useCredentialSource(credentialSourceFromAuth(auth))
            val persistence = SharedPreferencesGrantPersistence(app)
            val grants = GrantStore(persistence)
            val vault = CodeVault()
            val core = BrokerCore(
                vault = vault,
                grants = grants,
                issuer = AuthManagerCredentialIssuer(auth, deviceId, CloudAccess.Shared),
                accounts = AuthManagerAccountSource(auth),
                identity = SignatureIdentityResolver(app),
                log = AndroidBrokerLog,
            )
            val created = Wired(app, core, vault, grants, BrokerAdmin(grants), auth)
            wired = created
            created
        }
    }

    /**
     * 授权页的账号选择数据（与「我的」页账号列表同一读法：savedAccountKeys 全集 +
     * [LocalRepository.listProfiles] 补昵称/头像；Unreadable 跳过规则与 AppGate 一致）。
     * 2026-10-31 用户裁决：UID 非隐私 ⇒ 明文；`isCurrent` 仅用于**预选**，不再渲染「当前账号」角标。
     */
    suspend fun consentAccounts(context: Context): List<ConsentAccount> {
        val w = wire(context)
        val activeKey = w.auth.activeAccountKey()
        val profiles = LocalRepository(w.app).listProfiles().associateBy { it.gameUid }
        val out = ArrayList<ConsentAccount>()
        for (key in w.auth.savedAccountKeys()) {
            when (val state = w.auth.loadCredentialState(key)) {
                is CredentialState.Ok -> state.credential.gameUid?.takeIf { it.isNotBlank() }?.let { uid ->
                    val profile = profiles[uid]
                    out += ConsentAccount(
                        uid = uid,
                        nickname = profile?.nickname,
                        avatarType = profile?.avatarType,
                        avatarThumbKey = profile?.avatarThumbKey,
                        isCurrent = key == activeKey,
                    )
                }
                // Unreadable 的账号不进选择列表，但也不能在这里假装它不存在——
                // 列表缺失由上层 snapshot.complete 判定（authorize 时已对 complete 做过分流）。
                else -> {}
            }
        }
        return out
    }

    /**
     * 形态 A·确认接力(2026-11-01):以当前登录账号确认一个米哈游登录票据。
     * 代理到 [AuthManager.confirmQrLogin](官方 scanQRLogin + confirmQRLogin 两段);
     * 结果密封类见彼处。
     */
    suspend fun confirmLoginTicket(
        context: Context,
        ticket: String,
        tokenTypes: Int = 1,
    ): ConfirmOutcome =
        when (val r = wire(context).auth.confirmQrLogin(ticket, tokenTypes)) {
            is AuthManager.ConfirmResult.Success -> ConfirmOutcome.Success
            AuthManager.ConfirmResult.NotLoggedIn -> ConfirmOutcome.NotLoggedIn
            is AuthManager.ConfirmResult.Failed -> ConfirmOutcome.Failed(r.message)
        }

    sealed interface ConfirmOutcome {
        data object Success : ConfirmOutcome
        data object NotLoggedIn : ConfirmOutcome
        data class Failed(val message: String) : ConfirmOutcome
    }

    /** 授权页单行账号。`uid` 供 grant 落表与展示；昵称/头像来自本地档案（可能缺）。 */
    data class ConsentAccount(
        val uid: String,
        val nickname: String?,
        val avatarType: Int?,
        val avatarThumbKey: String?,
        val isCurrent: Boolean,
    )
}

// ---------------------------------------------------------------- 装配件

/** 中枢日志走 ArcoLog（logcat 取证纪律与 AuthManager 同一 tag 家族）。 */
private object AndroidBrokerLog : BrokerLog {
    private const val TAG = "ArcoBroker"
    override fun info(message: String) = ArcoLog.i(TAG, message)
    override fun warn(message: String) = ArcoLog.w(TAG, message)
}

/**
 * grant 落盘：独立 SharedPreferences 文件（不与凭据容器共盘）。行内用 `\u001F` 分隔——
 * 包名/uid/scope wire 值都不含控制符，而 `\u001F` 让「内容里出现分隔符」在词法上不可能。
 *
 * 🔴 明文不加密（与 [com.gimw.arco.data.auth.AccountPool] 同级）：行里只有
 * `{包名, uid, scopes, 时间}`，泄了也只是「谁授权过谁」，没有任何票据；
 * 主 App `allowBackup=false` ⇒ 不进云备份。
 */
internal class SharedPreferencesGrantPersistence(context: Context) : GrantPersistence {

    companion object {
        private const val PREFS = "arco_broker_grants"
        private const val KEY_ROWS = "rows"
        private const val SEP = "\u001F"
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override suspend fun loadAll(): List<Grant> = withContext(Dispatchers.IO) {
        prefs.getString(KEY_ROWS, null)
            ?.split('\n')
            ?.filter { it.isNotBlank() }
            ?.mapNotNull { line ->
                GrantRowCodec.decode(line).also {
                    if (it == null) ArcoLog.w("ArcoBroker", "grant 行损坏已跳过（不阻断其余行）")
                }
            }
            .orEmpty()
    }

    override suspend fun saveAll(grants: List<Grant>) = withContext(Dispatchers.IO) {
        prefs.edit().putString(KEY_ROWS, grants.joinToString("\n") { GrantRowCodec.encode(it) }).apply()
    }
}

/** 中枢盘面快照：三态读逐键累计，任何一条读不出来都把 `complete` 拉低（语义见 [AccountSnapshot]）。 */
internal class AuthManagerAccountSource(private val auth: AuthManager) : BrokerAccountSource {

    override suspend fun snapshot(): AccountSnapshot {
        val uids = ArrayList<String>()
        var complete = true
        for (key in auth.savedAccountKeys()) {
            when (val state = auth.loadCredentialState(key)) {
                is CredentialState.Ok -> {
                    val uid = state.credential.gameUid
                    if (uid.isNullOrBlank()) complete = false else uids += uid
                }
                // 🔴 Unreadable ≠ 账号不存在：只降级 complete，绝不把这条 uid 丢出名单。
                is CredentialState.Unreadable -> complete = false
                CredentialState.Absent -> {}
            }
        }
        return AccountSnapshot(uids, complete)
    }
}

/**
 * 发放原语的 Android 实现：三种 scope 分别收敛到既有的「换票 / JWT / 三态读」原语上，
 * 本类**不发明任何新的凭据获取方式**（报告 §3.2：不新造凭据格式）。
 *
 * 错误分档映射（🔴 逐字沿用三档语义，不发明新口径——报告 §7.3）：
 * - `NoCredential`：中枢确实没有这个账号 / 根凭据已被官方拒绝 ⇒ 消费方引导重新 authorize；
 * - `RefreshFailed`：网络抖动 / 盘读不全 / 云通道暂不可用 ⇒ 消费方「稍后重试」，**绝不**引导重扫；
 * - `PersistFailed`：中枢侧落盘被拒（原样透传）。
 */
internal class AuthManagerCredentialIssuer(
    private val auth: AuthManager,
    private val deviceId: DeviceIdStore,
    private val cloud: CloudTokens,
) : CredentialIssuer {

    override suspend fun issue(gameUid: String, scope: Scope, grantId: String): IssueResult = when (scope) {
        Scope.UGC -> issueUgc(gameUid, grantId)
        Scope.CLOUD -> issueCloud(gameUid, grantId)
        Scope.PROFILE -> issueProfile(gameUid, grantId)
        Scope.CREATOR -> IssueResult.Failed(BrokerError.UnsupportedScope)
    }

    /**
     * 签发前的**账号闸**（静态审查发现 6 的修复）。
     *
     * 🔴 下游三处读都会把「读不出来」塌缩成「没有」：`load()` 对 Unreadable 返回 null ⇒
     * `ensureFreshTokenFor` 把 null 当 NoCredential（对活跃账号还会镜像成扫码墙信号）、
     * `accountKeyForGameUid` 对 Unreadable 跳过 ⇒ null。消费方收到 NoCredential 会清缓存并
     * 引导 authorize——那正是本工程事故档案里「一次 Keystore 抖动引导重扫」的形状。
     * 所以在**进入任何塌缩读之前**先做三态判定：读不全 ⇒ RefreshFailed（稍后再试，绝不引导重扫）。
     */
    private sealed interface Gate {
        class Ok(val accountKey: String) : Gate
        data object Refresh : Gate
        data object Absent : Gate
    }

    private suspend fun gateFor(gameUid: String): Gate {
        val key = auth.accountKeyForGameUid(gameUid)
        if (key != null) {
            return when (auth.loadCredentialState(key)) {
                is CredentialState.Ok -> Gate.Ok(key)
                // 反查拿到了 key 但这次读不出：签发链上任何塌缩读都不可信 ⇒ RefreshFailed。
                is CredentialState.Unreadable -> Gate.Refresh
                CredentialState.Absent -> Gate.Absent
            }
        }
        // 反查不到有两种含义：真没这个账号 / 有账号但读不出来。区分它们：
        for (candidate in auth.savedAccountKeys()) {
            if (auth.loadCredentialState(candidate) is CredentialState.Unreadable) return Gate.Refresh
        }
        return Gate.Absent
    }

    private suspend fun issueUgc(gameUid: String, grantId: String): IssueResult {
        val accountKey = when (val gate = gateFor(gameUid)) {
            is Gate.Ok -> gate.accountKey
            Gate.Refresh -> return IssueResult.Failed(BrokerError.RefreshFailed)
            Gate.Absent -> return IssueResult.Failed(BrokerError.NoCredential)
        }
        // 定向续期：命中缓存即返，过期才走 stokenCookie 换票（refreshMutex 单飞）——
        // 中枢自己的续期纪律原样复用，多一个消费方不会放大换票频率（报告 §5.1）。
        return when (val renewal = auth.ensureFreshTokenFor(accountKey)) {
            is UgcRenewal.Ok -> {
                // 续期已落盘 ⇒ 重读该账号行拿「与这张票同源」的 region/expireAt。
                val credential = (auth.loadCredentialState(accountKey) as? CredentialState.Ok)?.credential
                    ?: return IssueResult.Failed(BrokerError.RefreshFailed)
                val uid = credential.gameUid
                if (uid.isNullOrBlank()) return IssueResult.Failed(BrokerError.NoCredential)
                val device = try {
                    deviceId.deviceId()
                } catch (e: IllegalStateException) {
                    // device_id 丢失 ⇒ 这张四元组拿去打官方必是 -1000433 ⇒ 如实按失败发。
                    ArcoLog.w("ArcoBroker", "device_id 读取失败，拒绝发放 ugc 票")
                    return IssueResult.Failed(BrokerError.RefreshFailed)
                }
                IssueResult.Ok(
                    CredentialBundle(
                        scope = Scope.UGC,
                        gameUid = uid,
                        tokenKind = TokenKind.UGC_TOKEN,
                        token = renewal.token,
                        region = credential.region,
                        deviceId = device,
                        accountId = null,
                        expiresAtMs = credential.ugcTokenExpireAt,
                        issuedAtMs = System.currentTimeMillis(),
                        grantId = grantId,
                    ),
                )
            }
            is UgcRenewal.Failed -> IssueResult.Failed(
                when (renewal.reason) {
                    UgcCredentialFailure.NoCredential -> BrokerError.NoCredential
                    UgcCredentialFailure.PersistFailed -> BrokerError.PersistFailed
                    UgcCredentialFailure.RefreshFailed -> BrokerError.RefreshFailed
                },
            )
        }
    }

    private suspend fun issueCloud(gameUid: String, grantId: String): IssueResult {
        // 账号闸前置：Keystore 抖动 ⇒ RefreshFailed，不让「读不全」经 Disabled 塌缩成 NoCredential。
        when (val gate = gateFor(gameUid)) {
            Gate.Refresh -> return IssueResult.Failed(BrokerError.RefreshFailed)
            Gate.Absent -> {}
            is Gate.Ok -> {}
        }
        return try {
            val token: CloudToken = cloud.token(gameUid)
            // 🔴 gameUid 用**裸 uid**（与 ugc/profile 口径一致，消费方缓存键才统一）：
            // token.uid 是 JWT 的 sub（形如 u261958214），那是票面内容，不是账号标识。
            val bundleUid = token.uid.removePrefix("u").ifBlank { token.uid }
            IssueResult.Ok(
                CredentialBundle(
                    scope = Scope.CLOUD,
                    gameUid = bundleUid,
                    tokenKind = TokenKind.ARCO_JWT,
                    token = token.jwt,
                    region = null,
                    deviceId = null,
                    accountId = null,
                    expiresAtMs = token.expiresAtSec * 1000L,
                    issuedAtMs = System.currentTimeMillis(),
                    grantId = grantId,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            IssueResult.Failed(
                when (e) {
                    // 未登录 / 需要重新扫码（含 v9 预检判死）：对消费方就是「中枢没有可用登录态」⇒ 引导 authorize。
                    CloudException.Disabled, is CloudException.InvalidCredentials, CloudException.GameLoginDead ->
                        BrokerError.NoCredential
                    // 401 竞态 / 网络 / 协议异动 / v9 版本过旧：中枢侧问题，消费方稍后重试。
                    CloudException.Unauthorized, is CloudException.ProtocolChanged, is CloudException.Transport,
                    is CloudException.UpdateRequired,
                    ->
                        BrokerError.RefreshFailed
                },
            )
        }
    }

    private suspend fun issueProfile(gameUid: String, grantId: String): IssueResult {
        val accountKey = when (val gate = gateFor(gameUid)) {
            is Gate.Ok -> gate.accountKey
            Gate.Refresh -> return IssueResult.Failed(BrokerError.RefreshFailed)
            Gate.Absent -> return IssueResult.Failed(BrokerError.NoCredential)
        }
        return when (val state = auth.loadCredentialState(accountKey)) {
            is CredentialState.Ok -> {
                val credential = state.credential
                val uid = credential.gameUid
                if (uid.isNullOrBlank()) return IssueResult.Failed(BrokerError.NoCredential)
                IssueResult.Ok(
                    CredentialBundle(
                        scope = Scope.PROFILE,
                        gameUid = uid,
                        tokenKind = TokenKind.NONE,
                        token = null,
                        region = credential.region,
                        deviceId = null,
                        accountId = credential.accountId,
                        expiresAtMs = System.currentTimeMillis() + BrokerContract.PROFILE_TTL_MS,
                        issuedAtMs = System.currentTimeMillis(),
                        grantId = grantId,
                    ),
                )
            }
            // Unreadable = 这次没读出来 ⇒ RefreshFailed（绝不当成「账号没了」）。
            is CredentialState.Unreadable -> IssueResult.Failed(BrokerError.RefreshFailed)
            CredentialState.Absent -> IssueResult.Failed(BrokerError.NoCredential)
        }
    }
}

/**
 * 调用方证书二次校验（报告 §8「signature 权限 + 二次 PackageManager 校验」）：
 * 权限是系统按证书授的，这一层是**纵深防御**——防的是 manifest 配错（权限误放宽）时
 * 还有一道应用层的证书比对。默认拒：读不到、多签名者、digest 不一致，一律 false。
 */
internal class SignatureIdentityResolver(private val context: Context) : CallerIdentityResolver {

    override suspend fun isTrustedBrokerCaller(callerPackage: String): Boolean {
        return try {
            val pm = context.packageManager
            // 🔴 真机教训（2026-10-31 冒烟 ①）：不要用 getPackageInfo(pkg, GET_SIGNING_CERTIFICATES)
            //    自己比对——① Android 11+ 包可见性下，中枢清单没有对每个消费方的 <queries>，
            //    getPackageInfo(消费方) 直接 NameNotFoundException ⇒ 恒拒（系统性记录两包签名同为
            //    6a834611 也救不了）；② ByteArray 指纹集合用 `in` 比对是引用相等，同证书也 false。
            //    正解 = [PackageManager.checkSignatures]：专为此设计的系统 API，不受可见性过滤，
            //    系统侧逐字节比对签名块（dumpsys 实证：两包 signatures=[6a834611] 同一块）。
            when (pm.checkSignatures(context.packageName, callerPackage)) {
                PackageManager.SIGNATURE_MATCH -> true
                else -> false
            }
        } catch (e: Exception) {
            // 未知包名 / 任何 PackageManager 异常 ⇒ 拒（默认拒原则不变）。
            false
        }
    }
}

// ---------------------------------------------------------------- Bundle 编解码

/** Map → Bundle 的薄翻译（仅 String 值；协议里没有其它类型）。 */
internal fun Map<String, String>.toBundle(): Bundle = Bundle(size).apply { forEach { (k, v) -> putString(k, v) } }

/** Bundle → Map（忽略非 String 项：协议类型不匹配按缺字段处理，由校验层拒）。 */
internal fun Bundle?.toProtocolMap(): Map<String, String> {
    if (this == null) return emptyMap()
    val out = LinkedHashMap<String, String>(size())
    for (key in keySet()) {
        val value = getString(key) ?: continue
        out[key] = value
    }
    return out
}
