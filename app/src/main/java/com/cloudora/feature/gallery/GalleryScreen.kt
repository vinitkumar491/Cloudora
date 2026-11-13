package com.cloudora.feature.gallery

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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val uiState by viewModel.uiState.collectAsState()
    val sheetState = rememberModalBottomSheetState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<MediaItem?>(null) }
    var deleteFromCloudCheckbox by remember { mutableStateOf(true) }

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
                    onSelectAll = { viewModel.selectAllVisible() },
                    onCloseSelection = { viewModel.clearSelection() },
                    onBatchBackup = { viewModel.batchBackupSelected() },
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
                        item(span = { GridItemSpan(3) }) {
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

                        items(group.items, key = { it.mediaId }) { item ->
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
    }

    // Single Item Details Bottom Sheet
    uiState.selectedMediaItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { viewModel.selectMedia(null) },
            sheetState = sheetState
        ) {
            MediaDetailsSheet(
                item = item,
                onBackupClick = { viewModel.triggerBackup(item) },
                onDeleteClick = {
                    itemToDelete = item
                },
                onDismiss = { viewModel.selectMedia(null) }
            )
        }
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

    // Batch Delete Confirmation Dialog
    if (showBatchDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("Delete ${uiState.selectedItemIds.size} Items?") },
            text = {
                Column {
                    Text("This will remove the selected files from your unified gallery.")
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(
                            checked = deleteFromCloudCheckbox,
                            onCheckedChange = { deleteFromCloudCheckbox = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Also remove backed up copies from connected Google Drives",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.batchDeleteSelected(deleteFromCloud = deleteFromCloudCheckbox)
                        showBatchDeleteDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text("Delete Selected")
                }
            },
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
    onSelectAll: () -> Unit,
    onCloseSelection: () -> Unit,
    onBatchBackup: () -> Unit,
    onBatchDelete: () -> Unit
) {
    Surface(
        color = BrandBlue.copy(alpha = 0.12f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCloseSelection) {
                    Icon(imageVector = Icons.Default.Clear, contentDescription = "Cancel selection")
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$selectedCount selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = BrandBlue
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onSelectAll) {
                    Icon(imageVector = Icons.Default.SelectAll, contentDescription = "Select all", tint = BrandBlue)
                }
                IconButton(onClick = onBatchBackup) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = "Backup selected", tint = BrandBlue)
                }
                IconButton(onClick = onBatchDelete) {
                    Icon(imageVector = Icons.Default.Delete, contentDescription = "Delete selected", tint = DangerRed)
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
            AsyncImage(
                model = item.localMediaUri ?: item.thumbnailUri,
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

        // Actions: Upload (if local only) & Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (item.backupStatus != BackupStatus.BACKED_UP) {
                Button(
                    onClick = {
                        onBackupClick()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Upload")
                }
            }

            OutlinedButton(
                onClick = {
                    onDeleteClick()
                    onDismiss()
                },
                modifier = if (item.backupStatus != BackupStatus.BACKED_UP) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DangerRed)
            ) {
                Icon(imageVector = Icons.Default.Delete, contentDescription = null, tint = DangerRed)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete", color = DangerRed)
            }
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
