package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.PingRules
import com.example.ui.components.AvatarWithStatus
import com.example.ui.components.PingLogoBadge
import com.example.ui.components.PingSectionCard
import com.example.ui.theme.PingOnlineGreen

@Composable
fun CompleteProfileScreen(
    defaultDisplayName: String,
    email: String,
    usernameAvailable: Boolean?,
    isSaving: Boolean,
    errorMessage: String?,
    onUsernameChanged: (String) -> Unit,
    onSave: (displayName: String, username: String, phone: String, showOnlineStatus: Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    var displayName by remember { mutableStateOf(defaultDisplayName) }
    var username by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var showOnlineStatus by remember { mutableStateOf(true) }

    val normalizedHandle = PingRules.normalizeUsername(username)
    val handleValid = PingRules.isValidUsername(normalizedHandle)
    val normalizedPhone = PingRules.normalizeInternationalPhone(phone)
    val phoneValid = normalizedPhone.isEmpty() || PingRules.isValidPhoneNumber(normalizedPhone)
    val canSubmit = displayName.trim().isNotEmpty() &&
        handleValid &&
        usernameAvailable != false &&
        phoneValid &&
        !isSaving

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PingLogoBadge()
                    Text(
                        text = "Ping",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                IconButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("onboarding_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = "Sign out",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Complete your profile",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Pick a unique @username so friends can find you instantly on Ping.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(20.dp))

            PingSectionCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AvatarWithStatus(
                            name = displayName.ifBlank { email },
                            seed = normalizedHandle.ifBlank { email },
                            isOnline = showOnlineStatus,
                            size = 52.dp
                        )
                        Column {
                            Text(
                                text = displayName.trim().ifEmpty { "Your name" },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (normalizedHandle.isNotEmpty()) "@$normalizedHandle" else email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.background,
                        unfocusedContainerColor = MaterialTheme.colorScheme.background
                    )

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { if (it.length <= 40) displayName = it },
                        label = { Text("Display name") },
                        placeholder = { Text("Alex Kimani") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_display_name_input")
                    )

                    OutlinedTextField(
                        value = username,
                        onValueChange = { input ->
                            val cleaned = input.replace(" ", "").lowercase().take(24)
                            username = cleaned
                            onUsernameChanged(cleaned)
                        },
                        label = { Text("Unique username") },
                        placeholder = { Text("alex_k") },
                        leadingIcon = {
                            Icon(Icons.Rounded.AlternateEmail, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = {
                            if (handleValid) {
                                when (usernameAvailable) {
                                    true -> Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "Username available",
                                        tint = PingOnlineGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    false -> Icon(
                                        Icons.Rounded.ErrorOutline,
                                        contentDescription = "Username already taken",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    null -> Unit
                                }
                            }
                        },
                        supportingText = {
                            when {
                                username.isEmpty() -> Text("3–24 lowercase letters, numbers, or underscores")
                                !handleValid -> Text(
                                    "Use 3–24 lowercase letters, numbers, or underscores",
                                    color = MaterialTheme.colorScheme.error
                                )
                                usernameAvailable == false -> Text(
                                    "@$normalizedHandle is already taken",
                                    color = MaterialTheme.colorScheme.error
                                )
                                usernameAvailable == true -> Text(
                                    "@$normalizedHandle is available",
                                    color = PingOnlineGreen
                                )
                                else -> Text("Checking availability…")
                            }
                        },
                        isError = (username.isNotEmpty() && !handleValid) || usernameAvailable == false,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_username_input")
                    )

                    OutlinedTextField(
                        value = phone,
                        onValueChange = { if (it.length <= 20) phone = it },
                        label = { Text("Phone number (optional)") },
                        placeholder = { Text("+254712345678") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        supportingText = {
                            if (phone.isNotEmpty() && !phoneValid) {
                                Text(
                                    "Use international format starting with + (e.g. +254712345678)",
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text("Stored privately; lets friends find you by exact number")
                            }
                        },
                        isError = phone.isNotEmpty() && !phoneValid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_phone_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show online status",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Let contacts see when you're active",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = showOnlineStatus,
                            onCheckedChange = { showOnlineStatus = it },
                            modifier = Modifier.testTag("onboarding_online_switch")
                        )
                    }
                }
            }

            AnimatedVisibility(visible = errorMessage != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = {
                    onSave(displayName, username, phone, showOnlineStatus)
                },
                enabled = canSubmit,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("onboarding_save_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Creating profile…", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text(
                        text = "Continue to Ping",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}
