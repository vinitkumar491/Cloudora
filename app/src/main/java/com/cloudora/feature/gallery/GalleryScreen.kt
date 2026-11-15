package com.cloudora.feature.gallery

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoCamera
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

    var showDetailsSheet by remember { mutableStateOf(false) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showBatchCloudDeleteDialog by remember { mutableStateOf(false) }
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
    BackHandler(enabled = uiState.selectedMediaItem != null) {
        if (showDetailsSheet) {
            showDetailsSheet = false
        } else {
            viewModel.selectMedia(null)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Contextual Top Bar (Normal Search vs Selection Mode)
            if (uiState.isSelectionMode) {
                SelectionTopBar(
                    selectedCount = uiState.selectedItemIds.size,
                    selectedSizeBytes = selectedSizeBytes,
                    hasBackedUpItems = hasBackedUpSelected,
                    isAllSelected = isAllSelected,
                    onSelectAllToggle = {
                        if (isAllSelected) {
                            viewModel.clearSelection()
                        } else {
                            viewModel.selectAllVisible()
                        }
                    },
                    onCloseSelection = { viewModel.clearSelection() },
                    onShare = { shareMediaItems(context, selectedItems) },
                    onBatchBackup = { viewModel.batchBackupSelected() },
                    onBatchDeleteCloudOnly = { showBatchCloudDeleteDialog = true },
                    onBatchDelete = { showBatchDeleteDialog = true }
                )
            } else {
                TopSearchBar(
                    query = uiState.searchQuery,
                    onQueryChange = { viewModel.setSearchQuery(it) },
                    isScanning = uiState.isScanning,
                    onScanDevice = { viewModel.scanDevicePhotos() }
                )
            }

            // Controls Row: Sort dropdown, Drive Account filter & Quick Stats
            ManageControlsBar(
                sortOrder = uiState.sortOrder,
                onSortChange = { viewModel.setSortOrder(it) },
                availableAccounts = uiState.availableAccounts,
                selectedAccount = uiState.selectedAccountEmail,
                onSelectAccount = { viewModel.setAccountFilter(it) },
                totalCount = uiState.filteredCount,
                totalSizeFormatted = FileSizeFormatter.format(uiState.totalSizeBytes)
            )

            // Primary Filter Chips Row
            FilterChipsRow(
                currentFilter = uiState.selectedFilter,
                onSelectFilter = { viewModel.setFilter(it) }
            )

            // Media Grid or Empty State
            if (uiState.filteredGroups.isEmpty()) {
                EmptyGalleryView(
                    hasSearch = uiState.searchQuery.isNotBlank() || uiState.selectedAccountEmail != null,
                    onScan = { viewModel.scanDevicePhotos() }
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 100.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    uiState.filteredGroups.forEach { group ->
                        item(span = { GridItemSpan(3) }, key = "header_${group.monthYear}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, top = 16.dp, bottom = 8.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.monthYear,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${group.items.size} items",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        items(
                            items = group.items,
                            key = { it.mediaId },
                            contentType = { it.mediaType }
                        ) { item ->
                            val isSelected = uiState.selectedItemIds.contains(item.mediaId)
                            GalleryGridItem(
                                item = item,
                                isSelectionMode = uiState.isSelectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleItemSelection(item.mediaId)
                                    } else {
                                        viewModel.selectMedia(item)
                                    }
                                },
                                onLongClick = {
                                    viewModel.toggleItemSelection(item.mediaId)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Floating Snackbar Host
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp)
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

@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    selectedSizeBytes: Long,
    hasBackedUpItems: Boolean,
    isAllSelected: Boolean,
    onSelectAllToggle: () -> Unit,
    onCloseSelection: () -> Unit,
    onShare: () -> Unit,
    onBatchBackup: () -> Unit,
    onBatchDeleteCloudOnly: () -> Unit,
    onBatchDelete: () -> Unit
) {
    Surface(
        color = BrandBlue.copy(alpha = 0.12f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCloseSelection) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Cancel selection")
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = "$selectedCount selected",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue
                    )
                    if (selectedSizeBytes > 0) {
                        Text(
                            text = FileSizeFormatter.format(selectedSizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onSelectAllToggle) {
                    Icon(
                        imageVector = Icons.Default.SelectAll,
                        contentDescription = if (isAllSelected) "Deselect all" else "Select all",
                        tint = if (isAllSelected) BrandBlue else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share selected",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onBatchBackup) {
                    Icon(
                        imageVector = Icons.Default.CloudUpload,
                        contentDescription = "Backup selected",
                        tint = BrandBlue
                    )
                }
                if (hasBackedUpItems) {
                    IconButton(onClick = onBatchDeleteCloudOnly) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = "Delete Cloud Backup Only",
                            tint = WarningAmber
                        )
                    }
                }
                IconButton(onClick = onBatchDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete options",
                        tint = DangerRed
                    )
                }
            }
        }
    }
}

@Composable
private fun TopSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    isScanning: Boolean,
    onScanDevice: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Search by name or @account...") },
            leadingIcon = {
                Icon(imageVector = Icons.Default.Search, contentDescription = null)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(imageVector = Icons.Default.Clear, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = BrandBlue,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            ),
            modifier = Modifier.weight(1f)
        )

        Spacer(modifier = Modifier.width(8.dp))

        IconButton(
            onClick = onScanDevice,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Icon(
                imageVector = Icons.Default.Sync,
                contentDescription = "Scan device",
                tint = if (isScanning) BrandBlue else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ManageControlsBar(
    sortOrder: GallerySortOrder,
    onSortChange: (GallerySortOrder) -> Unit,
    availableAccounts: List<String>,
    selectedAccount: String?,
    onSelectAccount: (String?) -> Unit,
    totalCount: Int,
    totalSizeFormatted: String
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var accountMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Sort Dropdown Button
            Box {
                OutlinedButton(
                    onClick = { sortMenuExpanded = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(imageVector = Icons.Default.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (sortOrder) {
                            GallerySortOrder.NEWEST_FIRST -> "Newest"
                            GallerySortOrder.OLDEST_FIRST -> "Oldest"
                            GallerySortOrder.LARGEST_FIRST -> "Largest"
                            GallerySortOrder.SMALLEST_FIRST -> "Smallest"
                            GallerySortOrder.NAME_A_TO_Z -> "A-Z"
                        },
                        fontSize = 12.sp
                    )
                    Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Newest first") },
                        onClick = { onSortChange(GallerySortOrder.NEWEST_FIRST); sortMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Oldest first") },
                        onClick = { onSortChange(GallerySortOrder.OLDEST_FIRST); sortMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Largest size first") },
                        onClick = { onSortChange(GallerySortOrder.LARGEST_FIRST); sortMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Smallest size first") },
                        onClick = { onSortChange(GallerySortOrder.SMALLEST_FIRST); sortMenuExpanded = false }
                    )
                    DropdownMenuItem(
                        text = { Text("Name (A to Z)") },
                        onClick = { onSortChange(GallerySortOrder.NAME_A_TO_Z); sortMenuExpanded = false }
                    )
                }
            }

            // Drive Account Filter Dropdown Button
            if (availableAccounts.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { accountMenuExpanded = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(imageVector = Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = selectedAccount?.substringBefore("@") ?: "All Accounts",
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                        Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    }

                    DropdownMenu(
                        expanded = accountMenuExpanded,
                        onDismissRequest = { accountMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Accounts") },
                            onClick = { onSelectAccount(null); accountMenuExpanded = false }
                        )
                        availableAccounts.forEach { email ->
                            DropdownMenuItem(
                                text = { Text(email) },
                                onClick = { onSelectAccount(email); accountMenuExpanded = false }
                            )
                        }
                    }
                }
            }
        }

        // Stats Counter
        Text(
            text = "$totalCount items • $totalSizeFormatted",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FilterChipsRow(
    currentFilter: GalleryFilter,
    onSelectFilter: (GalleryFilter) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        items(GalleryFilter.values()) { filter ->
            val isSelected = currentFilter == filter
            FilterChip(
                selected = isSelected,
                onClick = { onSelectFilter(filter) },
                label = {
                    Text(
                        text = when (filter) {
                            GalleryFilter.ALL -> "All Media"
                            GalleryFilter.PHOTOS -> "Photos"
                            GalleryFilter.VIDEOS -> "Videos"
                            GalleryFilter.BACKED_UP -> "Cloud Synced"
                            GalleryFilter.LOCAL_ONLY -> "Device Only"
                        },
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = BrandBlue.copy(alpha = 0.18f),
                    selectedLabelColor = BrandBlue
                )
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryGridItem(
    item: MediaItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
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
                    .size(300, 300)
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

        // Selection Checkbox Badge
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) BrandBlue else Color.Black.copy(alpha = 0.5f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else {
            // Normal Badges: Video indicator + Cloud status
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.mediaType == MediaType.VIDEO) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircle,
                            contentDescription = "Video",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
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

        // Bottom Drive account tag
        if (!item.driveAccountEmail.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = item.driveAccountEmail.substringBefore("@"),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    color = Color.White
                )
            }
        }
    }
}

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
                    imageVector = if (hasSearch) Icons.Default.Search else Icons.Default.PhotoCamera,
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

        // Metadata grid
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

        // Actions: Upload (if local only), Delete from Cloud only, & Delete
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
                // If it's a video, allow opening in external app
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

                // Info / Details sheet button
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
            // Share
            IconButton(onClick = onShare) {
                Icon(imageVector = Icons.Default.Share, contentDescription = "Share", tint = Color.White)
            }

            // Backup or Cloud status
            if (item.backupStatus != BackupStatus.BACKED_UP) {
                IconButton(onClick = onBackup) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = "Backup", tint = Color.White)
                }
            } else {
                IconButton(onClick = { showCloudDeleteConfirm = true }) {
                    Icon(imageVector = Icons.Default.CloudOff, contentDescription = "Delete Cloud Backup Only", tint = WarningAmber)
                }
            }

            // Delete Options
            IconButton(onClick = { showDeleteChoicesDialog = true }) {
                Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed)
            }
        }

        // Cloud delete confirmation dialog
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

        // Delete choices dialog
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
