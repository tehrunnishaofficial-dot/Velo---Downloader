package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.PermissionStatusSummary

@Composable
fun MeThemePickerDialog(
    isDarkTheme: Boolean,
    onSelectDark: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("me_theme_picker_dialog"),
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
                Text(
                    text = "App Theme",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )
                Text(
                    text = "Choose how Velo Downloader looks across all screens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = velo.textSecondary
                )

                ThemeOptionTile(
                    icon = Icons.Rounded.DarkMode,
                    title = "Neon Purple (Dark)",
                    subtitle = "Obsidian black with glowing violet borders",
                    selected = isDarkTheme,
                    previewBrush = Brush.horizontalGradient(
                        listOf(Color(0xFF0A0318), NeonVioletBright, NeonMagentaBright)
                    ),
                    modifier = Modifier.testTag("me_theme_option_dark"),
                    onClick = {
                        onSelectDark(true)
                        onDismiss()
                    }
                )

                ThemeOptionTile(
                    icon = Icons.Rounded.LightMode,
                    title = "Pearl Lavender (Light)",
                    subtitle = "Bright lavender surface with vibrant accents",
                    selected = !isDarkTheme,
                    previewBrush = Brush.horizontalGradient(
                        listOf(Color(0xFFF7F2FF), Color(0xFFD2B8FF), Color(0xFFD916DF))
                    ),
                    modifier = Modifier.testTag("me_theme_option_light"),
                    onClick = {
                        onSelectDark(false)
                        onDismiss()
                    }
                )

                Spacer(modifier = Modifier.height(2.dp))
                VeloNeonSecondaryButton(
                    text = "Close",
                    minHeight = 44.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun ThemeOptionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    previewBrush: Brush,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 60.dp)
            .clip(shape)
            .background(if (selected) velo.elevated else velo.card.copy(alpha = 0.7f))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                brush = if (selected) {
                    Brush.horizontalGradient(listOf(NeonMagentaBright, NeonVioletBright))
                } else {
                    Brush.horizontalGradient(listOf(velo.border.copy(alpha = 0.45f), velo.border.copy(alpha = 0.45f)))
                },
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(previewBrush)
                .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = velo.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = velo.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Selected",
                tint = NeonMagentaBright,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
fun MeDownloadSettingsDialog(
    autoSaveToGallery: Boolean,
    resumeEnabled: Boolean,
    wifiOnly: Boolean,
    cacheSizeText: String,
    onToggleAutoSave: (Boolean) -> Unit,
    onToggleResume: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onClearCacheClick: () -> Unit,
    onPurgeDownloadsClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("me_download_settings_dialog"),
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Download Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )

                DialogSwitchItem(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Auto-Save to Gallery",
                    subtitle = if (autoSaveToGallery) "Saves directly to device Gallery" else "Keeps downloads inside Velo only",
                    checked = autoSaveToGallery,
                    testTagName = "settings_auto_save_gallery_switch",
                    onCheckedChange = onToggleAutoSave
                )

                HorizontalDivider(color = velo.border.copy(alpha = 0.25f))

                DialogSwitchItem(
                    icon = Icons.Rounded.Speed,
                    title = "Resume Transfers",
                    subtitle = "Pause & resume interrupted downloads",
                    checked = resumeEnabled,
                    testTagName = "settings_resume_switch",
                    onCheckedChange = onToggleResume
                )

                HorizontalDivider(color = velo.border.copy(alpha = 0.25f))

                DialogSwitchItem(
                    icon = Icons.Rounded.Wifi,
                    title = "Wi-Fi Only Downloads",
                    subtitle = "Avoid mobile data usage",
                    checked = wifiOnly,
                    testTagName = "settings_wifi_only_switch",
                    onCheckedChange = onToggleWifiOnly
                )

                HorizontalDivider(color = velo.border.copy(alpha = 0.25f))

                DialogActionItem(
                    icon = Icons.Rounded.CleaningServices,
                    title = "Clear Cache",
                    subtitle = "Current temp cache: $cacheSizeText",
                    actionText = "Clear",
                    testTagName = "settings_clear_cache_row",
                    onClick = onClearCacheClick
                )

                DialogActionItem(
                    icon = Icons.Rounded.DeleteForever,
                    title = "Purge All Downloads",
                    subtitle = "Deletes public files & history",
                    actionText = "Reset",
                    isDanger = true,
                    testTagName = "settings_purge_downloads_row",
                    onClick = onPurgeDownloadsClick
                )

                Spacer(modifier = Modifier.height(4.dp))
                VeloNeonButton(
                    text = "Done",
                    minHeight = 44.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
fun MePrivacySecurityDialog(
    isVaultConfigured: Boolean,
    autoSaveToGallery: Boolean,
    permissionStatus: PermissionStatusSummary,
    cacheSizeText: String,
    onSetupOrChangeVault: () -> Unit,
    onToggleAutoSave: (Boolean) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onClearCacheClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("me_privacy_security_dialog"),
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Privacy & Security",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )

                DialogActionItem(
                    icon = Icons.Rounded.Lock,
                    title = "Private Vault Lock",
                    subtitle = if (isVaultConfigured) {
                        "Password & backup recovery active"
                    } else {
                        "Not configured yet (File tab pull-down)"
                    },
                    actionText = if (isVaultConfigured) "Update" else "Set Up",
                    testTagName = "privacy_vault_button",
                    onClick = onSetupOrChangeVault
                )

                HorizontalDivider(color = velo.border.copy(alpha = 0.25f))

                DialogSwitchItem(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Auto-Save to Gallery",
                    subtitle = if (autoSaveToGallery) "Visible in device Gallery" else "Private inside Velo App only",
                    checked = autoSaveToGallery,
                    testTagName = "privacy_auto_save_switch",
                    onCheckedChange = onToggleAutoSave
                )

                HorizontalDivider(color = velo.border.copy(alpha = 0.25f))

                DialogActionItem(
                    icon = Icons.Rounded.PermMedia,
                    title = "Media Storage Access",
                    subtitle = if (permissionStatus.hasStoragePermission) "Granted" else "Required for Gallery sync",
                    actionText = if (permissionStatus.hasStoragePermission) "Granted" else "Grant",
                    isGranted = permissionStatus.hasStoragePermission,
                    testTagName = "settings_storage_permission_row",
                    onClick = onRequestStoragePermission
                )

                DialogActionItem(
                    icon = Icons.Rounded.Notifications,
                    title = "Notification Permission",
                    subtitle = if (permissionStatus.hasNotificationPermission) "Granted" else "Allow download alerts",
                    actionText = if (permissionStatus.hasNotificationPermission) "Granted" else "Grant",
                    isGranted = permissionStatus.hasNotificationPermission,
                    testTagName = "settings_notification_permission_row",
                    onClick = onRequestNotificationPermission
                )

                DialogActionItem(
                    icon = Icons.Rounded.CleaningServices,
                    title = "Temporary Cache",
                    subtitle = "Size: $cacheSizeText",
                    actionText = "Clear",
                    onClick = onClearCacheClick
                )

                DialogActionItem(
                    icon = Icons.Rounded.Settings,
                    title = "System App Settings",
                    subtitle = "Manage Android permissions",
                    actionText = "Open",
                    testTagName = "settings_open_system_permissions",
                    onClick = onOpenSystemSettings
                )

                Spacer(modifier = Modifier.height(4.dp))
                VeloNeonButton(
                    text = "Done",
                    minHeight = 44.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
fun MeAboutDialog(
    versionName: String,
    versionCode: Long,
    packageName: String,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("me_about_dialog"),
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
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BrandPlayOrbitLogo(modifier = Modifier.size(64.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(velo.elevated)
                        .border(1.dp, velo.border.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (versionCode > 0L) "Version $versionName (Build $versionCode)" else "Version $versionName",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = velo.accentPrimary
                    )
                }

                Text(
                    text = "Fast video, HLS (.m3u8), and audio downloader with exact file sizes, resumable transfers, optional Gallery saving, built-in media players, and a password-protected Private Vault.",
                    style = MaterialTheme.typography.bodySmall,
                    color = velo.textSecondary
                )

                Text(
                    text = "Tip: Pull down and hold for 3 seconds on the File tab to unlock your Private Vault.",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = velo.accentPrimary,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Package: $packageName",
                    style = MaterialTheme.typography.labelSmall,
                    color = velo.textSecondary.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(4.dp))
                VeloNeonButton(
                    text = "Close",
                    minHeight = 44.dp,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
fun MeClearCacheConfirmDialog(
    cacheSizeText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = velo.surface,
        title = {
            Text(
                text = "Clear Temporary Cache",
                fontWeight = FontWeight.ExtraBold,
                color = velo.textPrimary
            )
        },
        text = {
            Text(
                text = "This removes temporary thumbnails and cache files ($cacheSizeText). Your downloaded videos, music, and Private Vault stay safe.",
                color = velo.textSecondary
            )
        },
        confirmButton = {
            VeloNeonButton(
                text = "Clear Cache",
                icon = Icons.Rounded.CleaningServices,
                minHeight = 44.dp,
                fontSize = 13.sp,
                onClick = onConfirm
            )
        },
        dismissButton = {
            VeloNeonSecondaryButton(
                text = "Cancel",
                minHeight = 44.dp,
                fontSize = 13.sp,
                onClick = onDismiss
            )
        }
    )
}

@Composable
fun MePurgeDownloadsConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val velo = LocalVeloColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = velo.surface,
        title = {
            Text(
                text = "Purge All Downloads?",
                fontWeight = FontWeight.ExtraBold,
                color = velo.textPrimary
            )
        },
        text = {
            Text(
                text = "This will permanently delete all public downloaded files and history. Files hidden in your Private Vault stay untouched.",
                color = velo.textSecondary
            )
        },
        confirmButton = {
            VeloNeonButton(
                text = "Delete All",
                icon = Icons.Rounded.DeleteForever,
                isDanger = true,
                minHeight = 44.dp,
                fontSize = 13.sp,
                onClick = onConfirm
            )
        },
        dismissButton = {
            VeloNeonSecondaryButton(
                text = "Cancel",
                minHeight = 44.dp,
                fontSize = 13.sp,
                onClick = onDismiss
            )
        }
    )
}

@Composable
private fun DialogSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTagName: String = "",
    onCheckedChange: (Boolean) -> Unit
) {
    val velo = LocalVeloColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .then(if (testTagName.isNotEmpty()) Modifier.testTag(testTagName) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = velo.accentPrimary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = velo.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = velo.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        MeNeonToggleSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun DialogActionItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionText: String,
    isGranted: Boolean = false,
    isDanger: Boolean = false,
    testTagName: String = "",
    onClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .then(if (testTagName.isNotEmpty()) Modifier.testTag(testTagName) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDanger) velo.error else velo.accentPrimary,
            modifier = Modifier.size(21.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = velo.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = velo.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isGranted) {
            Surface(
                shape = RoundedCornerShape(50),
                color = velo.success.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, velo.success.copy(alpha = 0.55f))
            ) {
                Text(
                    text = actionText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = velo.success,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        } else {
            VeloNeonButton(
                text = actionText,
                isDanger = isDanger,
                minHeight = 34.dp,
                fontSize = 11.5.sp,
                horizontalPadding = 12.dp,
                glowElevation = 4.dp,
                onClick = onClick
            )
        }
    }
}
