package com.example.ui.components

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
                    VeloNeonSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        tint = velo.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    VeloNeonButton(
                        text = if (pendingHideTitle != null) "Save & Hide" else "Save Password",
                        icon = Icons.Default.Lock,
                        fontSize = 13.sp,
                        horizontalPadding = 12.dp,
                        glowElevation = 12.dp,
                        onClick = {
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
                        },
                        modifier = Modifier
                            .weight(1.35f)
                            .testTag("vault_setup_save_button")
                    )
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
                    VeloNeonSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        tint = velo.textSecondary,
                        modifier = Modifier.weight(1f)
                    )

                    VeloNeonButton(
                        text = if (isRecoveryMode) "Reset & Continue" else confirmLabel,
                        icon = if (isRecoveryMode) Icons.Default.Key else Icons.Default.LockOpen,
                        fontSize = 13.sp,
                        horizontalPadding = 12.dp,
                        glowElevation = 12.dp,
                        onClick = {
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
                        },
                        modifier = Modifier
                            .weight(1.35f)
                            .testTag("vault_unlock_confirm_button")
                    )
                }
            }
        }
    }
}

@Composable
fun LongPressVideoOptionsDialog(
    download: DownloadEntity,
    showSaveToGallery: Boolean = false,
    onSaveToGallery: () -> Unit = {},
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

                if (showSaveToGallery) {
                    LongPressActionRow(
                        icon = Icons.Default.PhotoLibrary,
                        title = "Save to Gallery",
                        tint = velo.success,
                        testTag = "long_press_save_gallery_button",
                        onClick = {
                            onDismiss()
                            onSaveToGallery()
                        }
                    )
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
                    title = if (isVideo) "Open in External Player" else "Open in Music Player",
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
    leftoverGalleryCount: Int = 0,
    onRemoveLeftoverGalleryCopies: () -> Unit = {},
    onPlayVideo: (DownloadEntity, List<DownloadEntity>) -> Unit,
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
        // Block screenshots & Android Recents preview while Private Vault is open
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val win = (dialogView.parent as? DialogWindowProvider)?.window
            win?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose {
                win?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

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
                                text = "Hidden everywhere • Sound OFF by default",
                                style = MaterialTheme.typography.labelSmall,
                                color = velo.textSecondary
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VeloNeonIconButton(
                            icon = Icons.Default.Key,
                            contentDescription = "Change passwords",
                            onClick = onChangePasswords,
                            size = 42.dp,
                            iconSize = 20.dp,
                            filled = false,
                            modifier = Modifier.testTag("vault_change_password_button")
                        )
                        VeloNeonButton(
                            text = "Lock",
                            icon = Icons.Default.Lock,
                            onClick = onLockAndExit,
                            minHeight = 48.dp,
                            fontSize = 13.sp,
                            horizontalPadding = 14.dp,
                            glowElevation = 10.dp,
                            modifier = Modifier.testTag("vault_lock_exit_button")
                        )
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
                        val chipShape = RoundedCornerShape(24.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .then(
                                    if (selected) {
                                        Modifier.shadow(
                                            elevation = 10.dp,
                                            shape = chipShape,
                                            ambientColor = NeonMagentaBright.copy(alpha = 0.65f),
                                            spotColor = NeonMagentaBright.copy(alpha = 0.65f)
                                        )
                                    } else Modifier
                                )
                                .clip(chipShape)
                                .background(
                                    if (selected) VeloPrimaryGradientBrush
                                    else Brush.horizontalGradient(listOf(velo.card, velo.card))
                                )
                                .then(
                                    if (selected) {
                                        Modifier.border(1.dp, VeloSpecularRimBrush, chipShape)
                                    } else {
                                        Modifier.border(1.dp, velo.border.copy(alpha = 0.5f), chipShape)
                                    }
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

                // Leftover Gallery copy cleanup banner (if Android requires user confirmation)
                if (leftoverGalleryCount > 0) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("vault_leftover_gallery_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF2B1228).copy(alpha = 0.96f),
                        border = BorderStroke(1.2.dp, Color(0xFFFFB74D).copy(alpha = 0.85f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFFFB74D),
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.vault_leftover_banner_title, leftoverGalleryCount),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White
                                )
                                Text(
                                    text = stringResource(R.string.vault_leftover_banner_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFFE0B2)
                                )
                            }
                            VeloNeonButton(
                                text = stringResource(R.string.vault_leftover_remove_btn),
                                onClick = onRemoveLeftoverGalleryCopies,
                                minHeight = 42.dp,
                                fontSize = 12.sp,
                                horizontalPadding = 12.dp,
                                glowElevation = 8.dp,
                                modifier = Modifier.testTag("vault_remove_leftover_button")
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
                                onPlay = { onPlayVideo(item, filteredPrivate) },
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
    val context = LocalContext.current
    val isVideo = download.mediaType.equals("Video", ignoreCase = true) ||
        download.mimeType.startsWith("video/", ignoreCase = true)
    val isShort = download.isShort || VideoStreamExtractor.isShortUrl(download.sourceUrl)
    val sizeBytes = remember(download.filePath, download.totalSize, download.downloadedSize) {
        val f = if (download.filePath.isNotBlank()) File(download.filePath) else null
        when {
            f != null && f.exists() && f.length() > 0L -> f.length()
            download.downloadedSize > 0L -> download.downloadedSize
            else -> download.totalSize
        }
    }
    var localFrame by remember(download.id, download.filePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(download.id, download.filePath, isVideo) {
        if (isVideo && download.filePath.isNotBlank() && localFrame == null) {
            localFrame = withContext(Dispatchers.IO) {
                MediaMuxerHelper.extractVideoFrameBitmap(context, "", download.filePath)
            }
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
                    .size(width = 82.dp, height = 60.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(velo.elevated),
                contentAlignment = Alignment.Center
            ) {
                val frame = localFrame
                when {
                    frame != null -> {
                        Image(
                            bitmap = frame.asImageBitmap(),
                            contentDescription = "Hidden video thumbnail",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    download.thumbnailUrl.isNotEmpty() -> {
                        AsyncImage(
                            model = download.thumbnailUrl,
                            contentDescription = "Hidden video thumbnail",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = if (isShort) Icons.Default.Bolt else Icons.Default.Lock,
                            contentDescription = null,
                            tint = velo.accentPrimary
                        )
                    }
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
                            text = if (isShort) "SHORT" else "LOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = velo.accentPrimary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.VolumeOff,
                        contentDescription = "Sound off by default",
                        tint = Color(0xFFFFB74D),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = buildString {
                            append(MediaMuxerHelper.formatByteSize(sizeBytes))
                            if (download.duration.isNotBlank() && download.duration != "--:--") {
                                append(" • ")
                                append(download.duration)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = velo.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VeloNeonIconButton(
                    icon = Icons.Default.LockOpen,
                    contentDescription = "Restore to Gallery",
                    onClick = onUnhide,
                    size = 40.dp,
                    iconSize = 19.dp,
                    filled = true,
                    modifier = Modifier.testTag("vault_unhide_button_${download.id}")
                )

                VeloNeonIconButton(
                    icon = Icons.Default.Delete,
                    contentDescription = "Delete permanently",
                    onClick = onDelete,
                    size = 40.dp,
                    iconSize = 19.dp,
                    isDanger = true,
                    filled = false,
                    modifier = Modifier.testTag("vault_delete_button_${download.id}")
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
