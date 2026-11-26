package com.gimw.arco.sdk

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * 中枢的**静默通道**（报告 §4.2/§8）：exported ContentProvider + signature 权限。
 *
 * - 系统按证书自动授予 `com.gimw.arco.permission.BROKER_ACCESS` ⇒ 同厂应用零确认接入；
 * - `call()` 之外的一律 throw：本 provider 的协议面**只有** call（BrokerContract.METHODS），
 *   query/insert/delete 是没有被协议化的能力，默认放行反而多一个未审计面；
 * - 调用方包名取 [ContentProvider.getCallingPackage]（系统校验过「该 uid 确实拥有这个包名」，
 *   不可伪造）；null（如 shell 直调）⇒ 一律拒，BrokerCore 会按 UnauthorizedCaller 应答。
 *
 * 🔴 `runBlocking`：ContentProvider.call 本就运行在 binder 线程池的独立派发上，
 * 协议处理链中最重的一步（ugc 续期）是秒级网络调用——与既有「同步自愈」路径同量级，
 * 不会饿死池（binder 池按连接并发，单调用方串行）。给消费方留等待是协议的一部分
 * （报告 §6.3 静默续取），不在此处做异步回调那种把复杂度推给两端的伪优化。
 */
class ArcoBrokerProvider : ContentProvider() {

    override fun onCreate(): Boolean = true // 惰性装配：首个 call() 才建 BrokerKit（进程冷启动零额外开销）

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context: Context = context ?: return failureBundle(BrokerError.BadRequest, "provider context missing")
        val caller = getCallingPackage()
            ?: return failureBundle(BrokerError.UnauthorizedCaller, "anonymous caller")
        val permissionGranted =
            context.checkCallingPermission(BrokerContract.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val core = BrokerKit.core(context)
        val response = kotlinx.coroutines.runBlocking {
            core.handle(caller, permissionGranted, method, extras.toProtocolMap())
        }
        return response.toBundle()
    }

    // ---- 非 call 面：一律拒绝（协议未定义即不存在） ----

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        throw UnsupportedOperationException("Arco broker speaks call() only")

    override fun getType(uri: Uri): String = throw UnsupportedOperationException("Arco broker speaks call() only")

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Arco broker speaks call() only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Arco broker speaks call() only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Arco broker speaks call() only")

    private fun failureBundle(error: BrokerError, message: String): Bundle = mapOf(
        BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        BrokerContract.KEY_OK to "0",
        BrokerContract.KEY_ERR to error.wire,
        BrokerContract.KEY_MSG to message,
    ).toBundle()
}
