package com.cftx.terminal.data.update

import android.content.Context
import com.cftx.terminal.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Built-in APK self-updater backed by GitHub Releases `latest.json`.
 * Strictly enforces SHA-256 integrity verification before allowing installation.
 */
class UpdateChecker(
    private val context: Context,
    private val manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    suspend fun checkForUpdate(): UpdateState = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Checking

        val request = Request.Builder()
            .url(manifestUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()

        val result = runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val msg = if (response.code == 404) {
                        "No release manifest published yet (HTTP 404)."
                    } else {
                        "Update server returned HTTP ${response.code}."
                    }
                    return@use UpdateState.Error(msg)
                }

                val body = response.body?.string().orEmpty()
                val manifest = parseManifest(body)
                    ?: return@use UpdateState.Error("Invalid latest.json manifest format.")

                if (!Sha256Verifier.isValidSha256Format(manifest.sha256)) {
                    return@use UpdateState.Error("Manifest rejected: invalid SHA-256 checksum.")
                }

                if (manifest.versionCode > BuildConfig.VERSION_CODE) {
                    UpdateState.UpdateAvailable(manifest)
                } else {
                    UpdateState.UpToDate(BuildConfig.VERSION_NAME)
                }
            }
        }.getOrElse { ex ->
            UpdateState.Error(ex.message ?: "Unable to reach GitHub Releases.")
        }

        _state.value = result
        result
    }

    /**
     * Downloads the APK from [manifest.apkUrl] and mandatorily verifies its SHA-256 checksum.
     * Deletes the file immediately if verification fails.
     */
    suspend fun downloadAndVerifyApk(manifest: ReleaseManifest): UpdateState = withContext(Dispatchers.IO) {
        if (!manifest.apkUrl.startsWith("https://")) {
            val err = UpdateState.Error("Refused non-HTTPS APK download URL.")
            _state.value = err
            return@withContext err
        }

        if (!Sha256Verifier.isValidSha256Format(manifest.sha256)) {
            val err = UpdateState.Error("Download aborted: manifest SHA-256 is missing or malformed.")
            _state.value = err
            return@withContext err
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeVersion = manifest.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetApk = File(updatesDir, "cftx-$safeVersion.apk")

        _state.value = UpdateState.Downloading(manifest, 0f)

        val request = Request.Builder()
            .url(manifest.apkUrl)
            .get()
            .build()

        val result = runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use UpdateState.Error("APK download failed (HTTP ${response.code}).")
                }

                val responseBody = response.body
                    ?: return@use UpdateState.Error("Empty APK download response.")

                val totalBytes = responseBody.contentLength()
                var downloadedBytes = 0L
                val buffer = ByteArray(16 * 1024)

                responseBody.byteStream().use { input ->
                    FileOutputStream(targetApk).use { output ->
                        var bytesRead = input.read(buffer)
                        while (bytesRead != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            if (totalBytes > 0L) {
                                val progress = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                _state.value = UpdateState.Downloading(manifest, progress)
                            }
                            bytesRead = input.read(buffer)
                        }
                        output.flush()
                    }
                }
            }

            _state.value = UpdateState.VerifyingSha256(manifest)
            val verification = Sha256Verifier.verify(targetApk, manifest.sha256)
            if (!verification.matches) {
                targetApk.delete()
                UpdateState.Error(verification.reason ?: "SHA-256 verification failed. APK deleted.")
            } else {
                UpdateState.ReadyToInstall(
                    manifest = manifest,
                    apkFile = targetApk,
                    verifiedSha256 = verification.actualSha256
                )
            }
        }.getOrElse { ex ->
            targetApk.delete()
            UpdateState.Error(ex.message ?: "APK download failed.")
        }

        _state.value = result
        result
    }

    fun resetState() {
        _state.value = UpdateState.Idle
    }

    companion object {
        internal fun parseManifest(jsonText: String): ReleaseManifest? {
            return runCatching {
                val json = JSONObject(jsonText)
                val versionCode = json.optInt("versionCode", -1)
                val versionName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val sha256 = json.optString("sha256", "").trim()
                val releaseNotes = json.optString("releaseNotes", "").trim()
                val mandatory = json.optBoolean("mandatory", false)

                if (versionCode <= 0 || versionName.isBlank() || apkUrl.isBlank() || sha256.isBlank()) {
                    return null
                }

                ReleaseManifest(
                    versionCode = versionCode,
                    versionName = versionName,
                    apkUrl = apkUrl,
                    sha256 = sha256,
                    releaseNotes = releaseNotes,
                    mandatory = mandatory
                )
            }.getOrNull()
        }
    }
}
