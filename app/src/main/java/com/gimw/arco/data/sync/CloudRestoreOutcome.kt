package com.gimw.arco.data.sync

sealed interface CloudRestoreOutcome {
    data class Skipped(val reason: String? = null) : CloudRestoreOutcome
    data class Merged(val matches: Int, val levelStats: Int, val seasons: Int) : CloudRestoreOutcome
    data class Failed(val reason: String) : CloudRestoreOutcome
}
