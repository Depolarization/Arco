package com.gimw.arco.desktop

/**
 * 🔴 调试入口总闸（**取证/复测专用**，不进运行期路径）。
 *
 * 本文件位于 `src/devTools/kotlin` 源集：只有 `-ParcoDevTools=true` 时才加入 main 源集编译
 * ⇒ 发布包里既没有本类，也没有 [runScreenshotHarness] / [runCredentialInjector] / [runSyncProbe]
 * 及其实现。Main.kt 通过反射探测本类（见 `runDevToolsIfPresent`），类不存在即视为「无调试入口」。
 *
 * 三段判断保持原样与优先级：`--screenshot` → `--inject-credential` → `--sync-now`，
 * 命中任一即执行并返回 true（调用方直接 return，不开窗口）；都不命中返回 false。
 */
object DevToolsMain {
    @JvmStatic
    fun run(args: Array<String>): Boolean {
        // 验证专用离屏截图模式（非运行期行为）：`:desktop:run --args="--screenshot <dir>"` 渲染真实组合树成 PNG 后退出。
        val shotIdx = args.indexOf("--screenshot")
        if (shotIdx >= 0) {
            runScreenshotHarness(args.getOrElse(shotIdx + 1) { "W7c-screens" })
            return true
        }
        // 🔴 凭据直写注入（取证/复测专用）：`:desktop:run --args="--inject-credential <session.json>"`
        //    用 stoken 驱动与扫码完全相同的 AuthManager.login()，用来在无法配合扫码时复现/分辨
        //    「登录后 credential.bin 未落盘」这个 P0。不进运行期路径。
        val injIdx = args.indexOf("--inject-credential")
        if (injIdx >= 0) {
            runCredentialInjector(args.getOrElse(injIdx + 1) { ".agent_work/kv_capture/session.json" })
            return true
        }
        // 🔴 同步直通诊断（2026-10-17，用户报「立即同步出加载但无同步无报错」取证专用）：
        //    `Arco.exe --sync-now` 绕过 UI 直跑同一 SyncOrchestrator 栈，
        //    把 outcome / 异常完整打 stdout——分辨「Orchestrator 层挂/抛」还是「UI 层守卫/节流吞」。
        val syncIdx = args.indexOf("--sync-now")
        if (syncIdx >= 0) {
            runSyncProbe()
            return true
        }
        return false
    }
}
