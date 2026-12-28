package com.cftx.terminal.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.BuildConfig
import com.cftx.terminal.data.local.StrategyFilterMode
import com.cftx.terminal.data.local.TradingMode
import com.cftx.terminal.data.update.UpdateState
import com.cftx.terminal.domain.engine.ApiKeyStatus
import com.cftx.terminal.domain.engine.EntryOrderType
import com.cftx.terminal.ui.components.BybitApiKeysDialog
import com.cftx.terminal.ui.theme.CftxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val RISK_DEFAULTS = listOf(0.5, 1.0, 1.5, 2.0)
private val LEVERAGE_PRESETS = listOf(1, 2, 3, 5, 10, 20, 50)
private val DEMO_BALANCE_PRESETS = listOf(50.0, 100.0, 250.0, 500.0, 1000.0)

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val isLiveApiConnected = uiState.apiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED
    val isDemoApiConnected = uiState.demoApiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED
    val isDemoActive = uiState.tradingMode == TradingMode.DEMO
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var apiExpanded by remember { mutableStateOf(true) }
    var alertsExpanded by remember { mutableStateOf(true) }
    var riskExpanded by remember { mutableStateOf(true) }
    var backupExpanded by remember { mutableStateOf(true) }
    var updatesExpanded by remember { mutableStateOf(true) }
    var pendingNotificationAction by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (granted) {
            when (action) {
                "ENABLE_BG" -> viewModel.setBackgroundAlertsEnabled(context, true)
                "SEND_TEST" -> viewModel.sendTestNotification()
            }
        } else {
            viewModel.onNotificationPermissionDenied()
        }
    }

    fun requestOrRunNotificationAction(action: String, onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) {
                onGranted()
            } else {
                pendingNotificationAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            onGranted()
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val payload = viewModel.buildJsonBackupPayload()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Unable to open destination file.")
                }
            }.onSuccess {
                viewModel.setBackupFeedback(
                    success = true,
                    message = "JSON backup exported (API keys excluded)."
                )
            }.onFailure { err ->
                viewModel.setBackupFeedback(
                    success = false,
                    message = "Backup export failed: ${err.message}"
                )
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Unable to read selected backup file.")
                }
            }.onSuccess { jsonText ->
                viewModel.importJsonBackupPayload(jsonText)
            }.onFailure { err ->
                viewModel.setBackupFeedback(
                    success = false,
                    message = "Unable to open backup file: ${err.message}"
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CftxColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "TERMINAL SETTINGS",
            color = CftxColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.9.sp
        )

        // SECTION 1: Bybit API & Security (with DEMO / LIVE switcher & separate encrypted keys)
        CollapsibleSettingsSection(
            title = "Bybit API & Security",
            subtitle = if (isDemoActive) {
                if (isDemoApiConnected) "DEMO MODE • ${uiState.maskedDemoApiKey ?: "AES-256"}" else "DEMO MODE • KEYS NOT CONFIGURED"
            } else {
                if (isLiveApiConnected) "LIVE MAINNET • ${uiState.maskedApiKey ?: "AES-256"}" else "LIVE MAINNET • NOT CONFIGURED"
            },
            subtitleColor = if (isDemoActive) CftxColors.LiqOrange else if (isLiveApiConnected) CftxColors.LongGreen else CftxColors.LiqOrange,
            icon = Icons.Outlined.Key,
            iconTint = if (isDemoActive) CftxColors.LiqOrange else CftxColors.LongGreen,
            expanded = apiExpanded,
            onToggle = { apiExpanded = !apiExpanded }
        ) {
            // Trading Mode Switcher: DEMO (api-demo.bybit.com) vs LIVE (api.bybit.com)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDemoActive) CftxColors.LiqOrange.copy(alpha = 0.12f) else CftxColors.InputSurface)
                    .border(
                        width = 1.dp,
                        color = if (isDemoActive) CftxColors.LiqOrange.copy(alpha = 0.65f) else CftxColors.Border,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TRADING ENVIRONMENT",
                            color = CftxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isDemoActive) "BYBIT DEMO (api-demo.bybit.com)" else "BYBIT LIVE MAINNET (api.bybit.com)",
                            color = if (isDemoActive) CftxColors.LiqOrange else CftxColors.LongGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    OutlinedButton(
                        onClick = viewModel::pingMainnet,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, CftxColors.Border),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = CftxColors.TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = uiState.latencyMs?.let { "${it}ms" } ?: "PING",
                            color = CftxColors.TextPrimary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TradingMode.entries.forEach { modeOption ->
                        val selected = uiState.tradingMode == modeOption
                        val accent = if (modeOption == TradingMode.DEMO) CftxColors.LiqOrange else CftxColors.LongGreen
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) accent.copy(alpha = 0.22f) else CftxColors.Card)
                                .border(
                                    width = if (selected) 1.3.dp else 1.dp,
                                    color = if (selected) accent else CftxColors.Border,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable { viewModel.requestTradingMode(modeOption) }
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (modeOption == TradingMode.DEMO) "DEMO" else "LIVE",
                                color = if (selected) accent else CftxColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = if (modeOption == TradingMode.DEMO) "api-demo.bybit.com" else "api.bybit.com",
                                color = if (selected) CftxColors.TextPrimary else CftxColors.TextMuted,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 1A. LIVE Mainnet API Keys Card
            ApiKeysEnvironmentCard(
                title = "Bybit Mainnet (LIVE) API Keys",
                endpointHint = "https://api.bybit.com",
                isConnected = isLiveApiConnected,
                maskedKey = uiState.maskedApiKey,
                accentColor = CftxColors.LongGreen,
                buttonColor = CftxColors.AccentPurple,
                onConnectOrUpdate = { viewModel.openApiKeysDialog(TradingMode.LIVE) },
                onDelete = { viewModel.requestDeleteApiKeys(TradingMode.LIVE) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 1B. DEMO API Keys Card (stored separately in SecureVault)
            ApiKeysEnvironmentCard(
                title = "Bybit Demo API Keys",
                endpointHint = "https://api-demo.bybit.com",
                isConnected = isDemoApiConnected,
                maskedKey = uiState.maskedDemoApiKey,
                accentColor = CftxColors.LiqOrange,
                buttonColor = CftxColors.LiqOrange,
                onConnectOrUpdate = { viewModel.openApiKeysDialog(TradingMode.DEMO) },
                onDelete = { viewModel.requestDeleteApiKeys(TradingMode.DEMO) }
            )

            // 1C. Demo Virtual Balance Cap Card (shown ONLY when DEMO mode is active)
            if (isDemoActive) {
                Spacer(modifier = Modifier.height(10.dp))
                DemoVirtualBalanceCard(
                    enabled = uiState.demoBalanceConfig.enabled,
                    startingBalanceInput = uiState.demoStartingBalanceInput,
                    startingBalanceUsdt = uiState.demoBalanceConfig.startingBalanceUsdt,
                    realizedDemoPnlUsdt = uiState.realizedDemoPnlUsdt,
                    virtualDemoBalanceUsdt = uiState.virtualDemoBalanceUsdt,
                    feedback = uiState.demoBalanceFeedback,
                    onToggleEnabled = viewModel::setDemoCapEnabled,
                    onInputChange = viewModel::onDemoStartingBalanceInputChanged,
                    onApplyInput = viewModel::applyDemoStartingBalanceInput,
                    onSelectPreset = viewModel::selectDemoStartingBalancePreset,
                    onResetDemoBalance = viewModel::resetDemoBalance
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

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
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Biometric Login (BiometricPrompt)",
                            color = CftxColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Unlock terminal with Fingerprint / Face ID",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }

                Switch(
                    checked = uiState.biometricEnabled,
                    onCheckedChange = viewModel::setBiometricEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.AccentPurple,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }
        }

        // SECTION 2: Background Signal Alerts (15m WorkManager + Test Notification)
        CollapsibleSettingsSection(
            title = "Signal Alerts & Background Scanner",
            subtitle = if (uiState.backgroundAlertsEnabled) "ACTIVE • Scans Watchlist every 15m" else "PAUSED • Enable for push alerts",
            subtitleColor = if (uiState.backgroundAlertsEnabled) CftxColors.LongGreen else CftxColors.TextSecondary,
            icon = Icons.Outlined.NotificationsActive,
            iconTint = CftxColors.AccentPurpleBright,
            expanded = alertsExpanded,
            onToggle = { alertsExpanded = !alertsExpanded }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Background Signal Alerts (15m)",
                        color = CftxColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Scans Watchlist pairs in background via WorkManager with sound, vibration & 1h duplicate suppression",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = uiState.backgroundAlertsEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            requestOrRunNotificationAction("ENABLE_BG") {
                                viewModel.setBackgroundAlertsEnabled(context, true)
                            }
                        } else {
                            viewModel.setBackgroundAlertsEnabled(context, false)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.LongGreen,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = {
                    requestOrRunNotificationAction("SEND_TEST") {
                        viewModel.sendTestNotification()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CftxColors.AccentPurple.copy(alpha = 0.8f))
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = CftxColors.AccentPurpleBright,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "TEST NOTIFICATION",
                    color = CftxColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp
                )
            }

            if (uiState.alertFeedback != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.alertFeedback!!,
                    color = if (uiState.alertFeedbackIsError) CftxColors.ShortRed else CftxColors.LongGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // SECTION 3: Risk & Trading Defaults
        val risk = uiState.riskSettings
        CollapsibleSettingsSection(
            title = "Risk & Trading Defaults",
            subtitle = "${risk.strategyMode.displayName} (${risk.strategyMode.timeframesLabel}) • Risk ${"%.1f".format(Locale.US, risk.defaultRiskPercent)}% • ${risk.defaultLeverage}X/${risk.maxLeverage}X",
            subtitleColor = CftxColors.TextSecondary,
            icon = Icons.Outlined.Tune,
            iconTint = CftxColors.AccentPurpleBright,
            expanded = riskExpanded,
            onToggle = { riskExpanded = !riskExpanded }
        ) {
            Text(
                text = "SIGNAL FILTER MODE",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StrategyFilterMode.entries.forEach { mode ->
                    val selected = risk.strategyMode == mode
                    val desc = if (mode == StrategyFilterMode.STRICT) {
                        "4h EMA200 + ADX>18\n1h EMA50 • R:R ≥ 1:2"
                    } else {
                        "1h EMA100 + ADX>15\n15m EMA21 • R:R ≥ 1:1.5"
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) CftxColors.AccentPurple.copy(alpha = 0.22f)
                                else CftxColors.InputSurface
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { viewModel.setStrategyMode(mode) }
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = "${mode.displayName.uppercase()} (${mode.timeframesLabel})",
                            color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = desc,
                            color = if (selected) CftxColors.AccentPurpleBright else CftxColors.TextMuted,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "DEFAULT RISK PER TRADE",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RISK_DEFAULTS.forEach { preset ->
                    val selected = kotlin.math.abs(risk.defaultRiskPercent - preset) < 0.05
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) CftxColors.AccentPurple.copy(alpha = 0.24f)
                                else CftxColors.InputSurface
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { viewModel.setDefaultRiskPercent(preset) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${"%.1f".format(Locale.US, preset)}%",
                            color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // DEFAULT LEVERAGE (min = 1x, up to Max Leverage)
            Text(
                text = "DEFAULT LEVERAGE: ${risk.defaultLeverage}X",
                color = CftxColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LEVERAGE_PRESETS.forEach { lev ->
                    val enabled = lev <= risk.maxLeverage
                    val selected = risk.defaultLeverage == lev
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    selected -> CftxColors.AccentPurple.copy(alpha = 0.24f)
                                    else -> CftxColors.InputSurface
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable(enabled = enabled) { viewModel.setDefaultLeverage(lev) }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${lev}X",
                            color = when {
                                selected -> CftxColors.TextPrimary
                                enabled -> CftxColors.TextSecondary
                                else -> CftxColors.TextMuted.copy(alpha = 0.45f)
                            },
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold
                        )
                    }
                }
            }

            if (risk.maxLeverage > 1) {
                Slider(
                    value = risk.defaultLeverage.toFloat(),
                    onValueChange = { viewModel.setDefaultLeverage(it.roundToInt()) },
                    valueRange = 1f..risk.maxLeverage.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = CftxColors.TextPrimary,
                        activeTrackColor = CftxColors.AccentPurple,
                        inactiveTrackColor = CftxColors.Border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // MAX ALLOWED LEVERAGE (min = 1x, max = 50x)
            Text(
                text = "MAX ALLOWED LEVERAGE: ${risk.maxLeverage}X",
                color = CftxColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LEVERAGE_PRESETS.forEach { lev ->
                    val selected = risk.maxLeverage == lev
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (selected) CftxColors.AccentPurple.copy(alpha = 0.24f)
                                else CftxColors.InputSurface
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) CftxColors.AccentPurple else CftxColors.Border,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable { viewModel.setMaxLeverage(lev) }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${lev}X",
                            color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold
                        )
                    }
                }
            }

            Slider(
                value = risk.maxLeverage.toFloat(),
                onValueChange = { viewModel.setMaxLeverage(it.roundToInt()) },
                valueRange = 1f..50f,
                colors = SliderDefaults.colors(
                    thumbColor = CftxColors.TextPrimary,
                    activeTrackColor = CftxColors.AccentPurple,
                    inactiveTrackColor = CftxColors.Border
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Default Margin Mode",
                    color = CftxColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CftxColors.InputSurface)
                        .border(1.dp, CftxColors.Border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = risk.marginMode,
                        color = CftxColors.LongGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

            // ENTRY ORDER TYPE: Limit (Maker) vs Market
            Text(
                text = "ENTRY ORDER TYPE",
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EntryOrderType.entries.forEach { orderType ->
                    val selected = risk.entryOrderType == orderType
                    val accent = if (orderType == EntryOrderType.LIMIT_MAKER) {
                        CftxColors.LongGreen
                    } else {
                        CftxColors.AccentPurple
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) accent.copy(alpha = 0.20f)
                                else CftxColors.InputSurface
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) accent else CftxColors.Border,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { viewModel.setEntryOrderType(orderType) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = orderType.displayName,
                            color = if (selected) CftxColors.TextPrimary else CftxColors.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = if (risk.entryOrderType == EntryOrderType.LIMIT_MAKER) {
                    "PostOnly Limit (0.02% Maker fee). Auto Multi-TP išstatomas tik užsipildžius pozicijai."
                } else {
                    "Momentinis Market įėjimas (0.055% Taker fee, IOC)."
                },
                color = CftxColors.TextSecondary,
                fontSize = 11.sp
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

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
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = CftxColors.LongGreen,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(9.dp))
                    Column {
                        Text(
                            text = "Block orders if Liquidation is closer than SL",
                            color = CftxColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Mandatory isolated margin liquidation guard",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = risk.blockUnsafeLiquidation,
                    onCheckedChange = viewModel::setBlockUnsafeLiquidation,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.LongGreen,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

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
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = CftxColors.AccentPurpleBright,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(9.dp))
                    Column {
                        Text(
                            text = "Auto Multi-TP (50% / 30% / 20%)",
                            color = CftxColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (risk.autoMultiTpEnabled) {
                                "Automatiškai išstato 3 reduceOnly TP Limit orderius (TP1/TP2/TP3)"
                            } else {
                                "Išjungta — vienas pilnas TP2 su įėjimo orderiu"
                            },
                            color = CftxColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = risk.autoMultiTpEnabled,
                    onCheckedChange = viewModel::setAutoMultiTpEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.AccentPurple,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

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
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = CftxColors.LongGreen,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(9.dp))
                    Column {
                        Text(
                            text = "Auto SL → Breakeven after TP1",
                            color = CftxColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Kiekio sumažėjus ~50% (TP1), automatiškai perkelia SL į Entry ±0.1%",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = risk.autoBreakevenAfterTp1Enabled,
                    onCheckedChange = viewModel::setAutoBreakevenAfterTp1Enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.LongGreen,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
            Spacer(modifier = Modifier.height(10.dp))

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
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = CftxColors.LiqOrange,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(9.dp))
                    Column {
                        Text(
                            text = "BTC Trend Alignment (Altcoins)",
                            color = CftxColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Praleidžia altkoinų signalus tik jei BTCUSDT nejuda priešinga kryptimi",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = risk.btcTrendAlignmentEnabled,
                    onCheckedChange = viewModel::setBtcTrendAlignmentEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CftxColors.TextPrimary,
                        checkedTrackColor = CftxColors.LiqOrange,
                        uncheckedThumbColor = CftxColors.TextSecondary,
                        uncheckedTrackColor = CftxColors.InputSurface
                    )
                )
            }
        }

        // SECTION 3: Backup & Data (Local JSON Export / Import — NEVER exports API keys)
        CollapsibleSettingsSection(
            title = "Backup & Data",
            subtitle = "Local JSON trade history, journal & risk defaults",
            subtitleColor = CftxColors.TextSecondary,
            icon = Icons.Outlined.Backup,
            iconTint = CftxColors.BiometricCyan,
            expanded = backupExpanded,
            onToggle = { backupExpanded = !backupExpanded }
        ) {
            Text(
                text = "Exports and restores closed/open trade history, Journal Tags, notes, and risk defaults as a portable JSON file. Bybit API keys are NEVER exported.",
                color = CftxColors.TextSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                        exportBackupLauncher.launch("cftx_backup_$stamp.json")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CftxColors.AccentPurple)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Backup,
                        contentDescription = null,
                        tint = CftxColors.AccentPurpleBright,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "EXPORT JSON",
                        color = CftxColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                OutlinedButton(
                    onClick = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CftxColors.Border)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.UploadFile,
                        contentDescription = null,
                        tint = CftxColors.BiometricCyan,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "IMPORT JSON",
                        color = CftxColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            if (uiState.backupFeedback != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = uiState.backupFeedback!!,
                    color = if (uiState.backupIsError) CftxColors.ShortRed else CftxColors.LongGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // SECTION 4: App Updates (Self-Update via GitHub Releases + Mandatory SHA-256)
        val updateSubtitle = when (val u = updateState) {
            is UpdateState.UpToDate -> "v${BuildConfig.VERSION_NAME} • Up to date"
            is UpdateState.UpdateAvailable -> "Update available: v${u.manifest.versionName}"
            is UpdateState.ReadyToInstall -> "v${u.manifest.versionName} • SHA-256 verified"
            is UpdateState.Checking -> "Checking GitHub Releases…"
            is UpdateState.Downloading -> "Downloading ${(u.progress * 100).toInt()}%…"
            is UpdateState.VerifyingSha256 -> "Verifying SHA-256…"
            else -> "Current version: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})"
        }
        val updateSubtitleColor = when (updateState) {
            is UpdateState.UpToDate, is UpdateState.ReadyToInstall -> CftxColors.LongGreen
            is UpdateState.UpdateAvailable -> CftxColors.LiqOrange
            is UpdateState.Error -> CftxColors.ShortRed
            else -> CftxColors.TextSecondary
        }

        CollapsibleSettingsSection(
            title = "App Updates (Self-Update)",
            subtitle = updateSubtitle,
            subtitleColor = updateSubtitleColor,
            icon = Icons.Outlined.CloudDownload,
            iconTint = CftxColors.LongGreen,
            expanded = updatesExpanded,
            onToggle = { updatesExpanded = !updatesExpanded }
        ) {
            Text(
                text = "Installed build: v${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})",
                color = CftxColors.TextSecondary,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(10.dp))

            when (val state = updateState) {
                UpdateState.Idle -> {
                    Text(
                        text = "Checks latest.json on GitHub Releases and enforces SHA-256 integrity verification before APK install.",
                        color = CftxColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                UpdateState.Checking -> {
                    Text(
                        text = "Checking GitHub Releases latest.json…",
                        color = CftxColors.AccentPurpleBright,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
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
                            text = "Up to date (v${state.currentVersionName})",
                            color = CftxColors.LongGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                is UpdateState.UpdateAvailable -> {
                    Text(
                        text = "Update available: v${state.manifest.versionName}",
                        color = CftxColors.LiqOrange,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (state.manifest.releaseNotes.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = state.manifest.releaseNotes,
                            color = CftxColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.downloadAndVerifyUpdate(state.manifest) },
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
                    val pct = (state.progress * 100).toInt()
                    Text(
                        text = "Downloading v${state.manifest.versionName}… $pct%",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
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
                            fontWeight = FontWeight.SemiBold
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
                            text = "SHA-256 Verified: ${state.verifiedSha256.take(18)}…",
                            color = CftxColors.LongGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = viewModel::installVerifiedUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LongGreen)
                    ) {
                        Text(
                            text = "INSTALL UPDATE (v${state.manifest.versionName})",
                            color = CftxColors.Background,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                is UpdateState.Error -> {
                    Text(
                        text = state.message,
                        color = CftxColors.ShortRed,
                        fontSize = 12.sp
                    )
                }
            }

            if (uiState.installFeedback != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = uiState.installFeedback!!,
                    color = CftxColors.TextSecondary,
                    fontSize = 11.5.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = viewModel::checkForUpdate,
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

        // Sign Out Button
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

        Spacer(modifier = Modifier.height(6.dp))
    }

    val editingMode = uiState.editingKeysForMode
    if (editingMode != null) {
        val hasKeys = if (editingMode == TradingMode.DEMO) isDemoApiConnected else isLiveApiConnected
        BybitApiKeysDialog(
            initialApiKey = viewModel.getStoredApiKeyForEdit(editingMode),
            hasExistingKeys = hasKeys,
            tradingMode = editingMode,
            onSave = { key, secret -> viewModel.saveApiKeys(editingMode, key, secret) },
            onClear = { viewModel.deleteApiKeys(editingMode) },
            onDismiss = viewModel::dismissApiKeysDialog
        )
    }

    val deletingMode = uiState.deletingKeysForMode
    if (deletingMode != null) {
        val envTitle = if (deletingMode == TradingMode.DEMO) "Bybit Demo" else "Bybit Mainnet"
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteApiKeys,
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Delete $envTitle API Keys?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "This permanently removes your encrypted $envTitle API Key and Secret from this device's AndroidKeyStore vault.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.deleteApiKeys(deletingMode) },
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.ShortRed),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "DELETE KEYS",
                        color = CftxColors.TextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteApiKeys) {
                    Text(
                        text = "CANCEL",
                        color = CftxColors.TextSecondary
                    )
                }
            }
        )
    }

    if (uiState.showConfirmLiveModeDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSwitchToLiveDialog,
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Perjungti į LIVE Mainnet?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Visi nauji orderiai bus vykdomi tikrais pinigais Bybit Mainnet (api.bybit.com). Ar tikrai norite išeiti iš DEMO režimo?",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmSwitchToLive,
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LongGreen),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "SWITCH TO LIVE",
                        color = CftxColors.Background,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissSwitchToLiveDialog) {
                    Text(
                        text = "STAY IN DEMO",
                        color = CftxColors.LiqOrange,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun ApiKeysEnvironmentCard(
    title: String,
    endpointHint: String,
    isConnected: Boolean,
    maskedKey: String?,
    accentColor: Color,
    buttonColor: Color,
    onConnectOrUpdate: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.InputSurface)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = CftxColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (isConnected && !maskedKey.isNullOrBlank()) "$endpointHint • $maskedKey" else endpointHint,
                    color = CftxColors.TextMuted,
                    fontSize = 10.5.sp
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isConnected) accentColor.copy(alpha = 0.16f) else CftxColors.Card)
                    .border(
                        width = 1.dp,
                        color = if (isConnected) accentColor.copy(alpha = 0.6f) else CftxColors.Border,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isConnected) "CONNECTED" else "NOT SET",
                    color = if (isConnected) accentColor else CftxColors.TextMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onConnectOrUpdate,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = buttonColor)
            ) {
                Text(
                    text = if (isConnected) "UPDATE KEYS" else "CONNECT KEYS",
                    color = if (buttonColor == CftxColors.LiqOrange) CftxColors.Background else CftxColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            if (isConnected) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier.height(38.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CftxColors.ShortRed.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete API Keys",
                        tint = CftxColors.ShortRed,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoVirtualBalanceCard(
    enabled: Boolean,
    startingBalanceInput: String,
    startingBalanceUsdt: Double,
    realizedDemoPnlUsdt: Double,
    virtualDemoBalanceUsdt: Double,
    feedback: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onInputChange: (String) -> Unit,
    onApplyInput: () -> Unit,
    onSelectPreset: (Double) -> Unit,
    onResetDemoBalance: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.LiqOrange.copy(alpha = 0.08f))
            .border(1.dp, CftxColors.LiqOrange.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DEMO VIRTUAL BALANCE CAP",
                    color = CftxColors.LiqOrange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (enabled) {
                        val pnlSign = if (realizedDemoPnlUsdt >= 0.0) "+" else ""
                        "Demo Cap: $${"%.2f".format(Locale.US, virtualDemoBalanceUsdt)} (P&L: $pnlSign${"%.2f".format(Locale.US, realizedDemoPnlUsdt)} USDT)"
                    } else {
                        "Išjungta — naudojamas tikras Bybit Demo balansas"
                    },
                    color = CftxColors.TextSecondary,
                    fontSize = 11.sp
                )
            }

            Switch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CftxColors.TextPrimary,
                    checkedTrackColor = CftxColors.LiqOrange,
                    uncheckedThumbColor = CftxColors.TextSecondary,
                    uncheckedTrackColor = CftxColors.Card
                )
            )
        }

        if (enabled) {
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DEMO_BALANCE_PRESETS.forEach { preset ->
                    val isSelected = kotlin.math.abs(startingBalanceUsdt - preset) < 0.01
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) CftxColors.LiqOrange.copy(alpha = 0.25f) else CftxColors.Card)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) CftxColors.LiqOrange else CftxColors.Border,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { onSelectPreset(preset) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "$${preset.toInt()}",
                            color = if (isSelected) CftxColors.LiqOrange else CftxColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = startingBalanceInput,
                    onValueChange = onInputChange,
                    label = { Text("Demo Starting Balance (USDT)", fontSize = 10.5.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CftxColors.LiqOrange,
                        unfocusedBorderColor = CftxColors.Border,
                        focusedContainerColor = CftxColors.Card,
                        unfocusedContainerColor = CftxColors.Card,
                        focusedTextColor = CftxColors.TextPrimary,
                        unfocusedTextColor = CftxColors.TextPrimary,
                        focusedLabelColor = CftxColors.LiqOrange,
                        unfocusedLabelColor = CftxColors.TextSecondary,
                        cursorColor = CftxColors.LiqOrange
                    )
                )

                Button(
                    onClick = onApplyInput,
                    modifier = Modifier.height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.LiqOrange)
                ) {
                    Text(
                        text = "SAVE",
                        color = CftxColors.Background,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onResetDemoBalance,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CftxColors.LiqOrange.copy(alpha = 0.7f))
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = CftxColors.LiqOrange,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "RESET DEMO BALANCE",
                    color = CftxColors.LiqOrange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        if (feedback != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = feedback,
                color = CftxColors.LiqOrange,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun CollapsibleSettingsSection(
    title: String,
    subtitle: String,
    subtitleColor: Color,
    icon: ImageVector,
    iconTint: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CftxColors.Card)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        color = CftxColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        color = subtitleColor,
                        fontSize = 11.5.sp
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = CftxColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
                Spacer(modifier = Modifier.height(12.dp))
                content()
            }
        }
    }
}
