package com.example.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.MeAboutDialog
import com.example.ui.components.MeClearCacheConfirmDialog
import com.example.ui.components.MeDownloadSettingsDialog
import com.example.ui.components.MeDownloadStats
import com.example.ui.components.MeNeonToggleSwitch
import com.example.ui.components.MePrivacySecurityDialog
import com.example.ui.components.MeProfileStatsCard
import com.example.ui.components.MePurgeDownloadsConfirmDialog
import com.example.ui.components.MeSettingCardRow
import com.example.ui.components.MeThemePickerDialog
import com.example.ui.components.MeThemeSelectorPill
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.components.VaultPasswordSetupDialog
import com.example.ui.components.VaultUnlockDialog
import com.example.ui.components.formatCompactBytes
import com.example.ui.theme.LocalBottomNavClearance
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonVioletBright
import com.example.util.MediaMuxerHelper
import com.example.util.PermissionHelper
import com.example.viewmodel.DownloadViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MeTabScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val hasLoadedDownloads by viewModel.hasLoadedDownloads.collectAsStateWithLifecycle()
    val isDarkTheme by viewModel.isDarkTheme.collectAsStateWithLifecycle()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsStateWithLifecycle()
    val autoSaveToGallery by viewModel.autoSaveToGallery.collectAsStateWithLifecycle()
    val resumeEnabled by viewModel.resumeEnabled.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val isVaultConfigured by viewModel.isVaultConfigured.collectAsStateWithLifecycle()

    val appVersionInfo = remember(context) { resolveAppVersionInfo(context) }

    var stats by remember { mutableStateOf(MeDownloadStats()) }
    var cacheSizeText by remember { mutableStateOf("0 B") }
    var permissionStatus by remember { mutableStateOf(PermissionHelper.getPermissionStatus(context)) }

    // Dialog states
    var showThemeDialog by remember { mutableStateOf(false) }
    var showDownloadSettingsDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showPurgeDialog by remember { mutableStateOf(false) }
    var showVaultVerifyBeforeChange by remember { mutableStateOf(false) }
    var showVaultSetupDialog by remember { mutableStateOf(false) }

    // Refresh permissions & cache size when returning from system settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionStatus = PermissionHelper.getPermissionStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Recompute genuine download statistics & available device storage on IO
    LaunchedEffect(allDownloads, hasLoadedDownloads) {
        val computed = withContext(Dispatchers.IO) {
            val completed = allDownloads.filter { it.status == "COMPLETED" }
            val totalBytes = completed.sumOf { item ->
                MediaMuxerHelper.resolveActualFileSize(
                    context = context,
                    galleryUri = item.galleryUri,
                    filePath = item.filePath,
                    fallbackBytes = maxOf(item.downloadedSize, item.totalSize)
                )
            }
            val freeBytes = queryAvailableDeviceBytes()
            val cacheBytes = calculateFolderSize(context.cacheDir)
            Triple(
                MeDownloadStats(
                    completedCount = completed.size,
                    totalSizeBytes = totalBytes,
                    freeStorageBytes = freeBytes,
                    isReady = hasLoadedDownloads
                ),
                formatCompactBytes(cacheBytes),
                Unit
            )
        }
        stats = computed.first
        cacheSizeText = computed.second
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionStatus = PermissionHelper.getPermissionStatus(context)
        if (granted) {
            viewModel.setNotificationsEnabled(true)
            Toast.makeText(context, "Download notifications enabled", Toast.LENGTH_SHORT).show()
        } else {
            viewModel.setNotificationsEnabled(false)
            Toast.makeText(
                context,
                "Allow notifications in Android App Settings to receive download alerts",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionStatus = PermissionHelper.getPermissionStatus(context)
        if (permissionStatus.allGranted) {
            Toast.makeText(context, "Permissions granted", Toast.LENGTH_SHORT).show()
        }
    }

    val effectiveNotificationsOn = notificationsEnabled && permissionStatus.hasNotificationPermission

    fun handleNotificationsToggle(targetEnabled: Boolean) {
        if (targetEnabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissionStatus.hasNotificationPermission) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.setNotificationsEnabled(true)
                Toast.makeText(context, "Download notifications turned ON", Toast.LENGTH_SHORT).show()
            }
        } else {
            viewModel.setNotificationsEnabled(false)
            Toast.makeText(context, "Download notifications turned OFF", Toast.LENGTH_SHORT).show()
        }
    }

    val chevronTint = if (velo.isDark) Color(0xFFE7DCFF) else velo.textSecondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("me_tab_screen")
    ) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
        ) {
            // 1. Top Brand Header ("Link to Video / Downloader" + circular Settings button)
            MeTopBrandHeader(
                onSettingsClick = {
                    cacheSizeText = formatCompactBytes(calculateFolderSize(context.cacheDir))
                    showDownloadSettingsDialog = true
                }
            )

                val bottomNavClearance = LocalBottomNavClearance.current
                // 2. Scrollable Profile Card & Separate Settings Rows
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("me_tab_scroll_list"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = 22.dp + bottomNavClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                // Hero Profile + Real Download Statistics Card
                item(key = "profile_stats") {
                    MeProfileStatsCard(stats = stats)
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // App Theme Row
                item(key = "setting_theme") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.me_setting_theme_title),
                        subtitle = stringResource(R.string.me_setting_theme_desc),
                        onClick = { showThemeDialog = true },
                        modifier = Modifier.testTag("me_row_app_theme")
                    ) {
                        MeThemeSelectorPill(
                            isDarkTheme = isDarkTheme,
                            onClick = { showThemeDialog = true },
                            modifier = Modifier.testTag("me_theme_selector_pill")
                        )
                    }
                }

                // Notifications Row
                item(key = "setting_notifications") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.Notifications,
                        title = stringResource(R.string.me_setting_notifications_title),
                        subtitle = stringResource(R.string.me_setting_notifications_desc),
                        onClick = { handleNotificationsToggle(!effectiveNotificationsOn) },
                        modifier = Modifier.testTag("me_row_notifications")
                    ) {
                        MeNeonToggleSwitch(
                            checked = effectiveNotificationsOn,
                            onCheckedChange = { handleNotificationsToggle(it) },
                            modifier = Modifier.testTag("me_notifications_switch")
                        )
                    }
                }

                // Privacy & Security Row
                item(key = "setting_privacy") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.VerifiedUser,
                        title = stringResource(R.string.me_setting_privacy_title),
                        subtitle = stringResource(R.string.me_setting_privacy_desc),
                        onClick = {
                            permissionStatus = PermissionHelper.getPermissionStatus(context)
                            cacheSizeText = formatCompactBytes(calculateFolderSize(context.cacheDir))
                            showPrivacyDialog = true
                        },
                        modifier = Modifier.testTag("me_row_privacy_security")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = chevronTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Rate Us Row
                item(key = "setting_rate") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.Star,
                        title = stringResource(R.string.me_setting_rate_title),
                        subtitle = stringResource(R.string.me_setting_rate_desc),
                        onClick = { openStoreForRating(context) },
                        modifier = Modifier.testTag("me_row_rate_us")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = chevronTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // Share App Row
                item(key = "setting_share") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.Share,
                        title = stringResource(R.string.me_setting_share_title),
                        subtitle = stringResource(R.string.me_setting_share_desc),
                        onClick = { shareApplication(context) },
                        modifier = Modifier.testTag("me_row_share_app")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = chevronTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // About App Row (real dynamic versionName)
                item(key = "setting_about") {
                    MeSettingCardRow(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.me_setting_about_title),
                        subtitle = stringResource(R.string.me_version_format, appVersionInfo.versionName),
                        onClick = { showAboutDialog = true },
                        modifier = Modifier.testTag("me_row_about_app")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = chevronTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }

    // Dialogs
    if (showThemeDialog) {
        MeThemePickerDialog(
            isDarkTheme = isDarkTheme,
            onSelectDark = { dark -> viewModel.setDarkTheme(dark) },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showDownloadSettingsDialog) {
        MeDownloadSettingsDialog(
            autoSaveToGallery = autoSaveToGallery,
            resumeEnabled = resumeEnabled,
            wifiOnly = wifiOnly,
            cacheSizeText = cacheSizeText,
            onToggleAutoSave = { enabled ->
                viewModel.setAutoSaveToGallery(enabled)
                Toast.makeText(
                    context,
                    if (enabled) "Auto-Save to Gallery ON" else "Auto-Save to Gallery OFF",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onToggleResume = { viewModel.setResumeEnabled(it) },
            onToggleWifiOnly = { viewModel.setWifiOnly(it) },
            onClearCacheClick = {
                showDownloadSettingsDialog = false
                showClearCacheDialog = true
            },
            onPurgeDownloadsClick = {
                showDownloadSettingsDialog = false
                showPurgeDialog = true
            },
            onDismiss = { showDownloadSettingsDialog = false }
        )
    }

    if (showPrivacyDialog) {
        MePrivacySecurityDialog(
            isVaultConfigured = isVaultConfigured,
            autoSaveToGallery = autoSaveToGallery,
            permissionStatus = permissionStatus,
            cacheSizeText = cacheSizeText,
            onSetupOrChangeVault = {
                showPrivacyDialog = false
                if (isVaultConfigured) {
                    showVaultVerifyBeforeChange = true
                } else {
                    showVaultSetupDialog = true
                }
            },
            onToggleAutoSave = { enabled ->
                viewModel.setAutoSaveToGallery(enabled)
                Toast.makeText(
                    context,
                    if (enabled) "Auto-Save to Gallery ON" else "Auto-Save to Gallery OFF",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onRequestStoragePermission = {
                val perms = PermissionHelper.getRequiredStoragePermissions().toTypedArray()
                multiPermissionLauncher.launch(perms)
            },
            onRequestNotificationPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    Toast.makeText(context, "Notifications permission is already granted", Toast.LENGTH_SHORT).show()
                }
            },
            onOpenSystemSettings = {
                PermissionHelper.openAppSettings(context)
            },
            onClearCacheClick = {
                showPrivacyDialog = false
                showClearCacheDialog = true
            },
            onDismiss = { showPrivacyDialog = false }
        )
    }

    if (showVaultVerifyBeforeChange) {
        VaultUnlockDialog(
            title = "Verify Vault Password",
            subtitle = "Enter your current Private Vault password to update security credentials.",
            confirmLabel = "Verify",
            verifyPrimary = { viewModel.verifyVaultPrimaryPassword(it) },
            onResetWithBackup = { backup, newPrimary ->
                val ok = viewModel.resetVaultPasswordWithBackup(backup, newPrimary)
                if (ok) {
                    Toast.makeText(context, "Vault password reset successfully", Toast.LENGTH_SHORT).show()
                }
                ok
            },
            onSuccess = {
                showVaultVerifyBeforeChange = false
                showVaultSetupDialog = true
            },
            onDismiss = { showVaultVerifyBeforeChange = false }
        )
    }

    if (showVaultSetupDialog) {
        VaultPasswordSetupDialog(
            isChanging = isVaultConfigured,
            onSave = { primary, backup ->
                viewModel.setupVaultPasswords(primary, backup)
                showVaultSetupDialog = false
                Toast.makeText(
                    context,
                    if (isVaultConfigured) "Private Vault password updated" else "Private Vault password set",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showVaultSetupDialog = false }
        )
    }

    if (showClearCacheDialog) {
        MeClearCacheConfirmDialog(
            cacheSizeText = cacheSizeText,
            onConfirm = {
                runCatching { context.cacheDir.deleteRecursively() }
                cacheSizeText = formatCompactBytes(calculateFolderSize(context.cacheDir))
                showClearCacheDialog = false
                Toast.makeText(context, "Cache cleared", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showClearCacheDialog = false }
        )
    }

    if (showPurgeDialog) {
        MePurgeDownloadsConfirmDialog(
            onConfirm = {
                viewModel.clearAllDownloads()
                showPurgeDialog = false
                Toast.makeText(context, "Public downloads cleared", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showPurgeDialog = false }
        )
    }

    if (showAboutDialog) {
        MeAboutDialog(
            versionName = appVersionInfo.versionName,
            versionCode = appVersionInfo.versionCode,
            packageName = context.packageName,
            onDismiss = { showAboutDialog = false }
        )
    }
}

@Composable
private fun MeTopBrandHeader(
    onSettingsClick: () -> Unit
) {
    val velo = LocalVeloColors.current
    val linkToText = stringResource(R.string.me_brand_link_to)
    val videoText = stringResource(R.string.me_brand_video)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            BrandPlayOrbitLogo(modifier = Modifier.size(58.dp))

            Column {
                Text(
                    text = buildAnnotatedString {
                        withStyle(
                            SpanStyle(
                                color = velo.textPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 25.sp
                            )
                        ) {
                            append(linkToText)
                        }
                        withStyle(
                            SpanStyle(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(NeonMagentaBright, Color(0xFFC538FF))
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 25.sp
                            )
                        ) {
                            append(videoText)
                        }
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.me_brand_downloader),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    color = velo.textPrimary.copy(alpha = 0.92f),
                    maxLines = 1
                )
            }
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(46.dp)
                .testTag("me_settings_button")
                .shadow(
                    elevation = if (velo.isDark) 12.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = NeonVioletBright.copy(alpha = 0.55f),
                    spotColor = NeonVioletBright.copy(alpha = 0.55f)
                )
                .clip(CircleShape)
                .background(
                    if (velo.isDark) Color(0xFF1A0B33).copy(alpha = 0.88f)
                    else velo.card.copy(alpha = 0.95f)
                )
                .border(
                    width = 1.2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            NeonMagentaBright.copy(alpha = 0.72f),
                            NeonVioletBright.copy(alpha = 0.85f)
                        )
                    ),
                    shape = CircleShape
                )
                .clickable(onClick = onSettingsClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.me_settings_button_cd),
                tint = if (velo.isDark) Color.White else velo.textPrimary,
                modifier = Modifier.size(23.dp)
            )
        }
    }
}

private data class AppVersionInfo(
    val versionName: String,
    val versionCode: Long
)

private fun resolveAppVersionInfo(context: Context): AppVersionInfo {
    val pkgInfo = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }.getOrNull()
    val resolvedName = pkgInfo?.versionName?.takeIf { it.isNotBlank() }
        ?: BuildConfig.VERSION_NAME.takeIf { it.isNotBlank() }
        ?: "—"
    val resolvedCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it) }
        ?: BuildConfig.VERSION_CODE.toLong()
    return AppVersionInfo(versionName = resolvedName, versionCode = resolvedCode)
}

private fun queryAvailableDeviceBytes(): Long? {
    return runCatching {
        StatFs(Environment.getDataDirectory().path).availableBytes
    }.getOrNull()?.takeIf { it >= 0L }
}

private fun calculateFolderSize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { child ->
        total += if (child.isDirectory) calculateFolderSize(child) else child.length()
    }
    return total
}

private fun shareApplication(context: Context) {
    val appName = context.getString(R.string.app_name)
    val storeUrl = "https://play.google.com/store/apps/details?id=${context.packageName}"
    val subject = context.getString(R.string.me_share_subject, appName)
    val body = context.getString(R.string.me_share_body, appName, storeUrl)

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    val chooser = Intent.createChooser(
        shareIntent,
        context.getString(R.string.me_share_chooser_title, appName)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(chooser)
    } catch (_: Exception) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(appName, body))
        Toast.makeText(context, "Share link copied to clipboard", Toast.LENGTH_SHORT).show()
    }
}

private fun openStoreForRating(context: Context) {
    val marketIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("market://details?id=${context.packageName}")
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(marketIntent)
    } catch (_: ActivityNotFoundException) {
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(webIntent)
        } catch (_: Exception) {
            Toast.makeText(context, "No store app available on this device", Toast.LENGTH_SHORT).show()
        }
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open store listing", Toast.LENGTH_SHORT).show()
    }
}
