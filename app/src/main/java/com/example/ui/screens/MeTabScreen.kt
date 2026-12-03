package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeTabScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val isDarkTheme by viewModel.isDarkTheme.collectAsState()
    var wifiOnlyEnabled by remember { mutableStateOf(false) }
    var highSpeedEnabled by remember { mutableStateOf(true) }
    var cacheSize by remember { mutableStateOf(getCacheSize(context)) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    var permissionStatus by remember { mutableStateOf(PermissionHelper.getPermissionStatus(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionStatus = PermissionHelper.getPermissionStatus(context)
        if (permissionStatus.allGranted) {
            Toast.makeText(context, "All required permissions granted!", Toast.LENGTH_SHORT).show()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Me & Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = velo.textPrimary
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                // App Profile Header Card with User's Brand Logo
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = if (velo.isDark) 16.dp else 10.dp,
                                shape = RoundedCornerShape(22.dp),
                                ambientColor = NeonVioletBright.copy(alpha = 0.35f),
                                spotColor = NeonMagentaBright.copy(alpha = 0.35f)
                            ),
                        shape = RoundedCornerShape(22.dp),
                        color = velo.card.copy(alpha = 0.96f),
                        border = BorderStroke(
                            1.2.dp,
                            Brush.horizontalGradient(
                                listOf(NeonMagentaBright, velo.border, NeonPurpleDeep)
                            )
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            BrandPlayOrbitLogo(modifier = Modifier.size(62.dp))

                            Column {
                                Text(
                                    text = "Velo Downloader",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = velo.textPrimary
                                )
                                Text(
                                    text = "Real-Time Media & Gallery Engine",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = velo.textSecondary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(NeonMagentaBright, NeonPurpleDeep)
                                            )
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "GALLERY & RANGE RESUME",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                // Appearance Section (Dark Neon / Light Mode Toggle)
                item {
                    Text(
                        text = "Appearance & Theme",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.accentPrimary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                item {
                    NeonSettingsCard {
                        SettingSwitchRow(
                            icon = if (isDarkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                            title = "Light Theme",
                            subtitle = if (isDarkTheme) {
                                "Currently using Obsidian Neon Dark mode"
                            } else {
                                "Currently using Pearl Lavender Light mode"
                            },
                            checked = !isDarkTheme,
                            testTagName = "settings_light_theme_switch",
                            onCheckedChange = { enableLight ->
                                viewModel.setDarkTheme(!enableLight)
                            }
                        )
                    }
                }

                // Permissions Section
                item {
                    Text(
                        text = "Storage & App Permissions",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.accentPrimary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                item {
                    NeonSettingsCard {
                        SettingActionRow(
                            icon = Icons.Default.PermMedia,
                            title = "Gallery & Media Storage Access",
                            trailingText = if (permissionStatus.hasStoragePermission) "Granted" else "Tap to Grant",
                            trailingHighlight = if (permissionStatus.hasStoragePermission) velo.success else velo.accentPrimary,
                            testTagName = "settings_storage_permission_row",
                            onClick = {
                                val storagePerms = PermissionHelper.getRequiredStoragePermissions().toTypedArray()
                                permissionLauncher.launch(storagePerms)
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = velo.border.copy(alpha = 0.25f)
                        )

                        SettingActionRow(
                            icon = Icons.Default.Notifications,
                            title = "Background Download Notifications",
                            trailingText = if (permissionStatus.hasNotificationPermission) "Granted" else "Tap to Grant",
                            trailingHighlight = if (permissionStatus.hasNotificationPermission) velo.success else velo.accentPrimary,
                            testTagName = "settings_notification_permission_row",
                            onClick = {
                                val all = PermissionHelper.getAllRequiredRuntimePermissions()
                                permissionLauncher.launch(all)
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = velo.border.copy(alpha = 0.25f)
                        )

                        SettingActionRow(
                            icon = Icons.Default.Settings,
                            title = "Open Android App Permissions",
                            trailingText = "System Settings",
                            testTagName = "settings_open_system_permissions",
                            onClick = { PermissionHelper.openAppSettings(context) }
                        )
                    }
                }

                // Download Configurations Section
                item {
                    Text(
                        text = "Download Preferences",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.accentPrimary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                item {
                    NeonSettingsCard {
                        SettingSwitchRow(
                            icon = Icons.Default.Speed,
                            title = "Resume Interrupted Transfers",
                            subtitle = "Uses HTTP Byte-Range headers to pause & resume downloads",
                            checked = highSpeedEnabled,
                            onCheckedChange = { highSpeedEnabled = it }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = velo.border.copy(alpha = 0.25f)
                        )

                        SettingSwitchRow(
                            icon = Icons.Default.Wifi,
                            title = "Prefer Wi-Fi Networks",
                            subtitle = "Save mobile data while downloading large HD videos",
                            checked = wifiOnlyEnabled,
                            onCheckedChange = { wifiOnlyEnabled = it }
                        )
                    }
                }

                // Storage & Maintenance Section
                item {
                    Text(
                        text = "Storage & Cache",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.accentPrimary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                item {
                    NeonSettingsCard {
                        SettingActionRow(
                            icon = Icons.Default.CleaningServices,
                            title = "Clear Cache & Temp Files",
                            trailingText = cacheSize,
                            testTagName = "settings_clear_cache_row",
                            onClick = { showClearCacheDialog = true }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = velo.border.copy(alpha = 0.25f)
                        )

                        SettingActionRow(
                            icon = Icons.Default.DeleteForever,
                            title = "Purge All Downloaded Records",
                            trailingText = "Database Reset",
                            trailingHighlight = velo.error,
                            testTagName = "settings_purge_downloads_row",
                            onClick = {
                                viewModel.clearAllDownloads()
                                Toast.makeText(context, "Downloads wiped cleanly", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }

                // Information & Help
                item {
                    Text(
                        text = "Application Info",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = velo.accentPrimary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                item {
                    NeonSettingsCard {
                        SettingActionRow(
                            icon = Icons.Default.Info,
                            title = "About Velo Downloader",
                            trailingText = "v1.0.0",
                            testTagName = "settings_about_row",
                            onClick = { showAboutDialog = true }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = velo.border.copy(alpha = 0.25f)
                        )

                        SettingActionRow(
                            icon = Icons.Default.Share,
                            title = "Copy App Information",
                            trailingText = "Clipboard",
                            testTagName = "settings_share_row",
                            onClick = {
                                clipboardManager.setText(
                                    AnnotatedString("Velo Downloader - Real-time video & audio downloader with direct Gallery saving")
                                )
                                Toast.makeText(context, "App info copied to clipboard", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = velo.surface,
            title = { Text("Clear Temporary Cache", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
            text = {
                Text(
                    "This will remove temporary thumbnails and caches. Your saved Gallery and Music files will not be affected.",
                    color = velo.textSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            context.cacheDir.deleteRecursively()
                            cacheSize = getCacheSize(context)
                            Toast.makeText(context, "Cache wiped successfully", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                        showClearCacheDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = velo.accentPrimary)
                ) {
                    Text("Clear", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel", color = velo.textSecondary)
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = velo.surface,
            title = { Text("About Velo Downloader", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Velo Downloader extracts real video and audio streams with exact MB sizes and saves completed media directly to your device Gallery and Music library.",
                        color = velo.textSecondary
                    )
                    Text(
                        "Supports OkHttp background transfers, HTTP Range pause/resume, and automatic video+audio muxing.",
                        color = velo.textSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Done", color = velo.accentPrimary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun NeonSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val velo = LocalVeloColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = velo.card.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, velo.border.copy(alpha = 0.52f))
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun SettingSwitchRow(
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
            .defaultMinSize(minHeight = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .then(if (testTagName.isNotEmpty()) Modifier.testTag(testTagName) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(velo.elevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = velo.accentPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = velo.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = velo.textSecondary
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = velo.accentPrimary,
                uncheckedThumbColor = velo.textSecondary,
                uncheckedTrackColor = velo.elevated,
                uncheckedBorderColor = velo.border.copy(alpha = 0.55f)
            )
        )
    }
}

@Composable
fun SettingActionRow(
    icon: ImageVector,
    title: String,
    trailingText: String,
    trailingHighlight: Color? = null,
    testTagName: String = "",
    onClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    val highlight = trailingHighlight ?: velo.accentPrimary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable { onClick() }
            .then(if (testTagName.isNotEmpty()) Modifier.testTag(testTagName) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(velo.elevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = velo.accentPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = velo.textPrimary,
            modifier = Modifier.weight(1f)
        )

        Text(
            text = trailingText,
            style = MaterialTheme.typography.labelMedium,
            color = highlight,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun getCacheSize(context: Context): String {
    return try {
        val size = getFolderSize(context.cacheDir)
        val mb = size / (1024 * 1024)
        if (mb > 0) "$mb MB" else "${size / 1024} KB"
    } catch (_: Exception) {
        "0 KB"
    }
}

private fun getFolderSize(dir: File): Long {
    var size = 0L
    dir.listFiles()?.forEach { file ->
        size += if (file.isDirectory) getFolderSize(file) else file.length()
    }
    return size
}
