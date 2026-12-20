package com.cftx.terminal.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Handles REQUEST_INSTALL_PACKAGES permission flow and launches Android package installer
 * via FileProvider only for SHA-256 verified APK files.
 */
class ApkInstaller(private val context: Context) {

    sealed interface InstallOutcome {
        data object LaunchedInstaller : InstallOutcome
        data object PermissionSettingsOpened : InstallOutcome
        data class Failed(val reason: String) : InstallOutcome
    }

    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings(): Intent {
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun installVerifiedApk(apkFile: File, expectedSha256: String): InstallOutcome {
        if (!apkFile.exists()) {
            return InstallOutcome.Failed("APK file not found.")
        }

        // Defense-in-depth: re-verify SHA-256 right before launching system installer
        val check = Sha256Verifier.verify(apkFile, expectedSha256)
        if (!check.matches) {
            apkFile.delete()
            return InstallOutcome.Failed(check.reason ?: "SHA-256 re-verification failed. Aborted.")
        }

        if (!canRequestPackageInstalls()) {
            return runCatching {
                context.startActivity(openInstallPermissionSettings())
                InstallOutcome.PermissionSettingsOpened
            }.getOrElse { ex ->
                InstallOutcome.Failed("Unable to open install permission settings: ${ex.message}")
            }
        }

        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallOutcome.LaunchedInstaller
        }.getOrElse { ex ->
            InstallOutcome.Failed("Failed to start APK installer: ${ex.message}")
        }
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
