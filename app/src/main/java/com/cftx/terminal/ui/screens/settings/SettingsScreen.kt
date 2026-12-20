package com.cftx.terminal.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cftx.terminal.BuildConfig
import com.cftx.terminal.data.update.ReleaseManifest
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
import com.cftx.terminal.domain.engine.TerminalSessionState
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun SettingsScreen(
    session: TerminalSessionState,
    biometricEnabled: Boolean,
    updateState: UpdateState,
    installFeedback: String?,
    onConfigureApiKeys: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onCheckForUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseManifest) -> Unit,
    onInstallVerifiedApk: () -> Unit,
    onRefreshHealth: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "TERMINAL SETTINGS",
            color = CftxColors.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.0.sp
        )

        // 1. Bybit Mainnet Connection & Encrypted API Keys Card
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = CftxColors.LiqOrange,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Bybit Mainnet API Vault",
                            color = CftxColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val isConfigured = session.apiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED
                        Text(
                            text = if (isConfigured) {
                                "AES-256 Encrypted • ${session.maskedApiKey ?: "Configured"}"
                            } else {
                                "No Bybit API keys configured"
                            },
                            color = if (isConfigured) CftxColors.LongGreen else CftxColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Mainnet Endpoint",
                        color = CftxColors.TextMuted,
                        fontSize = 11.sp
                    )
                    Text(
                        text = if (session.mainnetReachable) {
                            "api.bybit.com • ${session.latencyMs ?: 0}ms"
                        } else {
                            "api.bybit.com • Standby"
                        },
                        color = CftxColors.TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                OutlinedButton(
                    onClick = onRefreshHealth,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, CftxColors.Border)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = CftxColors.TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "PING",
                        color = CftxColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onConfigureApiKeys,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
            ) {
                Text(
                    text = "MANAGE BYBIT API KEYS",
                    color = CftxColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
        }

        // 2. Security & Biometrics Card
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Fingerprint,
                        contentDescription = null,
                        tint = CftxColors.BiometricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Biometric Quick Unlock",
                            color = CftxColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Require Touch ID / Face ID at terminal entry",
                            color = CftxColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
                Switch(
                    checked = biometricEnabled,
                    onCheckedChange = onToggleBiometric,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.AccentPurple,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }
        }

        // 3. Built-in Direct APK Self-Updater (GitHub Releases + Mandatory SHA-256)
        SettingsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.CloudDownload,
                    contentDescription = null,
                    tint = CftxColors.AccentPurpleBright,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Built-in Terminal Updater",
                        color = CftxColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Current build: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}) • SHA-256 verified",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (updateState) {
                UpdateState.Idle -> {
                    Text(
                        text = "Checks GitHub Releases latest.json directly and verifies SHA-256 before installing.",
                        color = CftxColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }

                UpdateState.Checking -> {
                    Text(
                        text = "Checking GitHub Releases manifest…",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50)),
                        color = CftxColors.AccentPurple,
                        trackColor = CftxColors.InputSurface
                    )
                }

                is UpdateState.UpToDate -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = CftxColors.LongGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Terminal is up to date (v${updateState.currentVersionName}).",
                            color = CftxColors.LongGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is UpdateState.UpdateAvailable -> {
                    Text(
                        text = "New release available: v${updateState.manifest.versionName}",
                        color = CftxColors.LiqOrange,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (updateState.manifest.releaseNotes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = updateState.manifest.releaseNotes,
                            color = CftxColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onDownloadUpdate(updateState.manifest) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LongGreen)
                    ) {
                        Text(
                            text = "DOWNLOAD & VERIFY SHA-256",
                            color = CftxColors.Background,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                is UpdateState.Downloading -> {
                    val pct = (updateState.progress * 100).toInt()
                    Text(
                        text = "Downloading v${updateState.manifest.versionName}… $pct%",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { updateState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = CftxColors.AccentPurple,
                        trackColor = CftxColors.InputSurface
                    )
                }

                is UpdateState.VerifyingSha256 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = CftxColors.AccentPurpleBright,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Verifying APK SHA-256 cryptographic checksum…",
                            color = CftxColors.AccentPurpleBright,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = CftxColors.LongGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SHA-256 verified (${updateState.verifiedSha256.take(16)}…)",
                            color = CftxColors.LongGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onInstallVerifiedApk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LongGreen)
                    ) {
                        Text(
                            text = "INSTALL v${updateState.manifest.versionName}",
                            color = CftxColors.Background,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                is UpdateState.Error -> {
                    Text(
                        text = updateState.message,
                        color = CftxColors.ShortRed,
                        fontSize = 12.sp
                    )
                }
            }

            if (installFeedback != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = installFeedback,
                    color = CftxColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onCheckForUpdate,
                enabled = updateState !is UpdateState.Checking &&
                    updateState !is UpdateState.Downloading &&
                    updateState !is UpdateState.VerifyingSha256,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CftxColors.Border)
            ) {
                Text(
                    text = "CHECK FOR UPDATES",
                    color = CftxColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp
                )
            }
        }

        // 4. Sign Out
        OutlinedButton(
            onClick = onSignOut,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, CftxColors.ShortRed.copy(alpha = 0.55f))
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Logout,
                contentDescription = null,
                tint = CftxColors.ShortRed,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "LOCK TERMINAL & SIGN OUT",
                color = CftxColors.ShortRed,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun SettingsCard(
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        content()
    }
}
