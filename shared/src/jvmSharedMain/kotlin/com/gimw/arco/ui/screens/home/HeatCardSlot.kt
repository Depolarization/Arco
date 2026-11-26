package com.gimw.arco.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.domain.model.TimeWindow

/** 游玩页要渲染哪张官方指标卡。 */
enum class HeatCardKind { TREND, RATE }

/**
 * 「游玩页」· 奇域指标卡的**注入槽**（2026-11-03 从「我的」页迁入，同日扩为两张卡）。
 *
 * 🔴 为什么是 CompositionLocal 而不是参数或直接引用：
 *    卡片本体与数据层现已同在 `jvmSharedMain`（2026-11-04 下沉），但**仓库实例必须由组合根
 *    创建一次并 `remember`** —— 两张卡共用同一个 `HeatRepository`（一次云端刷新、一个 Room 实例），
 *    而不是各卡各自 `createHeatRepository()`。槽是「谁持有实例」的唯一出口：
 *    Android 组合根 = `MainActivity`，Windows 组合根 = `DesktopAppRoot`，两端签名完全一致。
 *    参数透传又要把槽从组合根 → `AppGate → ArcoNavHostRoot → ArcoNavHost → HomeScreen`
 *    穿五层，纯噪声。CompositionLocal 是这一层唯一干净的接法。
 *
 * 🔴 槽签名带 [HeatCardKind]：热度趋势与推荐率是两张**独立卡片**（各自一个 LazyColumn item，
 *    才能分别参与懒加载与间距），但共用同一个仓库实例 —— 仓库由注入层创建并捕获在 lambda 里，
 *    卡片侧不重复建库。
 *
 * 🔴 槽签名还带 [WindowSelection] + [TimeWindow]：横轴必须与游玩页时间区间一致；
 *    摘要里的区间措辞（今天 / 近 7 天 / 本赛季…）也要按**用户选的预设**来定，
 *    不能靠 `window.days` 反推（赛季恰好 30 天时会误判成「近 30 天」）。
 *    「全部」档按用户裁决**不跟窗口走**，取数据自身的完整范围。
 *
 * 🔴 未注入 ⇒ `null` ⇒ 游玩页不出现这两张卡。2026-11-04 起**两端组合根都会注入**
 *    （Windows 版补齐热度卡片）；`null` 只剩「无数据层的离屏 harness / 单测」这一种情形，
 *    此时静默不显示、不留空壳。
 */
val LocalHeatCard: ProvidableCompositionLocal<
    (@Composable (HeatCardKind, WindowSelection, TimeWindow) -> Unit)?
    > = compositionLocalOf { null }
