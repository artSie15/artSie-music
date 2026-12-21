package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.model.MusicSourcesState
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalLiquidGlassEnabled
import com.example.ui.components.OnlineSourceBadge
import com.example.ui.theme.LocalThemePalette

@Composable
fun MusicSourcesDialog(
    state: MusicSourcesState,
    isBusy: Boolean,
    lastTestResult: SourceTestResult?,
    onDismiss: () -> Unit,
    onToggleInternetArchive: (Boolean) -> Unit,
    onTestInternetArchive: () -> Unit,
    onToggleJamendo: (Boolean) -> Unit,
    onTestJamendo: () -> Unit,
    onToggleSubsonic: (Boolean) -> Unit,
    onSaveSubsonic: (url: String, username: String, password: String) -> Unit,
    onTestSubsonic: () -> Unit,
    onDisconnectSubsonic: () -> Unit,
    onToggleJellyfin: (Boolean) -> Unit,
    onSignInJellyfin: (url: String, username: String, password: String) -> Unit,
    onTestJellyfin: () -> Unit,
    onDisconnectJellyfin: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(onBack = onDismiss)
        LiquidGlassCard(
            cornerRadius = 28.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .fillMaxHeight(0.88f)
                .testTag("music_sources_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.sources_dialog_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${state.activeCount} active in Open & Personal",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("sources_dialog_close")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_sources_dialog)
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "intro") {
                        Text(
                            text = stringResource(R.string.sources_dialog_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }

                    // 1. Internet Archive
                    item(key = "ia") {
                        SourceCard(
                            provider = OpenMusicProvider.INTERNET_ARCHIVE,
                            statusLabel = if (state.internetArchiveEnabled) "Ready" else "Off",
                            statusPositive = state.internetArchiveEnabled,
                            description = "Open-licensed netlabels, Creative Commons releases, and public-domain audio. Works immediately with no account.",
                            checked = state.internetArchiveEnabled,
                            switchEnabled = !isBusy,
                            onCheckedChange = onToggleInternetArchive,
                            testResult = lastTestResult?.takeIf { it.provider == OpenMusicProvider.INTERNET_ARCHIVE }
                        ) {
                            OutlinedButton(
                                onClick = onTestInternetArchive,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("source_ia_test")
                            ) {
                                Text("Test Connection")
                            }
                        }
                    }

                    // 2. Jamendo (client ID managed exclusively via AI Studio Secrets panel — no in-app key box)
                    item(key = "jam") {
                        val status = when {
                            !state.jamendoConfigured -> "Needs Secret"
                            state.jamendoEnabled -> "Ready"
                            else -> "Off"
                        }
                        SourceCard(
                            provider = OpenMusicProvider.JAMENDO,
                            statusLabel = status,
                            statusPositive = state.jamendoConfigured && state.jamendoEnabled,
                            description = "Independent Creative Commons music catalog with official artist-permitted downloads.",
                            checked = state.jamendoEnabled,
                            switchEnabled = state.jamendoConfigured && !isBusy,
                            onCheckedChange = onToggleJamendo,
                            testResult = lastTestResult?.takeIf { it.provider == OpenMusicProvider.JAMENDO }
                        ) {
                            if (state.jamendoConfigured) {
                                OutlinedButton(
                                    onClick = onTestJamendo,
                                    enabled = !isBusy,
                                    modifier = Modifier.testTag("source_jam_test")
                                ) {
                                    Text("Test Connection")
                                }
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Key,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Register a free client ID at developer.jamendo.com and add JAMENDO_CLIENT_ID in the AI Studio Secrets panel.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. Navidrome / OpenSubsonic
                    item(key = "sub") {
                        var expanded by remember(state.subsonicConfigured) { mutableStateOf(!state.subsonicConfigured) }
                        var url by remember(state.subsonicServerUrl) { mutableStateOf(state.subsonicServerUrl) }
                        var username by remember(state.subsonicUsername) { mutableStateOf(state.subsonicUsername) }
                        var password by remember { mutableStateOf("") }
                        var showPassword by remember { mutableStateOf(false) }

                        val status = when {
                            !state.subsonicConfigured -> "Not Connected"
                            state.subsonicEnabled -> "Connected"
                            else -> "Off"
                        }
                        SourceCard(
                            provider = OpenMusicProvider.SUBSONIC,
                            statusLabel = status,
                            statusPositive = state.subsonicConfigured && state.subsonicEnabled,
                            description = "Connect your own Navidrome, Gonic, Airsonic, or LMS library. Uses salted token auth (never sends cleartext passwords).",
                            checked = state.subsonicEnabled,
                            switchEnabled = state.subsonicConfigured && !isBusy,
                            onCheckedChange = onToggleSubsonic,
                            testResult = lastTestResult?.takeIf { it.provider == OpenMusicProvider.SUBSONIC }
                        ) {
                            if (state.subsonicConfigured) {
                                ConnectedServerSummary(
                                    label = state.subsonicServerLabel.ifBlank { "Subsonic Server" },
                                    serverUrl = state.subsonicServerUrl,
                                    username = state.subsonicUsername
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = onTestSubsonic,
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_sub_test")
                                    ) { Text("Test") }
                                    TextButton(
                                        onClick = { expanded = !expanded },
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_sub_edit")
                                    ) {
                                        Text(if (expanded) "Hide" else "Edit")
                                        Icon(
                                            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            password = ""
                                            onDisconnectSubsonic()
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_sub_disconnect")
                                    ) {
                                        Text("Disconnect", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            } else {
                                TextButton(
                                    onClick = { expanded = !expanded },
                                    modifier = Modifier.testTag("source_sub_expand")
                                ) {
                                    Text(if (expanded) "Hide server form" else "Connect server")
                                    Icon(
                                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = expanded) {
                                ServerCredentialsForm(
                                    prefix = "sub",
                                    url = url,
                                    onUrlChange = { url = it },
                                    urlPlaceholder = "https://music.example.com",
                                    username = username,
                                    onUsernameChange = { username = it },
                                    password = password,
                                    onPasswordChange = { password = it },
                                    showPassword = showPassword,
                                    onToggleShowPassword = { showPassword = !showPassword },
                                    securityNote = "Credentials are encrypted on this device with Android Keystore.",
                                    submitLabel = "Test & Save",
                                    isBusy = isBusy,
                                    submitEnabled = url.isNotBlank() && username.isNotBlank() && password.isNotEmpty() && !isBusy,
                                    onSubmit = {
                                        onSaveSubsonic(url, username, password)
                                        password = ""
                                    }
                                )
                            }
                        }
                    }

                    // 4. Jellyfin
                    item(key = "jf") {
                        var expanded by remember(state.jellyfinConfigured) { mutableStateOf(!state.jellyfinConfigured) }
                        var url by remember(state.jellyfinServerUrl) { mutableStateOf(state.jellyfinServerUrl) }
                        var username by remember(state.jellyfinUsername) { mutableStateOf(state.jellyfinUsername) }
                        var password by remember { mutableStateOf("") }
                        var showPassword by remember { mutableStateOf(false) }

                        val status = when {
                            !state.jellyfinConfigured -> "Not Connected"
                            state.jellyfinEnabled -> "Connected"
                            else -> "Off"
                        }
                        SourceCard(
                            provider = OpenMusicProvider.JELLYFIN,
                            statusLabel = status,
                            statusPositive = state.jellyfinConfigured && state.jellyfinEnabled,
                            description = "Stream and download from your own Jellyfin music library.",
                            checked = state.jellyfinEnabled,
                            switchEnabled = state.jellyfinConfigured && !isBusy,
                            onCheckedChange = onToggleJellyfin,
                            testResult = lastTestResult?.takeIf { it.provider == OpenMusicProvider.JELLYFIN }
                        ) {
                            if (state.jellyfinConfigured) {
                                ConnectedServerSummary(
                                    label = state.jellyfinServerLabel.ifBlank { "Jellyfin Server" },
                                    serverUrl = state.jellyfinServerUrl,
                                    username = state.jellyfinUsername
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = onTestJellyfin,
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_jf_test")
                                    ) { Text("Test") }
                                    TextButton(
                                        onClick = { expanded = !expanded },
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_jf_edit")
                                    ) {
                                        Text(if (expanded) "Hide" else "Edit")
                                        Icon(
                                            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            password = ""
                                            onDisconnectJellyfin()
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("source_jf_disconnect")
                                    ) {
                                        Text("Disconnect", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            } else {
                                TextButton(
                                    onClick = { expanded = !expanded },
                                    modifier = Modifier.testTag("source_jf_expand")
                                ) {
                                    Text(if (expanded) "Hide sign-in form" else "Sign in to server")
                                    Icon(
                                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = expanded) {
                                ServerCredentialsForm(
                                    prefix = "jf",
                                    url = url,
                                    onUrlChange = { url = it },
                                    urlPlaceholder = "https://jellyfin.example.com",
                                    username = username,
                                    onUsernameChange = { username = it },
                                    password = password,
                                    onPasswordChange = { password = it },
                                    showPassword = showPassword,
                                    onToggleShowPassword = { showPassword = !showPassword },
                                    securityNote = "Only your encrypted access token is stored. Your password is not saved.",
                                    submitLabel = "Sign In & Save",
                                    isBusy = isBusy,
                                    submitEnabled = url.isNotBlank() && username.isNotBlank() && !isBusy,
                                    onSubmit = {
                                        onSignInJellyfin(url, username, password)
                                        password = ""
                                    }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SourceCard(
    provider: OpenMusicProvider,
    statusLabel: String,
    statusPositive: Boolean,
    description: String,
    checked: Boolean,
    switchEnabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testResult: SourceTestResult?,
    content: @Composable () -> Unit
) {
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val isLight = LocalThemePalette.current.isLight
    val cardColor = if (liquidGlassEnabled) {
        if (isLight) Color.White.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.06f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val cardBorderColor = when {
        statusPositive -> MaterialTheme.colorScheme.primary.copy(alpha = if (liquidGlassEnabled) 0.45f else 0.35f)
        liquidGlassEnabled -> if (isLight) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardColor,
        border = BorderStroke(
            width = 1.dp,
            color = cardBorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("source_card_${provider.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OnlineSourceBadge(badge = provider.badge)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = provider.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Surface(
                        color = if (statusPositive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (statusPositive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = switchEnabled,
                    modifier = Modifier
                        .semantics { contentDescription = "Toggle ${provider.displayName}" }
                        .testTag("source_switch_${provider.id}")
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (testResult != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = if (testResult.ok) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (testResult.ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = if (testResult.ok) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = testResult.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (testResult.ok) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun ConnectedServerSummary(
    label: String,
    serverUrl: String,
    username: String
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$username • $serverUrl",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ServerCredentialsForm(
    prefix: String,
    url: String,
    onUrlChange: (String) -> Unit,
    urlPlaceholder: String,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    showPassword: Boolean,
    onToggleShowPassword: () -> Unit,
    securityNote: String,
    submitLabel: String,
    isBusy: Boolean,
    submitEnabled: Boolean,
    onSubmit: () -> Unit
) {
    val isCleartextPublic = remember(url) {
        url.isNotBlank() && ServerUrlValidator.isCleartextPublicUrl(url)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrlChange,
            label = { Text("Server URL") },
            placeholder = { Text(urlPlaceholder) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("source_${prefix}_url_input")
        )
        if (isCleartextPublic) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Unencrypted http:// over a public address. Prefer https:// outside your home network.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("source_${prefix}_user_input")
        )
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = onToggleShowPassword) {
                    Icon(
                        imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password"
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("source_${prefix}_pass_input")
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = securityNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(
            onClick = onSubmit,
            enabled = submitEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("source_${prefix}_submit")
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(submitLabel)
        }
    }
}
