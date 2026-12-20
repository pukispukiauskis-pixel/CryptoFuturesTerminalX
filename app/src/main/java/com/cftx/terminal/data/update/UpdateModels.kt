package com.cftx.terminal.data.update

import java.io.File

data class ReleaseManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val releaseNotes: String = "",
    val mandatory: Boolean = false
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersionName: String) : UpdateState
    data class UpdateAvailable(val manifest: ReleaseManifest) : UpdateState
    data class Downloading(val manifest: ReleaseManifest, val progress: Float) : UpdateState
    data class VerifyingSha256(val manifest: ReleaseManifest) : UpdateState
    data class ReadyToInstall(
        val manifest: ReleaseManifest,
        val apkFile: File,
        val verifiedSha256: String
    ) : UpdateState
    data class Error(val message: String) : UpdateState
}
