package com.cloudora.feature.gallery

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.cloudora.core.theme.BrandBlue
import com.cloudora.core.theme.DangerRed
import com.cloudora.core.theme.SuccessGreen
import com.cloudora.core.theme.WarningAmber
import com.cloudora.core.utils.DateTimeUtils
import com.cloudora.core.utils.FileSizeFormatter
import com.cloudora.domain.model.BackupStatus
import com.cloudora.domain.model.MediaItem
import com.cloudora.domain.model.MediaType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val sheetState = rememberModalBottomSheetState()
    val snackbarHostState = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    var showDetailsSheet by remember { mutableStateOf(false) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showBatchCloudDeleteDialog by remember { mutableStateOf(false) }
    var showAccountMenuDialog by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<MediaItem?>(null) }
    var itemToDeleteCloudOnly by remember { mutableStateOf<MediaItem?>(null) }
    var deleteFromCloudCheckbox by remember { mutableStateOf(true) }

    val selectedItems = remember(uiState.allMedia, uiState.selectedItemIds) {
        uiState.allMedia.filter { uiState.selectedItemIds.contains(it.mediaId) }
    }
    val selectedSizeBytes = remember(selectedItems) {
        selectedItems.sumOf { it.fileSize }
    }
    val hasBackedUpSelected = remember(selectedItems) {
        selectedItems.any { it.backupStatus == BackupStatus.BACKED_UP && !it.driveFileId.isNullOrBlank() }
    }
    val allVisibleItems = remember(uiState.filteredGroups) {
        uiState.filteredGroups.flatMap { it.items }
    }
    val isAllSelected = remember(allVisibleItems, uiState.selectedItemIds) {
        allVisibleItems.isNotEmpty() && uiState.selectedItemIds.size >= allVisibleItems.size
    }

    // Intercept back button when fullscreen media viewer is active so it closes the viewer,
    // rather than navigating away from the gallery and losing scroll position.
    BackHandler(enabled = uiState.selectedMediaItem != null || uiState.isSelectionMode) {
        when {
            showDetailsSheet -> showDetailsSheet = false
            uiState.selectedMediaItem != null -> viewModel.selectMedia(null)
            uiState.isSelectionMode -> viewModel.clearSelection()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    // Determine grid columns based on zoom level
    val gridColumns = when (uiState.zoomLevel) {
        GalleryZoomLevel.YEARS -> 5
        GalleryZoomLevel.MONTHS -> 4
        GalleryZoomLevel.DAYS -> 3
        GalleryZoomLevel.ALL_PHOTOS -> 3
    }

    // Date tooltip for fast scrubber
    val firstVisibleGroupTitle by remember {
        derivedStateOf {
            val firstIndex = gridState.firstVisibleItemIndex
            uiState.filteredGroups.firstOrNull()?.title ?: ""
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // 1. Google Photos Style Floating Search Header
            GooglePhotosHeader(
                searchQuery = uiState.searchQuery,
                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                primaryAccountEmail = uiState.primaryAccount?.email,
                onAccountClick = { showAccountMenuDialog = true },
                onCastClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/*"
                        putExtra(Intent.EXTRA_TEXT, "Cast via Cloudora")
                    }
                    try {
                        context.startActivity(Intent.createChooser(intent, "Cast media to device"))
                    } catch (e: Exception) {
                        viewModel.clearStatusMessage()
                    }
                }
            )

            // 2. Status & Storage Micro-Banner (cloud_done, auto_awesome, more_vert)
            StatusMicroBanner(
                isBackingUp = uiState.isBackingUp,
                isScanning = uiState.isScanning,
                showMemories = uiState.showMemories,
                onToggleMemories = { viewModel.toggleShowMemories() },
                onScanClick = { viewModel.scanDevicePhotos() },
                availableAccounts = uiState.availableAccounts,
                selectedAccount = uiState.selectedAccountEmail,
                onSelectAccount = { viewModel.setAccountFilter(it) },
                sortOrder = uiState.sortOrder,
                onSortChange = { viewModel.setSortOrder(it) },
                currentFilter = uiState.selectedFilter,
                onSelectFilter = { viewModel.setFilter(it) }
            )

            // 3. Memories Stories Carousel (Horizontal Cards with Vibrant Gradients)
            AnimatedVisibility(
                visible = uiState.showMemories && uiState.memories.isNotEmpty(),
                enter = fadeIn() + slideInVertically(),
                exit = fadeOut() + slideOutVertically()
            ) {
                MemoriesCarousel(
                    memories = uiState.memories,
                    onStoryClick = { story ->
                        viewModel.selectMedia(story.previewItem)
                    }
                )
            }

            // 4. Zoom View Segment Control (Years / Months / Days / All photos)
            ZoomSegmentControl(
                currentZoom = uiState.zoomLevel,
                onZoomSelect = { viewModel.setZoomLevel(it) }
            )

            // 5. Timeline Media Grid or Empty State
            if (uiState.filteredGroups.isEmpty()) {
                EmptyGalleryView(
                    hasSearch = uiState.searchQuery.isNotBlank() || uiState.selectedAccountEmail != null,
                    onScan = { viewModel.scanDevicePhotos() }
                )
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    uiState.filteredGroups.forEach { group ->
                        // Sticky / Timeline Header
                        item(
                            span = { GridItemSpan(gridColumns) },
                            key = "group_hdr_${group.title}_${group.subtitle}"
                        ) {
                            TimelineDateHeader(
                                title = group.title,
                                subtitle = group.location,
                                isSelectionMode = uiState.isSelectionMode,
                                onSelectGroup = {
                                    val groupIds = group.items.map { it.mediaId }
                                    val allInGroupSelected = groupIds.all { uiState.selectedItemIds.contains(it) }
                                    if (allInGroupSelected) {
                                        groupIds.forEach { viewModel.toggleItemSelection(it) }
                                    } else {
                                        groupIds.forEach { id ->
                                            if (!uiState.selectedItemIds.contains(id)) {
                                                viewModel.toggleItemSelection(id)
                                            }
                                        }
                                    }
                                }
                            )
                        }

                        // Grid Items (with 2-col hero span in ALL_PHOTOS mode)
                        itemsIndexed(
                            items = group.items,
                            key = { _, item -> item.mediaId },
                            contentType = { _, item -> item.mediaType },
                            span = { index, _ ->
                                if (uiState.zoomLevel == GalleryZoomLevel.ALL_PHOTOS && index % 7 == 0 && group.items.size > 2) {
                                    GridItemSpan(2)
                                } else {
                                    GridItemSpan(1)
                                }
                            }
                        ) { index, item ->
                            val isSelected = uiState.selectedItemIds.contains(item.mediaId)
                            val isHero = uiState.zoomLevel == GalleryZoomLevel.ALL_PHOTOS && index % 7 == 0 && group.items.size > 2

                            GooglePhotosGridItem(
                                item = item,
                                isSelectionMode = uiState.isSelectionMode,
                                isSelected = isSelected,
                                isHero = isHero,
                                onClick = {
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleItemSelection(item.mediaId)
                                    } else {
                                        viewModel.selectMedia(item)
                                    }
                                },
                                onLongClick = {
                                    viewModel.toggleItemSelection(item.mediaId)
                                },
                                onSelectClick = {
                                    viewModel.toggleItemSelection(item.mediaId)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 6. Speed-dial fast scroll scrubber handle on the right edge
        if (uiState.filteredGroups.isNotEmpty() && firstVisibleGroupTitle.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = firstVisibleGroupTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(48.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    )
                }
            }
        }

        // 7. Floating Selection Drawer (#selection-bar)
        AnimatedVisibility(
            visible = uiState.isSelectionMode,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            FloatingSelectionDrawer(
                selectedCount = uiState.selectedItemIds.size,
                selectedSizeBytes = selectedSizeBytes,
                hasBackedUpItems = hasBackedUpSelected,
                isAllSelected = isAllSelected,
                onClose = { viewModel.clearSelection() },
                onSelectAllToggle = {
                    if (isAllSelected) {
                        viewModel.clearSelection()
                    } else {
                        viewModel.selectAllVisible()
                    }
                },
                onShare = { shareMediaItems(context, selectedItems) },
                onBackup = { viewModel.batchBackupSelected() },
                onDeleteCloudOnly = { showBatchCloudDeleteDialog = true },
                onDeleteEverywhere = { showBatchDeleteDialog = true }
            )
        }

        // Floating Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 80.dp)
        )

        // Fullscreen Interactive Media Viewer (Photos + Videos with Playback)
        uiState.selectedMediaItem?.let { item ->
            MediaViewer(
                item = item,
                onClose = { viewModel.selectMedia(null) },
                onShare = { shareMediaItems(context, listOf(item)) },
                onBackup = { viewModel.triggerBackup(item) },
                onDeleteCloudOnly = { itemToDeleteCloudOnly = item },
                onDeleteDeviceOnly = {
                    viewModel.deleteMediaItem(item, deleteFromCloud = false)
                },
                onDeleteEverywhere = {
                    viewModel.deleteMediaItem(item, deleteFromCloud = true)
                },
                onShowDetails = { showDetailsSheet = true }
            )
        }
    }

    // Account Switcher / Details Dialog
    if (showAccountMenuDialog) {
        AlertDialog(
            onDismissRequest = { showAccountMenuDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GooglePhotosLogo(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Cloudora Account")
                }
            },
            text = {
                Column {
                    Text(
                        text = "Signed in as: ${uiState.primaryAccount?.email ?: "No primary account linked"}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Filtered Google Drive Account:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    DropdownMenuItem(
                        text = { Text("Show All Accounts (${uiState.allMedia.size} items)") },
                        onClick = {
                            viewModel.setAccountFilter(null)
                            showAccountMenuDialog = false
                        }
                    )
                    uiState.availableAccounts.forEach { email ->
                        DropdownMenuItem(
                            text = { Text(email) },
                            onClick = {
                                viewModel.setAccountFilter(email)
                                showAccountMenuDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccountMenuDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    // Single Item Details Bottom Sheet
    if (showDetailsSheet && uiState.selectedMediaItem != null) {
        val item = uiState.selectedMediaItem!!
        ModalBottomSheet(
            onDismissRequest = { showDetailsSheet = false },
            sheetState = sheetState
        ) {
            MediaDetailsSheet(
                item = item,
                onBackupClick = { viewModel.triggerBackup(item) },
                onDeleteCloudClick = {
                    itemToDeleteCloudOnly = item
                    showDetailsSheet = false
                },
                onDeleteClick = {
                    itemToDelete = item
                    showDetailsSheet = false
                },
                onDismiss = { showDetailsSheet = false }
            )
        }
    }

    // Delete Cloud Backup Only Confirmation Dialog
    itemToDeleteCloudOnly?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDeleteCloudOnly = null },
            title = { Text("Delete Cloud Backup Only?") },
            text = {
                Text(
                    "This will delete the uploaded backup of ${item.fileName} from Google Drive (${item.driveAccountEmail?.substringBefore("@") ?: "Cloud"}), freeing up your cloud storage.\n\nThe original file on this device will NOT be deleted."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCloudBackupOnly(item)
                        itemToDeleteCloudOnly = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarningAmber)
                ) {
                    Text("Delete from Cloud")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDeleteCloudOnly = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Single Item Delete Confirmation Dialog
    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("Delete Media") },
            text = {
                Column {
                    Text("Are you sure you want to delete ${item.fileName}?")
                    if (item.backupStatus == BackupStatus.BACKED_UP && !item.driveFileId.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(
                                checked = deleteFromCloudCheckbox,
                                onCheckedChange = { deleteFromCloudCheckbox = it }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Also delete from Google Drive (${item.driveAccountEmail?.substringBefore("@") ?: "Cloud"})",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteMediaItem(item, deleteFromCloud = deleteFromCloudCheckbox)
                        itemToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Cloud Delete Confirmation Dialog
    if (showBatchCloudDeleteDialog) {
        val backedUpCount = selectedItems.count { it.backupStatus == BackupStatus.BACKED_UP && !it.driveFileId.isNullOrBlank() }
        AlertDialog(
            onDismissRequest = { showBatchCloudDeleteDialog = false },
            title = { Text("Delete Cloud Backups Only?") },
            text = {
                Text("This will remove the backed up copies of $backedUpCount selected items from your Google Drive accounts, freeing up cloud space.\n\nYour local files on this phone will NOT be deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.batchDeleteCloudBackupOnly()
                        showBatchCloudDeleteDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarningAmber)
                ) {
                    Text("Delete from Cloud")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchCloudDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Batch Delete Dialog with options
    if (showBatchDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("Delete ${selectedItems.size} Selected Items") },
            text = {
                Column {
                    Text("Choose how you want to delete the selected items:")
                    Spacer(modifier = Modifier.height(16.dp))

                    if (hasBackedUpSelected) {
                        OutlinedButton(
                            onClick = {
                                viewModel.batchDeleteCloudBackupOnly()
                                showBatchDeleteDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudOff, contentDescription = null, tint = WarningAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete from Cloud Only (Keep on phone)")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    OutlinedButton(
                        onClick = {
                            viewModel.batchDeleteSelected(deleteFromCloud = false)
                            showBatchDeleteDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = DangerRed)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete from Device Only")
                    }

                    if (hasBackedUpSelected) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                viewModel.batchDeleteSelected(deleteFromCloud = true)
                                showBatchDeleteDialog = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete Everywhere (Phone & Cloud)")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// -----------------------------------------------------------------------------
// 1. Google Photos Style Floating Search Header
// -----------------------------------------------------------------------------
@Composable
private fun GooglePhotosHeader(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    primaryAccountEmail: String?,
    onAccountClick: () -> Unit,
    onCastClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shadowElevation = 2.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Multi-color Pinwheel + Title / Search
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                GooglePhotosLogo(modifier = Modifier.size(26.dp))
                Spacer(modifier = Modifier.width(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = {
                        Text(
                            text = "Search in photos...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Right: Cast + Avatar
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCastClick, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Cast,
                        contentDescription = "Cast",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                val initial = primaryAccountEmail?.firstOrNull()?.uppercaseChar()?.toString() ?: "C"
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(BrandBlue)
                        .clickable(onClick = onAccountClick),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initial,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Google Photos Logo Pinwheel Composable
// -----------------------------------------------------------------------------
@Composable
fun GooglePhotosLogo(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val radius = w * 0.22f
            // 4 colored petals
            drawCircle(Color(0xFFEA4335), radius = radius, center = Offset(w * 0.5f, h * 0.32f))
            drawCircle(Color(0xFFFBBC05), radius = radius, center = Offset(w * 0.68f, h * 0.5f))
            drawCircle(Color(0xFF34A853), radius = radius, center = Offset(w * 0.5f, h * 0.68f))
            drawCircle(Color(0xFF4285F4), radius = radius, center = Offset(w * 0.32f, h * 0.5f))
        }
    }
}

// -----------------------------------------------------------------------------
// 2. Status & Storage Micro-Banner (cloud_done, auto_awesome, more_vert)
// -----------------------------------------------------------------------------
@Composable
private fun StatusMicroBanner(
    isBackingUp: Boolean,
    isScanning: Boolean,
    showMemories: Boolean,
    onToggleMemories: () -> Unit,
    onScanClick: () -> Unit,
    availableAccounts: List<String>,
    selectedAccount: String?,
    onSelectAccount: (String?) -> Unit,
    sortOrder: GallerySortOrder,
    onSortChange: (GallerySortOrder) -> Unit,
    currentFilter: GalleryFilter,
    onSelectFilter: (GalleryFilter) -> Unit
) {
    var moreMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left Pill: Backup Status
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.08f)),
            modifier = Modifier.clickable(onClick = onScanClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isBackingUp || isScanning) {
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = "Syncing",
                        tint = BrandBlue,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isScanning) "Scanning media..." else "Backing up...",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.CloudDone,
                        contentDescription = "Backup complete",
                        tint = BrandBlue,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Backup complete",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Right Action Buttons (auto_awesome & more_vert)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleMemories, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Toggle Memories",
                    tint = if (showMemories) BrandBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box {
                IconButton(onClick = { moreMenuExpanded = true }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More Options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                DropdownMenu(
                    expanded = moreMenuExpanded,
                    onDismissRequest = { moreMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Scan Device Photos & Videos") },
                        leadingIcon = { Icon(Icons.Default.Sync, contentDescription = null) },
                        onClick = {
                            onScanClick()
                            moreMenuExpanded = false
                        }
                    )
                    androidx.compose.material3.HorizontalDivider()

                    // Media Filters
                    DropdownMenuItem(
                        text = { Text("Filter: All Media") },
                        onClick = { onSelectFilter(GalleryFilter.ALL); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Filter: Photos Only") },
                        onClick = { onSelectFilter(GalleryFilter.PHOTOS); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Filter: Videos Only") },
                        onClick = { onSelectFilter(GalleryFilter.VIDEOS); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Filter: Cloud Synced Only") },
                        onClick = { onSelectFilter(GalleryFilter.BACKED_UP); moreMenuExpanded = false }
                    )
                    androidx.compose.material3.HorizontalDivider()

                    // Sort
                    DropdownMenuItem(
                        text = { Text("Sort: Newest first") },
                        onClick = { onSortChange(GallerySortOrder.NEWEST_FIRST); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Sort: Oldest first") },
                        onClick = { onSortChange(GallerySortOrder.OLDEST_FIRST); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Sort: Largest first") },
                        onClick = { onSortChange(GallerySortOrder.LARGEST_FIRST); moreMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Sort: Name (A-Z)") },
                        onClick = { onSortChange(GallerySortOrder.NAME_A_TO_Z); moreMenuExpanded = false }
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 3. Memories Stories Carousel (Horizontal Cards with Gradient Borders)
// -----------------------------------------------------------------------------
@Composable
private fun MemoriesCarousel(
    memories: List<StoryMemory>,
    onStoryClick: (StoryMemory) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(memories, key = { it.id }) { story ->
            val gradientBrush = remember(story.gradientColors) {
                Brush.linearGradient(
                    colors = story.gradientColors.map { Color(it) }
                )
            }

            Box(
                modifier = Modifier
                    .width(112.dp)
                    .height(160.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(gradientBrush)
                    .padding(2.5.dp)
                    .clickable { onStoryClick(story) }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(21.5.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    val preview = story.previewItem
                    val context = LocalContext.current
                    val imageRequest = remember(preview.localMediaUri, preview.thumbnailUri) {
                        coil.request.ImageRequest.Builder(context)
                            .data(preview.localMediaUri ?: preview.thumbnailUri)
                            .crossfade(true)
                            .size(300, 420)
                            .build()
                    }

                    AsyncImage(
                        model = imageRequest,
                        contentDescription = story.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Dark gradient overlay
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.15f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.85f)
                                    )
                                )
                            )
                    )

                    // Story tag (top-left)
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.45f),
                        modifier = Modifier
                            .padding(8.dp)
                            .align(Alignment.TopStart)
                    ) {
                        Text(
                            text = story.tag.uppercase(),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }

                    // Story title (bottom-left)
                    Text(
                        text = story.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        modifier = Modifier
                            .padding(8.dp)
                            .align(Alignment.BottomStart)
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 4. Zoom View Segment Control (Years / Months / Days / All photos)
// -----------------------------------------------------------------------------
@Composable
private fun ZoomSegmentControl(
    currentZoom: GalleryZoomLevel,
    onZoomSelect: (GalleryZoomLevel) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            shadowElevation = 1.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.1f))
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ZoomPill(
                    title = "Years",
                    isSelected = currentZoom == GalleryZoomLevel.YEARS,
                    onClick = { onZoomSelect(GalleryZoomLevel.YEARS) }
                )
                ZoomPill(
                    title = "Months",
                    isSelected = currentZoom == GalleryZoomLevel.MONTHS,
                    onClick = { onZoomSelect(GalleryZoomLevel.MONTHS) }
                )
                ZoomPill(
                    title = "Days",
                    isSelected = currentZoom == GalleryZoomLevel.DAYS,
                    onClick = { onZoomSelect(GalleryZoomLevel.DAYS) }
                )
                ZoomPill(
                    title = "All photos",
                    isSelected = currentZoom == GalleryZoomLevel.ALL_PHOTOS,
                    onClick = { onZoomSelect(GalleryZoomLevel.ALL_PHOTOS) }
                )
            }
        }
    }
}

@Composable
private fun ZoomPill(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (isSelected) 1.5.dp else 0.dp,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) BrandBlue else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

// -----------------------------------------------------------------------------
// Timeline Date Header
// -----------------------------------------------------------------------------
@Composable
private fun TimelineDateHeader(
    title: String,
    subtitle: String,
    isSelectionMode: Boolean,
    onSelectGroup: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = "Select",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = BrandBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onSelectGroup)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

// -----------------------------------------------------------------------------
// Google Photos Staggered / Mosaic Grid Item
// -----------------------------------------------------------------------------
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GooglePhotosGridItem(
    item: MediaItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isHero: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelectClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(if (isHero) 1.4f else 1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) {
                    Modifier.border(3.dp, BrandBlue, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        if (!item.localMediaUri.isNullOrBlank() || !item.thumbnailUri.isNullOrBlank()) {
            val context = LocalContext.current
            val imageRequest = remember(item.localMediaUri, item.thumbnailUri) {
                coil.request.ImageRequest.Builder(context)
                    .data(item.localMediaUri ?: item.thumbnailUri)
                    .crossfade(true)
                    .size(if (isHero) 600 else 300, if (isHero) 600 else 300)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = item.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (item.mediaType == MediaType.VIDEO) Icons.Default.Videocam else Icons.Default.PhotoCamera,
                    contentDescription = null,
                    tint = BrandBlue.copy(alpha = 0.5f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // Top-left Google Photos Selection Circle (visible in selection mode or clickable)
        if (isSelectionMode || isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) BrandBlue else Color.Black.copy(alpha = 0.45f))
                    .border(1.5.dp, Color.White, CircleShape)
                    .clickable(onClick = onSelectClick),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // Video Indicator (top-right)
        if (item.mediaType == MediaType.VIDEO) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = Color.Black.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        // Bottom status badges: Backed-up checkmark & account tag
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!item.driveAccountEmail.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Text(
                        text = item.driveAccountEmail.substringBefore("@"),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }

            if (item.backupStatus == BackupStatus.BACKED_UP) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(SuccessGreen),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Backed up",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 7. Floating Selection Drawer (#selection-bar)
// -----------------------------------------------------------------------------
@Composable
private fun FloatingSelectionDrawer(
    selectedCount: Int,
    selectedSizeBytes: Long,
    hasBackedUpItems: Boolean,
    isAllSelected: Boolean,
    onClose: () -> Unit,
    onSelectAllToggle: () -> Unit,
    onShare: () -> Unit,
    onBackup: () -> Unit,
    onDeleteCloudOnly: () -> Unit,
    onDeleteEverywhere: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color(0xFF1E1F23),
        shadowElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Close + Count
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel selection",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(
                        text = "$selectedCount selected",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    if (selectedSizeBytes > 0) {
                        Text(
                            text = FileSizeFormatter.format(selectedSizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            // Right: Actions
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onSelectAllToggle, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.SelectAll,
                        contentDescription = if (isAllSelected) "Deselect all" else "Select all",
                        tint = if (isAllSelected) BrandBlue else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onBackup, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.CloudUpload,
                        contentDescription = "Backup",
                        tint = BrandBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (hasBackedUpItems) {
                    IconButton(onClick = onDeleteCloudOnly, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = "Delete from Cloud Only",
                            tint = WarningAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(onClick = onDeleteEverywhere, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = DangerRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Empty Gallery View
// -----------------------------------------------------------------------------
@Composable
private fun EmptyGalleryView(
    hasSearch: Boolean,
    onScan: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(BrandBlue.copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hasSearch) Icons.Default.Search else Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(40.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (hasSearch) "No Matching Media Found" else "No Media Found Yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (hasSearch) {
                    "Try adjusting your filters, sort order, or search query."
                } else {
                    "Scan your camera roll to discover photos and videos ready to be unified in the cloud."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Button(onClick = onScan, shape = RoundedCornerShape(12.dp)) {
                Icon(imageVector = Icons.Default.Sync, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Scan Device Media")
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Media Details Bottom Sheet
// -----------------------------------------------------------------------------
@Composable
private fun MediaDetailsSheet(
    item: MediaItem,
    onBackupClick: () -> Unit,
    onDeleteCloudClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .padding(bottom = 32.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = DateTimeUtils.formatFullDate(item.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (item.backupStatus == BackupStatus.BACKED_UP) SuccessGreen.copy(alpha = 0.15f) else WarningAmber.copy(alpha = 0.15f)
            ) {
                Text(
                    text = if (item.backupStatus == BackupStatus.BACKED_UP) "Cloud Verified" else "Device Only",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (item.backupStatus == BackupStatus.BACKED_UP) SuccessGreen else WarningAmber,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Metadata Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                DetailRow(label = "File Size", value = FileSizeFormatter.format(item.fileSize))
                DetailRow(label = "Format", value = item.mimeType)
                if (!item.driveAccountEmail.isNullOrBlank()) {
                    DetailRow(label = "Google Drive Account", value = item.driveAccountEmail)
                }
                if (!item.driveFileId.isNullOrBlank()) {
                    DetailRow(label = "Drive File ID", value = item.driveFileId.take(16) + "...")
                }
                if (!item.sha256Checksum.isNullOrBlank()) {
                    DetailRow(label = "SHA-256 Checksum", value = item.sha256Checksum.take(16) + "...")
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Actions
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (item.backupStatus != BackupStatus.BACKED_UP) {
                Button(
                    onClick = {
                        onBackupClick()
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Backup to Cloud")
                }
            } else {
                OutlinedButton(
                    onClick = {
                        onDeleteCloudClick()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = WarningAmber)
                ) {
                    Icon(imageVector = Icons.Default.CloudOff, contentDescription = null, tint = WarningAmber)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete Cloud Backup Only (Keep on phone)", color = WarningAmber)
                }
            }

            OutlinedButton(
                onClick = {
                    onDeleteClick()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed)
            ) {
                Icon(imageVector = Icons.Default.Delete, contentDescription = null, tint = DangerRed)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete Media", color = DangerRed)
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Share Helper
// -----------------------------------------------------------------------------
private fun shareMediaItems(context: Context, items: List<MediaItem>) {
    if (items.isEmpty()) return
    try {
        val uris = ArrayList<Uri>()
        for (item in items) {
            val uriStr = item.localMediaUri
            if (!uriStr.isNullOrBlank()) {
                uris.add(Uri.parse(uriStr))
            }
        }
        if (uris.isEmpty()) return

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                val mime = items.first().mimeType.ifBlank {
                    if (items.first().mediaType == MediaType.VIDEO) "video/*" else "image/*"
                }
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Share media via"))
    } catch (e: Exception) {
        android.util.Log.e("GalleryScreen", "Failed to share media: ${e.message}", e)
    }
}

// -----------------------------------------------------------------------------
// Video Player Composable
// -----------------------------------------------------------------------------
@Composable
private fun VideoPlayer(
    uriString: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isError by remember { mutableStateOf(false) }

    if (isError) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayCircle,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Unable to play video in embedded player",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(uriString), "video/*")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Play Video With"))
                        } catch (e: Exception) {
                            android.util.Log.e("VideoPlayer", "Cannot start external player: ${e.message}")
                        }
                    }
                ) {
                    Icon(imageVector = Icons.Default.OpenInNew, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open with External Player")
                }
            }
        }
    } else {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    val mediaController = MediaController(ctx)
                    mediaController.setAnchorView(this)
                    setMediaController(mediaController)
                    setOnPreparedListener { mp ->
                        mp.isLooping = true
                        start()
                    }
                    setOnErrorListener { _, what, extra ->
                        android.util.Log.e("VideoPlayer", "VideoView error: what=$what extra=$extra")
                        isError = true
                        true
                    }
                    setVideoURI(Uri.parse(uriString))
                }
            },
            modifier = modifier.fillMaxSize()
        )
    }
}

// -----------------------------------------------------------------------------
// Fullscreen Media Viewer
// -----------------------------------------------------------------------------
@Composable
private fun MediaViewer(
    item: MediaItem,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onBackup: () -> Unit,
    onDeleteCloudOnly: () -> Unit,
    onDeleteDeviceOnly: () -> Unit,
    onDeleteEverywhere: () -> Unit,
    onShowDetails: () -> Unit
) {
    val context = LocalContext.current
    var showDeleteChoicesDialog by remember { mutableStateOf(false) }
    var showCloudDeleteConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Center Content: Video or Image
        if (item.mediaType == MediaType.VIDEO && !item.localMediaUri.isNullOrBlank()) {
            VideoPlayer(
                uriString = item.localMediaUri,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AsyncImage(
                model = item.localMediaUri ?: item.thumbnailUri,
                contentDescription = item.fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 8.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1
                    )
                    Text(
                        text = DateTimeUtils.formatFullDate(item.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.mediaType == MediaType.VIDEO && !item.localMediaUri.isNullOrBlank()) {
                    IconButton(
                        onClick = {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(item.localMediaUri), "video/*")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Play with"))
                            } catch (e: Exception) {
                                android.util.Log.e("MediaViewer", "Error opening external player: ${e.message}")
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "Open in external video player",
                            tint = Color.White
                        )
                    }
                }

                IconButton(onClick = onShowDetails) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Details",
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .align(Alignment.BottomCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = onShare) {
                Icon(imageVector = Icons.Default.Share, contentDescription = "Share", tint = Color.White)
            }

            if (item.backupStatus != BackupStatus.BACKED_UP) {
                IconButton(onClick = onBackup) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = "Backup", tint = Color.White)
                }
            } else {
                IconButton(onClick = { showCloudDeleteConfirm = true }) {
                    Icon(imageVector = Icons.Default.CloudOff, contentDescription = "Delete Cloud Backup Only", tint = WarningAmber)
                }
            }

            IconButton(onClick = { showDeleteChoicesDialog = true }) {
                Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed)
            }
        }

        if (showCloudDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showCloudDeleteConfirm = false },
                title = { Text("Delete Cloud Backup Only?") },
                text = {
                    Text("This will remove this file from Google Drive (${item.driveAccountEmail?.substringBefore("@") ?: "Cloud"}) to free cloud space. The photo/video will remain safely stored on your phone.")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onDeleteCloudOnly()
                            showCloudDeleteConfirm = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = WarningAmber)
                    ) {
                        Text("Delete Cloud Backup")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCloudDeleteConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showDeleteChoicesDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteChoicesDialog = false },
                title = { Text("Delete Options") },
                text = {
                    Column {
                        Text("Choose where you want to delete ${item.fileName}:")
                        Spacer(modifier = Modifier.height(16.dp))

                        if (item.backupStatus == BackupStatus.BACKED_UP && !item.driveFileId.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    onDeleteCloudOnly()
                                    showDeleteChoicesDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.CloudOff, contentDescription = null, tint = WarningAmber)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Delete from Cloud Only (Keep on phone)")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        OutlinedButton(
                            onClick = {
                                onDeleteDeviceOnly()
                                showDeleteChoicesDialog = false
                                onClose()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = DangerRed)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Delete from Device Only")
                        }

                        if (item.backupStatus == BackupStatus.BACKED_UP && !item.driveFileId.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onDeleteEverywhere()
                                    showDeleteChoicesDialog = false
                                    onClose()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Delete Everywhere (Phone & Cloud)")
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showDeleteChoicesDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

// -----------------------------------------------------------------------------
// Detail Row Helper
// -----------------------------------------------------------------------------
@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}
