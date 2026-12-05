package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DownloadEntity
import com.example.network.VideoStreamExtractor
import com.example.ui.components.BrandPlayOrbitLogo
import com.example.ui.components.FileCategoryCapsuleBar
import com.example.ui.components.FileCategoryTab
import com.example.ui.components.FileEmptyFolderState
import com.example.ui.components.FileFilterSortDialog
import com.example.ui.components.FileManagerOptionsDialog
import com.example.ui.components.FileQuickDownloadDialog
import com.example.ui.components.FileSortMode
import com.example.ui.components.FileStatusFilter
import com.example.ui.components.LongPressVideoOptionsDialog
import com.example.ui.components.ObsidianNeonWavesBackground
import com.example.ui.components.PrivateMxVideoPlayerDialog
import com.example.ui.components.PrivateVaultScreen
import com.example.ui.components.PullDownVaultHintBanner
import com.example.ui.components.RenameFileDialog
import com.example.ui.components.VaultPasswordSetupDialog
import com.example.ui.components.VaultUnlockDialog
import com.example.ui.components.VeloNeonButton
import com.example.ui.components.VeloNeonSecondaryButton
import com.example.ui.theme.LocalBottomNavClearance
import com.example.ui.theme.LocalVeloColors
import com.example.ui.theme.NeonMagentaBright
import com.example.ui.theme.NeonPurpleDeep
import com.example.ui.theme.NeonVioletBright
import com.example.util.LeftoverGalleryScanResult
import com.example.util.MediaMuxerHelper
import com.example.util.PermissionHelper
import com.example.util.VaultHideResult
import com.example.viewmodel.DownloadViewModel
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.ceil

private data class PendingHideDeleteConsent(
    val download: DownloadEntity,
    val stagedVaultPath: String,
    val pendingUris: List<Uri>,
    val pendingDiskPaths: List<String>
)

@Composable
fun DownloadManagerScreen(
    viewModel: DownloadViewModel,
    modifier: Modifier = Modifier
) {
    val velo = LocalVeloColors.current
    val bottomNavClearance = LocalBottomNavClearance.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val allDownloads by viewModel.allDownloads.collectAsState()
    val hasLoadedDownloads by viewModel.hasLoadedDownloads.collectAsState()
    val privateDownloads by viewModel.privateDownloads.collectAsState()
    val isVaultConfigured by viewModel.isVaultConfigured.collectAsState()

    // File tab filters, search & sorting
    var selectedCategory by remember { mutableStateOf(FileCategoryTab.ALL_FILES) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(FileSortMode.NEWEST) }
    var statusFilter by remember { mutableStateOf(FileStatusFilter.ALL) }

    // Dialog states
    var showFilterDialog by remember { mutableStateOf(false) }
    var showOptionsDialog by remember { mutableStateOf(false) }
    var showQuickDownloadDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DownloadEntity?>(null) }

    // In-app playback states
    var activeAudioPlayback by remember { mutableStateOf<DownloadEntity?>(null) }
    var activeVideoPlayback by remember { mutableStateOf<DownloadEntity?>(null) }

    // Private Vault MX Player playback state (strictly isolated, sound ALWAYS starts OFF!)
    var vaultSessionId by remember { mutableIntStateOf(0) }
    var activePrivatePlaylist by remember { mutableStateOf<List<DownloadEntity>>(emptyList()) }
    var activePrivateStartIndex by remember { mutableIntStateOf(0) }

    // Preserved Private Vault states (3-second pull-down + long-press hide)
    var isPullHolding by remember { mutableStateOf(false) }
    var pullHoldProgress by remember { mutableFloatStateOf(0f) }
    var isPrivateVaultOpen by remember { mutableStateOf(false) }
    var showVaultSetupDialog by remember { mutableStateOf(false) }
    var isChangingVaultPasswords by remember { mutableStateOf(false) }
    var showVaultUnlockDialog by remember { mutableStateOf(false) }
    var longPressSelectedItem by remember { mutableStateOf<DownloadEntity?>(null) }
    var pendingHideItem by remember { mutableStateOf<DownloadEntity?>(null) }
    var showHidePasswordPrompt by remember { mutableStateOf(false) }

    // Android 10+/11+ MediaStore system delete consent states
    var pendingHideConsent by remember { mutableStateOf<PendingHideDeleteConsent?>(null) }
    var pendingLeftoverScan by remember { mutableStateOf<LeftoverGalleryScanResult?>(null) }

    val listState = rememberLazyListState()

    val hideDeleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val pending = pendingHideConsent
        pendingHideConsent = null
        if (pending == null) return@rememberLauncherForActivityResult

        if (activityResult.resultCode == Activity.RESULT_OK) {
            viewModel.finalizeHideAfterDeleteConsent(
                download = pending.download,
                stagedVaultPath = pending.stagedVaultPath,
                pendingUris = pending.pendingUris,
                pendingDiskPaths = pending.pendingDiskPaths
            ) { ok ->
                Toast.makeText(
                    context,
                    context.getString(
                        if (ok) R.string.vault_hidden_success else R.string.vault_hide_delete_incomplete
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            viewModel.abortPendingVaultHide(pending.stagedVaultPath)
            Toast.makeText(
                context,
                context.getString(R.string.vault_hide_cancelled),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val leftoverCleanupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val scan = pendingLeftoverScan ?: return@rememberLauncherForActivityResult
        if (activityResult.resultCode == Activity.RESULT_OK) {
            pendingLeftoverScan = null
            viewModel.finalizeLeftoverGalleryCleanup(
                uris = scan.consentRequiredUris,
                diskPaths = scan.consentDiskPaths
            ) {
                Toast.makeText(
                    context,
                    context.getString(R.string.vault_leftover_cleaned),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Automatically purge any leftover public Gallery copies & migrate legacy vault files whenever vault opens
    LaunchedEffect(isPrivateVaultOpen, privateDownloads.size) {
        if (isPrivateVaultOpen && privateDownloads.isNotEmpty()) {
            viewModel.scanAndPurgeLeftoverGalleryCopies(privateDownloads) { scan ->
                if (scan.autoDeletedCount > 0) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.vault_leftover_cleaned),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                pendingLeftoverScan = if (scan.consentRequiredUris.isNotEmpty() && scan.intentSender != null) {
                    scan
                } else {
                    null
                }
            }
        } else if (!isPrivateVaultOpen) {
            pendingLeftoverScan = null
            activePrivatePlaylist = emptyList()
        }
    }

    var permissionSummary by remember { mutableStateOf(PermissionHelper.getPermissionStatus(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionSummary = PermissionHelper.getPermissionStatus(context)
        if (permissionSummary.allGranted) {
            Toast.makeText(context, "Storage & notification permissions granted", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPrivateVaultSession() {
        vaultSessionId++
        activeAudioPlayback = null
        activeVideoPlayback = null
        isPrivateVaultOpen = true
    }

    fun triggerVaultEntry() {
        if (!isVaultConfigured) {
            isChangingVaultPasswords = false
            showVaultSetupDialog = true
        } else {
            showVaultUnlockDialog = true
        }
    }

    fun startHideFlow(item: DownloadEntity) {
        longPressSelectedItem = null
        pendingHideItem = item
        if (!isVaultConfigured) {
            isChangingVaultPasswords = false
            showVaultSetupDialog = true
        } else {
            showHidePasswordPrompt = true
        }
    }

    fun executeHideToVault(item: DownloadEntity) {
        if (activeAudioPlayback?.id == item.id) activeAudioPlayback = null
        if (activeVideoPlayback?.id == item.id) activeVideoPlayback = null
        viewModel.hideToPrivateVault(item) { result ->
            when (result) {
                is VaultHideResult.Hidden -> {
                    Toast.makeText(
                        context,
                        context.getString(R.string.vault_hidden_success),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                is VaultHideResult.NeedsDeleteConsent -> {
                    pendingHideConsent = PendingHideDeleteConsent(
                        download = item,
                        stagedVaultPath = result.stagedVaultPath,
                        pendingUris = result.pendingUris,
                        pendingDiskPaths = result.pendingDiskPaths
                    )
                    runCatching {
                        hideDeleteConsentLauncher.launch(
                            IntentSenderRequest.Builder(result.intentSender).build()
                        )
                    }.onFailure {
                        pendingHideConsent = null
                        viewModel.abortPendingVaultHide(result.stagedVaultPath)
                        Toast.makeText(
                            context,
                            context.getString(R.string.vault_hide_delete_incomplete),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                is VaultHideResult.Failed -> {
                    Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun playMedia(item: DownloadEntity) {
        val isVideo = item.mediaType == "Video" || item.mimeType.startsWith("video/")
        if (isVideo) {
            activeAudioPlayback = null
            activeVideoPlayback = item
        } else {
            activeVideoPlayback = null
            activeAudioPlayback = item
        }
    }

    fun openExternal(item: DownloadEntity) {
        val opened = MediaMuxerHelper.openInExternalPlayerOrGallery(
            context = context,
            galleryUri = item.galleryUri,
            filePath = item.filePath,
            mimeType = item.mimeType
        )
        if (!opened) {
            Toast.makeText(context, "No external app found to open this file", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareItem(item: DownloadEntity) {
        val shared = MediaMuxerHelper.shareMediaFile(
            context = context,
            galleryUri = item.galleryUri,
            filePath = item.filePath,
            mimeType = item.mimeType,
            title = item.title
        )
        if (!shared) {
            Toast.makeText(context, "Unable to share this file", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isPullHolding) {
        if (isPullHolding) {
            val totalMs = 3000L
            val start = System.currentTimeMillis()
            while (isPullHolding) {
                val elapsed = System.currentTimeMillis() - start
                val frac = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                pullHoldProgress = frac
                if (frac >= 1f) {
                    isPullHolding = false
                    pullHoldProgress = 0f
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    triggerVaultEntry()
                    break
                }
                delay(32L)
            }
        } else {
            pullHoldProgress = 0f
        }
    }

    val activeStatuses = remember { setOf("QUEUED", "DOWNLOADING", "PAUSED", "MERGING") }
    val activeDownloadCount = remember(allDownloads) {
        allDownloads.count { it.status in activeStatuses }
    }

    val hasActiveFilterOrSearch = searchQuery.isNotBlank() ||
        statusFilter != FileStatusFilter.ALL ||
        sortMode != FileSortMode.NEWEST

    val filteredDownloads = remember(allDownloads, selectedCategory, searchQuery, sortMode, statusFilter) {
        val filtered = allDownloads.filter { item ->
            val isActive = item.status in activeStatuses
            val isCompleted = item.status == "COMPLETED"
            val isVideo = item.mediaType == "Video" || item.mimeType.startsWith("video/")
            val isShort = (item.isShort || VideoStreamExtractor.isShortUrl(item.sourceUrl)) && isVideo

            val matchesCategory = when (selectedCategory) {
                FileCategoryTab.ALL_FILES -> true
                FileCategoryTab.VIDEOS -> isVideo
                FileCategoryTab.DOWNLOADS -> isActive || isCompleted || item.status == "FAILED"
                FileCategoryTab.OTHERS -> !isVideo
            }

            val matchesStatus = when (statusFilter) {
                FileStatusFilter.ALL -> true
                FileStatusFilter.COMPLETED -> isCompleted
                FileStatusFilter.ACTIVE -> isActive
                FileStatusFilter.SHORTS -> isShort
            }

            val matchesSearch = if (searchQuery.isBlank()) {
                true
            } else {
                item.title.contains(searchQuery, ignoreCase = true) ||
                    item.formatLabel.contains(searchQuery, ignoreCase = true) ||
                    item.mimeType.contains(searchQuery, ignoreCase = true)
            }

            matchesCategory && matchesStatus && matchesSearch
        }

        val effectiveSize: (DownloadEntity) -> Long = { item ->
            val f = if (item.filePath.isNotBlank()) File(item.filePath) else null
            when {
                f != null && f.exists() && f.length() > 0L -> f.length()
                item.downloadedSize > 0L -> item.downloadedSize
                else -> item.totalSize
            }
        }

        when (sortMode) {
            FileSortMode.NEWEST -> filtered.sortedByDescending { it.timestamp }
            FileSortMode.OLDEST -> filtered.sortedBy { it.timestamp }
            FileSortMode.NAME_ASC -> filtered.sortedBy { it.title.lowercase() }
            FileSortMode.SIZE_DESC -> filtered.sortedByDescending { effectiveSize(it) }
            FileSortMode.SIZE_ASC -> filtered.sortedBy { effectiveSize(it) }
        }
    }

    val activeItems = remember(filteredDownloads) {
        filteredDownloads.filter { it.status in activeStatuses }
    }
    val finishedItems = remember(filteredDownloads) {
        filteredDownloads.filter { it.status !in activeStatuses }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("download_manager_screen")
    ) {
        ObsidianNeonWavesBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // 1. Top Brand Header matching app identity & reference ("Link to Video / Downloader" + Settings gear)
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
                                    append("Link to ")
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
                                    append("Video")
                                }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Downloader",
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
                            width = 1.25.dp,
                            brush = Brush.linearGradient(
                                listOf(Color(0xFF9E4BFF), Color(0xFF6A11FF))
                            ),
                            shape = CircleShape
                        )
                        .clickable { showOptionsDialog = true }
                        .testTag("file_settings_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "File options",
                        tint = velo.textPrimary,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            // 2. Futuristic Glassmorphism 4-Category Capsule Bar (All Files | Videos | Downloads | Others)
            FileCategoryCapsuleBar(
                selectedTab = selectedCategory,
                activeDownloadCount = activeDownloadCount,
                onSelectTab = { selectedCategory = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 3. Search Bar Capsule + Circular Filter/Sort Button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .shadow(
                            elevation = if (velo.isDark) 10.dp else 5.dp,
                            shape = RoundedCornerShape(25.dp),
                            ambientColor = NeonVioletBright.copy(alpha = 0.30f),
                            spotColor = NeonMagentaBright.copy(alpha = 0.25f)
                        )
                        .clip(RoundedCornerShape(25.dp))
                        .background(
                            if (velo.isDark) Color(0xFF140829).copy(alpha = 0.90f)
                            else velo.card.copy(alpha = 0.97f)
                        )
                        .border(
                            width = 1.25.dp,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color(0xFF9E4BFF).copy(alpha = 0.85f),
                                    Color(0xFFD96BFF).copy(alpha = 0.65f),
                                    Color(0xFF7B2CFF).copy(alpha = 0.85f)
                                )
                            ),
                            shape = RoundedCornerShape(25.dp)
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search files",
                            tint = velo.textPrimary.copy(alpha = 0.88f),
                            modifier = Modifier.size(22.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search files...",
                                    color = velo.textSecondary.copy(alpha = 0.85f),
                                    fontSize = 14.5.sp
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = velo.textPrimary,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(NeonMagentaBright),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("downloads_search_input")
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search",
                                    tint = velo.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Circular Neon Filter & Sort Button
                val isFilterModified = sortMode != FileSortMode.NEWEST || statusFilter != FileStatusFilter.ALL
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(50.dp)
                        .shadow(
                            elevation = if (isFilterModified) 14.dp else 8.dp,
                            shape = CircleShape,
                            ambientColor = (if (isFilterModified) NeonMagentaBright else NeonVioletBright).copy(alpha = 0.55f),
                            spotColor = (if (isFilterModified) NeonMagentaBright else NeonVioletBright).copy(alpha = 0.55f)
                        )
                        .clip(CircleShape)
                        .background(
                            if (velo.isDark) Color(0xFF1A0B33).copy(alpha = 0.90f)
                            else velo.card.copy(alpha = 0.97f)
                        )
                        .border(
                            width = if (isFilterModified) 1.6.dp else 1.25.dp,
                            brush = Brush.linearGradient(
                                if (isFilterModified) {
                                    listOf(NeonMagentaBright, Color(0xFFFF75FB), NeonVioletBright)
                                } else {
                                    listOf(Color(0xFFB35CFF), Color(0xFF7B2CFF))
                                }
                            ),
                            shape = CircleShape
                        )
                        .clickable { showFilterDialog = true }
                        .testTag("file_filter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FilterList,
                        contentDescription = "Sort and filter files",
                        tint = if (isFilterModified) NeonMagentaBright else velo.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 4. Separate Permission State Banner (never conflated with empty state!)
            if (!permissionSummary.allGranted) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("file_permission_banner"),
                    shape = RoundedCornerShape(18.dp),
                    color = velo.card.copy(alpha = 0.94f),
                    border = BorderStroke(
                        1.dp,
                        Brush.horizontalGradient(listOf(NeonMagentaBright.copy(alpha = 0.7f), velo.border))
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(velo.accentPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = velo.accentPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Storage & Notification Access",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = velo.textPrimary
                            )
                            Text(
                                text = "Allow permissions to save videos to Gallery & track progress.",
                                fontSize = 11.sp,
                                color = velo.textSecondary
                            )
                        }
                        VeloNeonButton(
                            text = "Allow",
                            onClick = {
                                val req = permissionSummary.missingPermissions.toTypedArray()
                                if (req.isNotEmpty()) {
                                    permissionLauncher.launch(req)
                                } else {
                                    PermissionHelper.openAppSettings(context)
                                }
                            },
                            minHeight = 42.dp,
                            fontSize = 12.5.sp,
                            horizontalPadding = 14.dp,
                            glowElevation = 8.dp,
                            modifier = Modifier.testTag("downloads_grant_permissions_button")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            // 5. Preserved 3-second pull-down Private Vault progress hint
            val remainingSeconds = ceil((1f - pullHoldProgress) * 3f).toInt().coerceIn(1, 3)
            PullDownVaultHintBanner(
                visible = isPullHolding,
                progress = pullHoldProgress,
                remainingSeconds = remainingSeconds
            )

            // 6. Main Content Area (STRICTLY MUTUALLY EXCLUSIVE: Loading OR Empty State OR Well-Spaced File Cards!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(filteredDownloads.isEmpty()) {
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            var anchorY = down.position.y
                            var pulling = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    isPullHolding = false
                                    break
                                }
                                val isAtTop = filteredDownloads.isEmpty() ||
                                    (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0)
                                if (!isAtTop && !pulling) {
                                    anchorY = change.position.y
                                    isPullHolding = false
                                    continue
                                }
                                val dy = change.position.y - anchorY
                                if (isAtTop && dy > 48f) {
                                    pulling = true
                                    isPullHolding = true
                                } else if (pulling && dy < 16f) {
                                    pulling = false
                                    isPullHolding = false
                                }
                            }
                        }
                    }
            ) {
                when {
                    // Loading state — separate from empty state so "No Files Found!" never flashes during Room init
                    !hasLoadedDownloads -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("file_loading_state"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = NeonMagentaBright,
                                    strokeWidth = 3.dp
                                )
                                Text(
                                    text = "Loading your files...",
                                    fontSize = 13.5.sp,
                                    color = velo.textSecondary
                                )
                            }
                        }
                    }

                    // Dynamic Empty State — shown ONLY when zero matching real files exist
                    filteredDownloads.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = bottomNavClearance),
                            contentAlignment = Alignment.Center
                        ) {
                            FileEmptyFolderState(
                                isFiltered = hasActiveFilterOrSearch && allDownloads.isNotEmpty(),
                                categoryLabel = selectedCategory.label,
                                onPrimaryAction = {
                                    if (hasActiveFilterOrSearch && allDownloads.isNotEmpty()) {
                                        searchQuery = ""
                                        sortMode = FileSortMode.NEWEST
                                        statusFilter = FileStatusFilter.ALL
                                    } else {
                                        showQuickDownloadDialog = true
                                    }
                                }
                            )
                        }
                    }

                    // Downloaded & Active File Cards — completely hides empty-state section!
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("file_list_column"),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 4.dp,
                                bottom = (if (activeAudioPlayback != null) 144.dp else 18.dp) + bottomNavClearance
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (activeItems.isNotEmpty()) {
                                items(activeItems, key = { "active_${it.id}" }) { download ->
                                    Box(modifier = Modifier.animateItem()) {
                                        ActiveDownloadCard(
                                            download = download,
                                            onPause = { viewModel.pauseDownload(download.id) },
                                            onResume = { viewModel.resumeDownload(download.id) },
                                            onCancel = { viewModel.cancelDownload(download.id) }
                                        )
                                    }
                                }
                            }

                            if (finishedItems.isNotEmpty()) {
                                items(finishedItems, key = { "done_${it.id}" }) { download ->
                                    Box(modifier = Modifier.animateItem()) {
                                        CompletedOrFailedDownloadCard(
                                            download = download,
                                            onPlay = { playMedia(download) },
                                            onLongPress = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                longPressSelectedItem = download
                                            },
                                            onHideToVault = { startHideFlow(download) },
                                            onSaveToGallery = {
                                                viewModel.exportDownloadToGallery(download) { ok ->
                                                    Toast.makeText(
                                                        context,
                                                        if (ok) "Saved to Gallery" else "Could not save file to Gallery",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            },
                                            onRename = { renameTarget = download },
                                            onShare = { shareItem(download) },
                                            onDurationResolved = { dur ->
                                                viewModel.updateDownloadDuration(download.id, dur)
                                            },
                                            onOpenInGallery = { openExternal(download) },
                                            onRetry = { viewModel.retryDownload(download.id) },
                                            onDelete = {
                                                if (activeAudioPlayback?.id == download.id) activeAudioPlayback = null
                                                if (activeVideoPlayback?.id == download.id) activeVideoPlayback = null
                                                viewModel.deleteDownload(download)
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

        // Floating Audio Player overlay (for audio files played from File tab)
        AnimatedVisibility(
            visible = activeAudioPlayback != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomNavClearance)
        ) {
            activeAudioPlayback?.let { audioItem ->
                FloatingAudioPlayer(
                    mediaItem = audioItem,
                    onClose = { activeAudioPlayback = null }
                )
            }
        }

        // Long-press quick actions dialog (with Private Vault hide)
        longPressSelectedItem?.let { target ->
            val canSaveToGallery = target.status == "COMPLETED" &&
                !MediaMuxerHelper.isSavedInPublicMediaStore(target.galleryUri)
            LongPressVideoOptionsDialog(
                download = target,
                showSaveToGallery = canSaveToGallery,
                onSaveToGallery = {
                    viewModel.exportDownloadToGallery(target) { ok ->
                        Toast.makeText(
                            context,
                            if (ok) "Saved to Gallery" else "Could not save file to Gallery",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onPlay = { playMedia(target) },
                onHideToVault = { startHideFlow(target) },
                onOpenInGallery = { openExternal(target) },
                onDelete = {
                    if (activeAudioPlayback?.id == target.id) activeAudioPlayback = null
                    if (activeVideoPlayback?.id == target.id) activeVideoPlayback = null
                    viewModel.deleteDownload(target)
                },
                onDismiss = { longPressSelectedItem = null }
            )
        }

        // Rename file dialog
        renameTarget?.let { target ->
            val isVideo = target.mediaType == "Video" || target.mimeType.startsWith("video/")
            val ext = target.filePath.substringAfterLast(".", "").lowercase()
                .takeIf { it.isNotBlank() && it.length <= 5 }
                ?: if (isVideo) "mp4" else "m4a"
            RenameFileDialog(
                currentTitle = target.title,
                extensionLabel = ext,
                onConfirm = { newName ->
                    renameTarget = null
                    viewModel.renameDownload(target, newName) { ok ->
                        Toast.makeText(
                            context,
                            if (ok) "Renamed to $newName.$ext" else "Could not rename file",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onDismiss = { renameTarget = null }
            )
        }

        // Sort & Filter dialog
        if (showFilterDialog) {
            FileFilterSortDialog(
                sortMode = sortMode,
                statusFilter = statusFilter,
                onSelectSort = { sortMode = it },
                onSelectStatus = { statusFilter = it },
                onReset = {
                    sortMode = FileSortMode.NEWEST
                    statusFilter = FileStatusFilter.ALL
                },
                onDismiss = { showFilterDialog = false }
            )
        }

        // Top-right Settings / File options dialog
        if (showOptionsDialog) {
            FileManagerOptionsDialog(
                totalFiles = allDownloads.size,
                hasFiles = allDownloads.isNotEmpty(),
                allPermissionsGranted = permissionSummary.allGranted,
                onOpenPrivateVault = { triggerVaultEntry() },
                onOpenPermissions = {
                    val req = permissionSummary.missingPermissions.toTypedArray()
                    if (req.isNotEmpty()) {
                        permissionLauncher.launch(req)
                    } else {
                        PermissionHelper.openAppSettings(context)
                    }
                },
                onClearAll = { showDeleteConfirm = true },
                onDismiss = { showOptionsDialog = false }
            )
        }

        // Quick Download link paste dialog launched from empty-state "Download Now" CTA
        if (showQuickDownloadDialog) {
            FileQuickDownloadDialog(
                onSubmitUrl = { normalizedUrl ->
                    viewModel.fetchVideoMetadata(normalizedUrl)
                },
                onDismiss = { showQuickDownloadDialog = false }
            )
        }

        // Preserved Private Vault dialogs & fullscreen view
        if (showVaultSetupDialog) {
            VaultPasswordSetupDialog(
                isChanging = isChangingVaultPasswords,
                pendingHideTitle = pendingHideItem?.title,
                onSave = { primary, backup ->
                    viewModel.setupVaultPasswords(primary, backup)
                    showVaultSetupDialog = false
                    val pending = pendingHideItem
                    pendingHideItem = null
                    if (pending != null) {
                        executeHideToVault(pending)
                    } else if (!isChangingVaultPasswords) {
                        openPrivateVaultSession()
                    } else {
                        Toast.makeText(context, "Vault passwords updated", Toast.LENGTH_SHORT).show()
                    }
                    isChangingVaultPasswords = false
                },
                onDismiss = {
                    showVaultSetupDialog = false
                    isChangingVaultPasswords = false
                    pendingHideItem = null
                }
            )
        }

        if (showVaultUnlockDialog) {
            VaultUnlockDialog(
                title = "Unlock Private Vault",
                subtitle = "Enter your Primary Password to view your hidden videos & Shorts.",
                confirmLabel = "Unlock",
                verifyPrimary = { pwd -> viewModel.verifyVaultPrimaryPassword(pwd) },
                onResetWithBackup = { backup, newPrimary ->
                    viewModel.resetVaultPasswordWithBackup(backup, newPrimary)
                },
                onSuccess = {
                    showVaultUnlockDialog = false
                    openPrivateVaultSession()
                },
                onDismiss = { showVaultUnlockDialog = false }
            )
        }

        if (showHidePasswordPrompt && pendingHideItem != null) {
            val target = pendingHideItem!!
            VaultUnlockDialog(
                title = "Confirm Password to Hide",
                subtitle = "Enter your Private Vault password to hide \"${target.title}\".",
                confirmLabel = "Confirm & Hide",
                verifyPrimary = { pwd -> viewModel.verifyVaultPrimaryPassword(pwd) },
                onResetWithBackup = { backup, newPrimary ->
                    viewModel.resetVaultPasswordWithBackup(backup, newPrimary)
                },
                onSuccess = {
                    showHidePasswordPrompt = false
                    pendingHideItem = null
                    executeHideToVault(target)
                },
                onDismiss = {
                    showHidePasswordPrompt = false
                    pendingHideItem = null
                }
            )
        }

        if (isPrivateVaultOpen) {
            PrivateVaultScreen(
                privateDownloads = privateDownloads,
                leftoverGalleryCount = pendingLeftoverScan?.consentRequiredUris?.size ?: 0,
                onRemoveLeftoverGalleryCopies = {
                    val sender = pendingLeftoverScan?.intentSender
                    if (sender != null) {
                        runCatching {
                            leftoverCleanupLauncher.launch(
                                IntentSenderRequest.Builder(sender).build()
                            )
                        }
                    }
                },
                onPlayVideo = { hiddenItem, visibleList ->
                    val list = visibleList.ifEmpty { listOf(hiddenItem) }
                    val idx = list.indexOfFirst { it.id == hiddenItem.id }.coerceAtLeast(0)
                    // Bump session ID on every play tap so sound is ALWAYS reset to OFF!
                    vaultSessionId++
                    activePrivatePlaylist = list
                    activePrivateStartIndex = idx
                },
                onUnhideVideo = { hiddenItem ->
                    if (activePrivatePlaylist.any { it.id == hiddenItem.id }) {
                        activePrivatePlaylist = emptyList()
                    }
                    viewModel.unhideFromPrivateVault(hiddenItem) { ok ->
                        Toast.makeText(
                            context,
                            if (ok) "Restored to Gallery & File tab" else "Failed to restore file",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onDeleteVideo = { hiddenItem ->
                    if (activePrivatePlaylist.any { it.id == hiddenItem.id }) {
                        activePrivatePlaylist = emptyList()
                    }
                    viewModel.deleteDownload(hiddenItem)
                },
                onChangePasswords = {
                    isChangingVaultPasswords = true
                    showVaultSetupDialog = true
                },
                onLockAndExit = {
                    activePrivatePlaylist = emptyList()
                    isPrivateVaultOpen = false
                }
            )
        }

        if (isPrivateVaultOpen && activePrivatePlaylist.isNotEmpty()) {
            PrivateMxVideoPlayerDialog(
                playlist = activePrivatePlaylist,
                initialIndex = activePrivateStartIndex,
                vaultSessionId = vaultSessionId,
                onDismiss = { activePrivatePlaylist = emptyList() }
            )
        }

        activeVideoPlayback?.let { videoItem ->
            InAppVideoPlayerDialog(
                mediaItem = videoItem,
                onOpenInGallery = { openExternal(videoItem) },
                onDismiss = { activeVideoPlayback = null }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = velo.surface,
                title = { Text("Clear All Downloads", fontWeight = FontWeight.Bold, color = velo.textPrimary) },
                text = {
                    Text(
                        "Are you sure you want to remove all downloads and saved media files?",
                        color = velo.textSecondary
                    )
                },
                confirmButton = {
                    VeloNeonButton(
                        text = "Delete All",
                        icon = Icons.Rounded.DeleteSweep,
                        isDanger = true,
                        minHeight = 48.dp,
                        fontSize = 13.sp,
                        horizontalPadding = 16.dp,
                        glowElevation = 10.dp,
                        onClick = {
                            activeAudioPlayback = null
                            activeVideoPlayback = null
                            viewModel.clearAllDownloads()
                            showDeleteConfirm = false
                            Toast.makeText(context, "All downloads cleared", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("downloads_confirm_clear_all")
                    )
                },
                dismissButton = {
                    VeloNeonSecondaryButton(
                        text = "Cancel",
                        tint = velo.textSecondary,
                        minHeight = 48.dp,
                        fontSize = 13.sp,
                        horizontalPadding = 16.dp,
                        onClick = { showDeleteConfirm = false }
                    )
                }
            )
        }
    }
}
