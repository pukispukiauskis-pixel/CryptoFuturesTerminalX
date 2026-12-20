package com.cftx.terminal.ui.screens.login

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cftx.terminal.domain.engine.ApiKeyStatus
import com.cftx.terminal.ui.components.BybitApiKeysDialog
import com.cftx.terminal.ui.components.CftxLogo
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    onAuthenticated: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CftxColors.Background)
    ) {
        LoginAmbientBackground(modifier = Modifier.fillMaxSize())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(10.dp))

                // Top Hero Branding matching login.jpg
                CftxLogo(
                    size = 112.dp,
                    softEdgeBlend = true,
                    showAmbientGlow = true
                )

                Text(
                    text = "CRYPTO",
                    color = CftxColors.TextPrimary,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.8.sp,
                    lineHeight = 29.sp
                )
                Text(
                    text = "FUTURES",
                    color = CftxColors.TextPrimary,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.8.sp,
                    lineHeight = 29.sp
                )
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = CftxColors.TextPrimary)) {
                            append("TERMINAL ")
                        }
                        withStyle(SpanStyle(color = CftxColors.AccentPurple)) {
                            append("X")
                        }
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.0.sp,
                    lineHeight = 24.sp
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "WHERE FUTURES MEET LEVERAGE",
                    color = CftxColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.0.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "SECURED HIGH-FREQUENCY FUTURES TERMINAL",
                    color = CftxColors.AccentPurpleBright,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Main Auth Card matching login.jpg
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(CftxColors.Card.copy(alpha = 0.96f))
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    CftxColors.AccentPurple.copy(alpha = 0.55f),
                                    CftxColors.Border,
                                    CftxColors.LiqOrange.copy(alpha = 0.45f)
                                )
                            ),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(horizontal = 18.dp, vertical = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "WELCOME BACK",
                            color = CftxColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.0.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "AUTHENTICATE TO TERMINAL",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.8.sp
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        TerminalAuthField(
                            label = "ACCOUNT / EMAIL",
                            value = uiState.email,
                            onValueChange = viewModel::onEmailChanged,
                            placeholder = "trader@terminal.x",
                            leadingIcon = Icons.Outlined.Person,
                            keyboardType = KeyboardType.Email
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        TerminalAuthField(
                            label = "PASSWORD",
                            value = uiState.password,
                            onValueChange = viewModel::onPasswordChanged,
                            placeholder = "••••••••••••",
                            leadingIcon = Icons.Outlined.Lock,
                            keyboardType = KeyboardType.Password,
                            isPassword = true,
                            passwordVisible = uiState.passwordVisible,
                            onTogglePasswordVisibility = viewModel::togglePasswordVisibility
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Biometric Quick Login Row (Android BiometricPrompt)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    when (BiometricAuthHelper.checkAvailability(context)) {
                                        BiometricAuthHelper.BiometricAvailability.AVAILABLE -> {
                                            if (activity != null) {
                                                BiometricAuthHelper.authenticate(
                                                    activity = activity,
                                                    onSuccess = {
                                                        viewModel.onBiometricSuccess(onAuthenticated)
                                                    },
                                                    onError = { msg -> viewModel.showError(msg) }
                                                )
                                            } else {
                                                viewModel.showError("Unable to launch biometric prompt.")
                                            }
                                        }
                                        BiometricAuthHelper.BiometricAvailability.NOT_ENROLLED -> {
                                            viewModel.showError("No biometrics enrolled on this device. Enroll fingerprint/face in Android Settings.")
                                        }
                                        BiometricAuthHelper.BiometricAvailability.UNAVAILABLE -> {
                                            viewModel.showError("Biometric hardware is unavailable on this device.")
                                        }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                CftxColors.BiometricCyan.copy(alpha = 0.28f),
                                                CftxColors.AccentPurple.copy(alpha = 0.24f),
                                                Color.Transparent
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Fingerprint,
                                    contentDescription = "Biometric Quick Login",
                                    tint = CftxColors.BiometricCyan,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Touch ID / Face ID Quick Login",
                                color = CftxColors.TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Bybit API Status Indicator
                        val isVerified = uiState.apiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.openApiKeysDialog() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = if (isVerified) CftxColors.LongGreen else CftxColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isVerified) {
                                    "Bybit API Status: Encrypted & Verified"
                                } else {
                                    "Bybit API Status: Tap to Configure Keys"
                                },
                                color = if (isVerified) CftxColors.TextSecondary else CftxColors.LiqOrange,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (uiState.errorMessage != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = uiState.errorMessage!!,
                                color = CftxColors.ShortRed,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        } else if (uiState.statusBanner != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = uiState.statusBanner!!,
                                color = CftxColors.LongGreen,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Primary CTA: ENTER TERMINAL
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            CftxColors.AccentPurple,
                                            Color(0xFF9366FA),
                                            CftxColors.AccentPurple
                                        )
                                    )
                                )
                                .clickable { viewModel.attemptCredentialLogin(onAuthenticated) },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "ENTER TERMINAL",
                                    color = CftxColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.0.sp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                    contentDescription = null,
                                    tint = CftxColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Secondary CTA: CONNECT BYBIT API KEYS
                        OutlinedButton(
                            onClick = { viewModel.openApiKeysDialog() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CftxColors.Border),
                            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                                containerColor = CftxColors.InputSurface
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                tint = CftxColors.LiqOrange,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "CONNECT BYBIT API KEYS",
                                color = CftxColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = "Forgot Password?  •  Hardware Key / 2FA Setup",
                            color = CftxColors.TextSecondary,
                            fontSize = 11.5.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { viewModel.openSecurityHelpDialog() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Bottom Security Bar matching login.jpg
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CftxColors.BottomBarSurface)
            ) {
                HorizontalDivider(thickness = 1.dp, color = CftxColors.BorderSubtle)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val latencyDisplay = uiState.latencyMs?.let { "${it}ms" } ?: "--ms"
                    Text(
                        text = "BYBIT MAINNET  •  LATENCY: $latencyDisplay  •  ENCRYPTED AES-256",
                        color = CftxColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.7.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = CftxColors.TextSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "2FA ENABLED",
                            color = CftxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.7.sp
                        )
                        Text(
                            text = "  •  ",
                            color = CftxColors.TextMuted,
                            fontSize = 10.sp
                        )
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = CftxColors.TextSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "IP RESTRICTED",
                            color = CftxColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.7.sp
                        )
                    }
                }
            }
        }
    }

    if (uiState.showApiKeysDialog) {
        BybitApiKeysDialog(
            initialApiKey = viewModel.getStoredApiKeyForEdit(),
            hasExistingKeys = uiState.apiKeyStatus == ApiKeyStatus.VERIFIED_ENCRYPTED,
            onSave = { key, secret -> viewModel.saveBybitApiKeys(key, secret) },
            onClear = { viewModel.clearBybitApiKeys() },
            onDismiss = { viewModel.dismissApiKeysDialog() }
        )
    }

    if (uiState.showSecurityHelpDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissSecurityHelpDialog() },
            containerColor = CftxColors.Card,
            titleContentColor = CftxColors.TextPrimary,
            textContentColor = CftxColors.TextSecondary,
            title = {
                Text(
                    text = "Terminal Security & 2FA",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "All Bybit Mainnet API credentials are stored exclusively on this device using AndroidKeyStore AES-256-GCM encryption. For maximum protection, enable IP restriction and disable withdrawal permissions on your Bybit API key.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissSecurityHelpDialog() }) {
                    Text(
                        text = "UNDERSTOOD",
                        color = CftxColors.AccentPurpleBright,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun TerminalAuthField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: ImageVector,
    keyboardType: KeyboardType,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePasswordVisibility: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CftxColors.InputSurface)
            .border(1.dp, CftxColors.Border, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = CftxColors.TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = CftxColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(CftxColors.AccentPurple),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = if (isPassword && !passwordVisible) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = CftxColors.TextMuted,
                            fontSize = 15.sp
                        )
                    }
                    innerTextField()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (isPassword && onTogglePasswordVisibility != null) {
            IconButton(
                onClick = onTogglePasswordVisibility,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Toggle password visibility",
                    tint = CftxColors.TextSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun LoginAmbientBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // Soft purple glow left of card
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CftxColors.AccentPurple.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.15f, size.height * 0.64f),
                radius = size.width * 0.60f
            ),
            radius = size.width * 0.60f,
            center = Offset(size.width * 0.15f, size.height * 0.64f)
        )

        // Soft warm amber glow right of card
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CftxColors.LiqOrange.copy(alpha = 0.12f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.88f, size.height * 0.66f),
                radius = size.width * 0.56f
            ),
            radius = size.width * 0.56f,
            center = Offset(size.width * 0.88f, size.height * 0.66f)
        )
    }
}
