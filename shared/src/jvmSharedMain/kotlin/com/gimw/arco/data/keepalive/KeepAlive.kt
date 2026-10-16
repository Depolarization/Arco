// 保活调度的共享侧契约：Android 侧是 WorkManager 周期任务（data/keepalive 的 KeepAliveSchedule），
// 桌面端没有对应机制 ⇒ 本源集只声明「有登录态就挂上/摘掉」这个意图，不暴露任何平台类型。
package com.gimw.arco.data.keepalive

/** 挂上每日保活任务（幂等：已存在则 KEEP，不重建）。 */
internal expect fun scheduleKeepAlive()

/** 摘掉保活任务（无登录态时调用）。 */
internal expect fun cancelKeepAlive()
