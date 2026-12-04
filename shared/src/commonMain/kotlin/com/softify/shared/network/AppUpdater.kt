package com.softify.shared.network

import com.softify.shared.domain.ReleaseInfo
import kotlinx.coroutines.flow.StateFlow

enum class UpdateProgress {
    IDLE,
    DOWNLOADING,
    READY,
    INSTALLING,
    ERROR,
}

interface AppUpdater {
    val status: StateFlow<UpdateProgress>

    suspend fun downloadAndInstall(
        release: ReleaseInfo,
        onProgress: (Float) -> Unit = {},
    ): Result<String>
}

expect fun createAppUpdater(): AppUpdater
