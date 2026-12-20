package com.cftx.terminal.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.cftx.terminal.ui.theme.CftxColors

@Composable
fun BybitApiKeysDialog(
    initialApiKey: String,
    hasExistingKeys: Boolean,
    onSave: (apiKey: String, apiSecret: String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var apiKey by remember { mutableStateOf(initialApiKey) }
    var apiSecret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CftxColors.Card)
                .border(1.dp, CftxColors.Border, RoundedCornerShape(18.dp))
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    tint = CftxColors.LiqOrange,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "BYBIT MAINNET API KEYS",
                    color = CftxColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Keys are encrypted locally with hardware-backed AES-256-GCM (AndroidKeyStore) and never leave your device except for signed Bybit V5 requests.",
                color = CftxColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    validationError = null
                },
                label = { Text("BYBIT API KEY", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CftxColors.AccentPurple,
                    unfocusedBorderColor = CftxColors.Border,
                    focusedContainerColor = CftxColors.InputSurface,
                    unfocusedContainerColor = CftxColors.InputSurface,
                    focusedTextColor = CftxColors.TextPrimary,
                    unfocusedTextColor = CftxColors.TextPrimary,
                    focusedLabelColor = CftxColors.AccentPurpleBright,
                    unfocusedLabelColor = CftxColors.TextSecondary,
                    cursorColor = CftxColors.AccentPurple
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = apiSecret,
                onValueChange = {
                    apiSecret = it
                    validationError = null
                },
                label = { Text("BYBIT API SECRET", fontSize = 11.sp) },
                singleLine = true,
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(
                            imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = "Toggle Secret Visibility",
                            tint = CftxColors.TextSecondary
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CftxColors.AccentPurple,
                    unfocusedBorderColor = CftxColors.Border,
                    focusedContainerColor = CftxColors.InputSurface,
                    unfocusedContainerColor = CftxColors.InputSurface,
                    focusedTextColor = CftxColors.TextPrimary,
                    unfocusedTextColor = CftxColors.TextPrimary,
                    focusedLabelColor = CftxColors.AccentPurpleBright,
                    unfocusedLabelColor = CftxColors.TextSecondary,
                    cursorColor = CftxColors.AccentPurple
                )
            )

            if (validationError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = validationError!!,
                    color = CftxColors.ShortRed,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = CftxColors.LongGreen,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "AES-256-GCM • Contract Trade + Read Only recommended",
                    color = CftxColors.TextMuted,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CftxColors.Border)
                ) {
                    Text(
                        text = "CANCEL",
                        color = CftxColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = {
                        if (apiKey.trim().length < 8 || apiSecret.trim().length < 8) {
                            validationError = "Enter a valid Bybit Mainnet API Key and Secret."
                        } else {
                            onSave(apiKey.trim(), apiSecret.trim())
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CftxColors.AccentPurple)
                ) {
                    Text(
                        text = "ENCRYPT & SAVE",
                        color = CftxColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (hasExistingKeys) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onClear,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CftxColors.ShortRed.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "REMOVE SAVED API KEYS",
                        color = CftxColors.ShortRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
