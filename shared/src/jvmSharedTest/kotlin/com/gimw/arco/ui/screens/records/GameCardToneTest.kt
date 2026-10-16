package com.gimw.arco.ui.screens.records

import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F8a 行三态纯映射：胜/负（左条 + 状态列「胜利/失败」）；完成/未完成（右条中性灰 + 状态列灰字）；未知（右条深档 + 状态列留空）。
 * 🔴 cardToneFor 现把 FINISHED / UNFINISHED 分列（供右条深浅两档），null 与未识别值归 Unknown。
 */
class GameCardToneTest {

    @Test
    fun winMapsToWinTone() = assertEquals(GameCardTone.Win, cardToneFor(MatchResults.WIN))

    @Test
    fun loseMapsToLoseTone() = assertEquals(GameCardTone.Lose, cardToneFor(MatchResults.LOSE))

    // ── 三态右条角色名（完成/未完成/未知）──

    @Test
    fun finishedMapsToFinishedTone() = assertEquals(GameCardTone.Finished, cardToneFor(MatchResults.FINISHED))

    @Test
    fun unfinishedMapsToUnfinishedTone() = assertEquals(GameCardTone.Unfinished, cardToneFor(MatchResults.UNFINISHED))

    @Test
    fun nullMapsToUnknownTone() = assertEquals(GameCardTone.Unknown, cardToneFor(null))

    @Test
    fun unrecognizedMapsToUnknownTone() = assertEquals(GameCardTone.Unknown, cardToneFor("WHATEVER"))
}
