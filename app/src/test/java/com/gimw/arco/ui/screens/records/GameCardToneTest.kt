package com.gimw.arco.ui.screens.records

import com.gimw.arco.domain.stats.MatchResults
import org.junit.Assert.assertEquals
import org.junit.Test

/** 施工单 D：卡片三态背景纯映射（四态 + null，另验未识别值兜底）。 */
class GameCardToneTest {

    @Test
    fun winMapsToWinTone() = assertEquals(GameCardTone.Win, cardToneFor(MatchResults.WIN))

    @Test
    fun loseMapsToLoseTone() = assertEquals(GameCardTone.Lose, cardToneFor(MatchResults.LOSE))

    @Test
    fun finishedMapsToDoneTone() = assertEquals(GameCardTone.Done, cardToneFor(MatchResults.FINISHED))

    @Test
    fun unfinishedMapsToDoneTone() = assertEquals(GameCardTone.Done, cardToneFor(MatchResults.UNFINISHED))

    @Test
    fun nullMapsToDoneTone() = assertEquals(GameCardTone.Done, cardToneFor(null))

    @Test
    fun unrecognizedMapsToDoneTone() = assertEquals(GameCardTone.Done, cardToneFor("WHATEVER"))
}
