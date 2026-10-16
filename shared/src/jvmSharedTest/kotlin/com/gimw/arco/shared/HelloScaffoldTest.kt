package com.gimw.arco.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class HelloScaffoldTest {
    @Test
    fun greetingIsVisibleFromBothJvmTargets() {
        assertEquals("arco-shared", HelloScaffold.greeting())
    }
}
