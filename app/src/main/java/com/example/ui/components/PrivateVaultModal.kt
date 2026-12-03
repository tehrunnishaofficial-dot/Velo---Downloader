package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import java.io.File

@Composable
fun VaultPasswordSetupDialog(
    isChanging: Boolean = false,
    pendingHideTitle: String? = null,
    onSave: (primary: String, backup: String) -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    var primary by remember { mutableStateOf("") }
    var confirmPrimary by remember { mutableStateOf("") }
    var backup by remember { mutableStateOf("") }
    var showPrimary by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vault_password_setup_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(
                1.2.dp,
                Brush.linearGradient(listOf(NeonMagentaBright, velo.border, NeonPurpleDeep))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Private Vault lock",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isChanging) "Update Vault Passwords" else "Set Private Vault Password",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = if (pendingHideTitle != null) {
                                "Set a password before hiding \"$pendingHideTitle\"."
                            } else {
                                "Create a Primary Password & a Backup Password to recover access if forgotten."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = velo.textSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedTextField(
                    value = primary,
                    onValueChange = {
                        primary = it
                        errorMsg = null
                    },
                    label = { Text("Primary Password (min 4 chars)") },
                    singleLine = true,
                    visualTransformation = if (showPrimary) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPrimary = !showPrimary },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showPrimary) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle password visibility"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_setup_primary_input")
                )

                OutlinedTextField(
                    value = confirmPrimary,
                    onValueChange = {
                        confirmPrimary = it
                        errorMsg = null
                    },
                    label = { Text("Confirm Primary Password") },
                    singleLine = true,
                    visualTransformation = if (showPrimary) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_setup_confirm_input")
                )

                OutlinedTextField(
                    value = backup,
                    onValueChange = {
                        backup = it
                        errorMsg = null
                    },
                    label = { Text("Backup Recovery Password (for reset)") },
                    singleLine = true,
                    visualTransformation = if (showBackup) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(
                            onClick = { showBackup = !showBackup },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showBackup) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle backup password visibility"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_setup_backup_input")
                )

                if (errorMsg != null) {
                    Text(
                        text = errorMsg ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = velo.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Cancel", color = velo.textSecondary, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.horizontalGradient(listOf(NeonMagentaBright, NeonPurpleDeep)))
                            .clickable {
                                val p = primary.trim()
                                val c = confirmPrimary.trim()
                                val b = backup.trim()
                                when {
                                    p.length < 4 -> errorMsg = "Primary password must be at least 4 characters."
                                    p != c -> errorMsg = "Primary passwords do not match."
                                    b.length < 4 -> errorMsg = "Backup password must be at least 4 characters."
                                    b == p -> errorMsg = "Backup password must be different from Primary password."
                                    else -> onSave(p, b)
                                }
                            }
                            .testTag("vault_setup_save_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (pendingHideTitle != null) "Save & Hide" else "Save Password",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VaultUnlockDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    verifyPrimary: (String) -> Boolean,
    onResetWithBackup: (backup: String, newPrimary: String) -> Boolean,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    var isRecoveryMode by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var backupInput by remember { mutableStateOf("") }
    var newPrimaryInput by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vault_unlock_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(
                1.2.dp,
                Brush.linearGradient(listOf(NeonMagentaBright, velo.border, NeonPurpleDeep))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRecoveryMode) Icons.Default.Key else Icons.Default.LockOpen,
                            contentDescription = "Vault authentication",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isRecoveryMode) "Reset with Backup Password" else title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.textPrimary
                        )
                        Text(
                            text = if (isRecoveryMode) {
                                "Enter your Backup Recovery Password and choose a new Primary Password."
                            } else {
                                subtitle
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = velo.textSecondary
                        )
                    }
                }

                if (!isRecoveryMode) {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            errorMsg = null
                        },
                        label = { Text("Enter Primary Password") },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(
                                onClick = { showSecret = !showSecret },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_unlock_password_input")
                    )

                    TextButton(
                        onClick = {
                            isRecoveryMode = true
                            errorMsg = null
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 48.dp)
                            .testTag("vault_forgot_password_button")
                    ) {
                        Text(
                            text = "Forgot Password? Reset with Backup",
                            color = velo.accentPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = backupInput,
                        onValueChange = {
                            backupInput = it
                            errorMsg = null
                        },
                        label = { Text("Backup Recovery Password") },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_reset_backup_input")
                    )

                    OutlinedTextField(
                        value = newPrimaryInput,
                        onValueChange = {
                            newPrimaryInput = it
                            errorMsg = null
                        },
                        label = { Text("New Primary Password (min 4 chars)") },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(
                                onClick = { showSecret = !showSecret },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_reset_new_primary_input")
                    )

                    TextButton(
                        onClick = {
                            isRecoveryMode = false
                            errorMsg = null
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 48.dp)
                    ) {
                        Text("Back to Primary Password", color = velo.textSecondary, fontSize = 12.sp)
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = velo.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Cancel", color = velo.textSecondary, fontWeight = FontWeight.SemiBold)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.horizontalGradient(listOf(NeonMagentaBright, NeonPurpleDeep)))
                            .clickable {
                                if (!isRecoveryMode) {
                                    if (verifyPrimary(passwordInput.trim())) {
                                        onSuccess()
                                    } else {
                                        errorMsg = "Incorrect Primary Password."
                                    }
                                } else {
                                    val b = backupInput.trim()
                                    val np = newPrimaryInput.trim()
                                    when {
                                        b.isBlank() -> errorMsg = "Enter your Backup Password."
                                        np.length < 4 -> errorMsg = "New password must be at least 4 characters."
                                        np == b -> errorMsg = "New primary password should differ from backup password."
                                        onResetWithBackup(b, np) -> onSuccess()
                                        else -> errorMsg = "Incorrect Backup Recovery Password."
                                    }
                                }
                            }
                            .testTag("vault_unlock_confirm_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isRecoveryMode) "Reset & Continue" else confirmLabel,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LongPressVideoOptionsDialog(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onHideToVault: () -> Unit,
    onOpenInGallery: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("long_press_video_options_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = velo.surface,
            border = BorderStroke(
                1.2.dp,
                Brush.linearGradient(listOf(NeonMagentaBright, velo.border, NeonPurpleDeep))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(velo.elevated),
                        contentAlignment = Alignment.Center
                    ) {
                        if (download.thumbnailUrl.isNotEmpty()) {
                            AsyncImage(
                                model = download.thumbnailUrl,
                                contentDescription = "Video thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = if (isShort) Icons.Default.Bolt else if (isVideo) Icons.Default.Videocam else Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = velo.accentPrimary
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = download.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = velo.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(if (isShort) "Short Video" else if (isVideo) "Video" else "Audio")
                                if (download.totalSize > 0L) {
                                    append(" • ")
                                    append(MediaMuxerHelper.formatByteSize(download.totalSize))
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = velo.textSecondary
                        )
                    }
                }

                HorizontalDivider(color = velo.border.copy(alpha = 0.28f))

                // Prominent Hide to Private Vault option
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            onDismiss()
                            onHideToVault()
                        }
                        .testTag("long_press_hide_vault_button"),
                    shape = RoundedCornerShape(16.dp),
                    color = NeonMagentaBright.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, NeonMagentaBright.copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Hide to Private Vault",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hide to Private Vault",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = velo.textPrimary
                            )
                            Text(
                                text = "Lock with password & hide from Gallery",
                                style = MaterialTheme.typography.labelSmall,
                                color = velo.accentPrimary
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = velo.accentPrimary
                        )
                    }
                }

                LongPressActionRow(
                    icon = Icons.Default.PlayArrow,
                    title = "Play Full Screen",
                    tint = velo.accentSecondary,
                    testTag = "long_press_play_button",
                    onClick = {
                        onDismiss()
                        onPlay()
                    }
                )

                LongPressActionRow(
                    icon = Icons.Default.OpenInNew,
                    title = if (isVideo) "Open in Gallery / Player" else "Open in Music Player",
                    tint = velo.textPrimary,
                    testTag = "long_press_open_button",
                    onClick = {
                        onDismiss()
                        onOpenInGallery()
                    }
                )

                LongPressActionRow(
                    icon = Icons.Default.Delete,
                    title = "Delete Permanently",
                    tint = velo.error,
                    testTag = "long_press_delete_button",
                    onClick = {
                        onDismiss()
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun LongPressActionRow(
    icon: ImageVector,
    title: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(velo.elevated.copy(alpha = 0.65f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

@Composable
fun PrivateVaultScreen(
    privateDownloads: List<DownloadEntity>,
    onPlayVideo: (DownloadEntity) -> Unit,
    onUnhideVideo: (DownloadEntity) -> Unit,
    onDeleteVideo: (DownloadEntity) -> Unit,
    onChangePasswords: () -> Unit,
    onLockAndExit: () -> Unit
) {
    val velo = LocalVeloColors.current
    val filters = listOf("All", "Videos", "Shorts")
    var selectedFilter by remember { mutableStateOf(0) }

    val filteredPrivate = remember(privateDownloads, selectedFilter) {
        privateDownloads.filter { item ->
            val isShort = item.isShort || VideoStreamExtractor.isShortUrl(item.sourceUrl)
            when (selectedFilter) {
                1 -> !isShort
                2 -> isShort
                else -> true
            }
        }
    }

    Dialog(
        onDismissRequest = onLockAndExit,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler {
            onLockAndExit()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(velo.background)
                .testTag("private_vault_screen")
        ) {
            ObsidianNeonWavesBackground()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Private Vault",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Private Vault",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = velo.textPrimary
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(NeonMagentaBright.copy(alpha = 0.22f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${privateDownloads.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = velo.accentPrimary
                                    )
                                }
                            }
                            Text(
                                text = "Hidden from Gallery & File list",
                                style = MaterialTheme.typography.labelSmall,
                                color = velo.textSecondary
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onChangePasswords,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("vault_change_password_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = "Change passwords",
                                tint = velo.accentSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(velo.elevated)
                                .border(1.dp, NeonMagentaBright.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                                .clickable(onClick = onLockAndExit)
                                .padding(horizontal = 14.dp)
                                .testTag("vault_lock_exit_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = velo.accentPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Lock",
                                    color = velo.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }

                // Filter chips (All / Videos / Shorts)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(filters) { idx, label ->
                        val selected = selectedFilter == idx
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    if (selected) {
                                        Brush.horizontalGradient(listOf(NeonMagentaBright, NeonVioletBright, NeonPurpleDeep))
                                    } else {
                                        Brush.horizontalGradient(listOf(velo.card, velo.card))
                                    }
                                )
                                .border(
                                    1.dp,
                                    if (selected) Color.White.copy(alpha = 0.3f) else velo.border.copy(alpha = 0.45f),
                                    RoundedCornerShape(24.dp)
                                )
                                .clickable { selectedFilter = idx }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else velo.textSecondary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                if (filteredPrivate.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .shadow(
                                        elevation = 14.dp,
                                        shape = CircleShape,
                                        ambientColor = NeonMagentaBright.copy(alpha = 0.4f),
                                        spotColor = NeonPurpleDeep.copy(alpha = 0.4f)
                                    )
                                    .clip(CircleShape)
                                    .background(velo.card)
                                    .border(
                                        1.2.dp,
                                        Brush.linearGradient(listOf(NeonMagentaBright, NeonPurpleDeep)),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Empty vault",
                                    tint = velo.accentPrimary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                            Text(
                                text = "Private Vault is Empty",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = velo.textPrimary
                            )
                            Text(
                                text = "Long-press any Video or Short in the File tab and select \"Hide to Private Vault\" to lock it here securely.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = velo.textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredPrivate, key = { "vault_${it.id}" }) { item ->
                            PrivateVaultMediaCard(
                                download = item,
                                onPlay = { onPlayVideo(item) },
                                onUnhide = { onUnhideVideo(item) },
                                onDelete = { onDeleteVideo(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivateVaultMediaCard(
    download: DownloadEntity,
    onPlay: () -> Unit,
    onUnhide: () -> Unit,
    onDelete: () -> Unit
) {
    val velo = LocalVeloColors.current
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)
    val sizeBytes = remember(download.filePath, download.totalSize, download.downloadedSize) {
        val f = if (download.filePath.isNotBlank()) File(download.filePath) else null
        when {
            f != null && f.exists() && f.length() > 0L -> f.length()
            download.downloadedSize > 0L -> download.downloadedSize
            else -> download.totalSize
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onPlay)
            .testTag("private_vault_item_${download.id}"),
        shape = RoundedCornerShape(18.dp),
        color = velo.card.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, NeonMagentaBright.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 78.dp, height = 58.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(velo.elevated),
                contentAlignment = Alignment.Center
            ) {
                if (download.thumbnailUrl.isNotEmpty()) {
                    AsyncImage(
                        model = download.thumbnailUrl,
                        contentDescription = "Hidden video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (isShort) Icons.Default.Bolt else Icons.Default.Lock,
                        contentDescription = null,
                        tint = velo.accentPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(NeonMagentaBright.copy(alpha = 0.86f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play hidden video",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = velo.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = NeonMagentaBright.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (isShort) "PRIVATE SHORT" else "LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.accentPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = MediaMuxerHelper.formatByteSize(sizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = velo.textSecondary
                    )
                }
            }

            IconButton(
                onClick = onUnhide,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vault_unhide_button_${download.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.LockOpen,
                    contentDescription = "Restore to Gallery",
                    tint = velo.success
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vault_delete_button_${download.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete permanently",
                    tint = velo.error
                )
            }
        }
    }
}

@Composable
fun PullDownVaultHintBanner(
    visible: Boolean,
    progress: Float,
    remainingSeconds: Int,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            shape = RoundedCornerShape(18.dp),
            color = velo.card.copy(alpha = 0.96f),
            border = BorderStroke(
                1.2.dp,
                Brush.horizontalGradient(listOf(NeonMagentaBright, NeonVioletBright, NeonPurpleDeep))
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = NeonMagentaBright,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Keep holding down for Private Vault (${remainingSeconds}s)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = NeonMagentaBright
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(velo.elevated)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(Brush.horizontalGradient(listOf(NeonPurpleDeep, NeonVioletBright, NeonMagentaBright)))
                    )
                }
            }
        }
    }
}
