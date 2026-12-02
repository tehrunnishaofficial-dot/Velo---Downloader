package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeTabScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Me & Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // App Profile Header
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "Velo Downloader",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Real-Time Media & Gallery Engine",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "GALLERY & RANGE RESUME",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Permissions Section
            item {
                Text(
                    text = "Storage & App Permissions",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingActionRow(
                            icon = Icons.Default.Folder,
                            title = "Gallery & Media Storage Access",
                            trailingText = if (permissionStatus.hasStoragePermission) "Granted" else "Tap to Grant",
                            testTagName = "settings_storage_permission_row",
                            onClick = {
                                val storagePerms = PermissionHelper.getRequiredStoragePermissions().toTypedArray()
                                permissionLauncher.launch(storagePerms)
                            }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        SettingActionRow(
                            icon = Icons.Default.Notifications,
                            title = "Background Download Notifications",
                            trailingText = if (permissionStatus.hasNotificationPermission) "Granted" else "Tap to Grant",
                            testTagName = "settings_notification_permission_row",
                            onClick = {
                                val all = PermissionHelper.getAllRequiredRuntimePermissions()
                                permissionLauncher.launch(all)
                            }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        SettingActionRow(
                            icon = Icons.Default.Settings,
                            title = "Open Android App Permissions",
                            trailingText = "System Settings",
                            testTagName = "settings_open_system_permissions",
                            onClick = { PermissionHelper.openAppSettings(context) }
                        )
                    }
                }
            }

            // Download Configurations Section
            item {
                Text(
                    text = "Download Preferences",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingSwitchRow(
                            icon = Icons.Default.Speed,
                            title = "Resume Interrupted Transfers",
                            subtitle = "Uses HTTP Byte-Range headers to pause & resume downloads",
                            checked = highSpeedEnabled,
                            onCheckedChange = { highSpeedEnabled = it }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        SettingSwitchRow(
                            icon = Icons.Default.Wifi,
                            title = "Prefer Wi-Fi Networks",
                            subtitle = "Save mobile data while downloading large HD videos",
                            checked = wifiOnlyEnabled,
                            onCheckedChange = { wifiOnlyEnabled = it }
                        )
                    }
                }
            }

            // Storage & Maintenance Section
            item {
                Text(
                    text = "Storage & Cache",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingActionRow(
                            icon = Icons.Default.CleaningServices,
                            title = "Clear Cache & Temp Files",
                            trailingText = cacheSize,
                            testTagName = "settings_clear_cache_row",
                            onClick = { showClearCacheDialog = true }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                        SettingActionRow(
                            icon = Icons.Default.DeleteForever,
                            title = "Purge All Downloaded Records",
                            trailingText = "Database Reset",
                            testTagName = "settings_purge_downloads_row",
                            onClick = {
                                viewModel.clearAllDownloads()
                                Toast.makeText(context, "Downloads wiped cleanly", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }

            // Information & Help
            item {
                Text(
                    text = "Application Info",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingActionRow(
                            icon = Icons.Default.Info,
                            title = "About Velo Downloader",
                            trailingText = "v1.0.0",
                            testTagName = "settings_about_row",
                            onClick = { showAboutDialog = true }
                        )

                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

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
            title = { Text("Clear Temporary Cache", fontWeight = FontWeight.Bold) },
            text = { Text("This will remove temporary thumbnails and caches. Your saved Gallery and Music files will not be affected.") },
            confirmButton = {
                Button(onClick = {
                    try {
                        context.cacheDir.deleteRecursively()
                        cacheSize = getCacheSize(context)
                        Toast.makeText(context, "Cache wiped successfully", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    showClearCacheDialog = false
                }) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About Velo Downloader", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Velo Downloader extracts real video and audio streams with exact MB sizes and saves completed media directly to your device Gallery and Music library.")
                    Text("Supports OkHttp background transfers, HTTP Range pause/resume, and automatic video+audio muxing.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
fun SettingActionRow(
    icon: ImageVector,
    title: String,
    trailingText: String,
    testTagName: String = "",
    onClick: () -> Unit
) {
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
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )

        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )

        Text(
            text = trailingText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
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
