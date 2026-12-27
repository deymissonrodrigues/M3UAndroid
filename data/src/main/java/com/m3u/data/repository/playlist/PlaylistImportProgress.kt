package com.m3u.data.repository.playlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a running Xtream import is. Imports are serialised, so one value is enough. */
data class PlaylistImportStep(
    val phase: Phase,
    val done: Int,
    /** Null while the server has not told how much there is. */
    val total: Int? = null,
) {
    enum class Phase { CONNECTING, CHANNELS, MOVIES, SERIES, SAVING }
}

object PlaylistImportProgress {
    private val _step = MutableStateFlow<PlaylistImportStep?>(null)
    val step: StateFlow<PlaylistImportStep?> = _step.asStateFlow()

    internal fun report(step: PlaylistImportStep?) {
        _step.value = step
    }
}
