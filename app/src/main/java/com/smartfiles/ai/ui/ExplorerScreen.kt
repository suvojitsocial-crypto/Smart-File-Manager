package com.smartfiles.ai.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfiles.ai.data.FavouriteFolderEntity
import com.smartfiles.ai.data.LockedFolderEntity
import com.smartfiles.ai.data.SmartFilesDao
import com.smartfiles.ai.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AmoledExplorerScreen(
    currentDir: File,
    categoryFilter: FileCategory?,
    onClearCategoryFilter: () -> Unit,
    onNavigate: (File) -> Unit,
    onNavigateBack: () -> Unit,
    showHidden: Boolean,
    clipboard: ClipboardState,
    onUpdateClipboard: (ClipboardState) -> Unit,
    dao: SmartFilesDao,
    fileEngine: FileEngine,
    vault: SecurityVault,
    thumbnailEngine: ThumbnailEngine,
    onOpenFile: (File) -> Unit,
    onShowProperties: (File) -> Unit,
    onFavouriteChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sortOption by remember { mutableStateOf(SortOption.NAME) }
    var groupOption by remember { mutableStateOf(GroupOption.NONE) }
    var ascending by remember { mutableStateOf(true) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var lockedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var unlockedSessionPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isCurrentFav by remember { mutableStateOf(false) }

    var pendingUnlockFolder by remember { mutableStateOf<File?>(null) }
    var folderToLock by remember { mutableStateOf<File?>(null) }
    var fileToRename by remember { mutableStateOf<File?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var filesList by remember { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(currentDir, categoryFilter, showHidden, sortOption, ascending, refreshTrigger) {
        lockedPaths = withContext(Dispatchers.IO) { dao.getLockedFolders().map { it.folderPath }.toSet() }
        isCurrentFav = withContext(Dispatchers.IO) { dao.isFavourite(currentDir.absolutePath) }
        filesList = withContext(Dispatchers.IO) {
            if (categoryFilter != null) {
                fileEngine.getFilesByCategory(categoryFilter)
            } else {
                fileEngine.listDirectory(currentDir, showHidden, sortOption, ascending)
            }
        }
    }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack)) {
        // 1. Back Button + Current Path Bar + New Folder + Favourite
        Surface(color = AmoledColors.CardSurface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (categoryFilter != null) onClearCategoryFilter() else onNavigateBack()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = AmoledColors.TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = categoryFilter?.folderName ?: currentDir.name.ifEmpty { "Storage" },
                        color = AmoledColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = categoryFilter?.let { "Category view • All device ${it.folderName}" } ?: currentDir.absolutePath,
                        color = AmoledColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (categoryFilter == null) {
                    IconButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                if (isCurrentFav) dao.removeFavourite(currentDir.absolutePath)
                                else dao.addFavourite(FavouriteFolderEntity(currentDir.absolutePath, currentDir.name.ifEmpty { "Storage" }))
                            }
                            isCurrentFav = !isCurrentFav
                            onFavouriteChanged()
                        }
                    }) {
                        Icon(
                            if (isCurrentFav) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "Favourite",
                            tint = if (isCurrentFav) AmoledColors.AmberGold else AmoledColors.TextSecondary
                        )
                    }
                    IconButton(onClick = { showNewFolderDialog = true }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = AmoledColors.ElectricViolet)
                    }
                }
            }
        }

        // 2. Sticky Clipboard Paste Bar (when Copy or Move is active!)
        if (!clipboard.isEmpty && categoryFilter == null) {
            Surface(color = Color(0xFF1F1638), border = BorderStroke(1.dp, AmoledColors.ElectricViolet)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${if (clipboard.isMove) "Moving" else "Copying"} ${clipboard.files.size} item(s)",
                        color = AmoledColors.TextPrimary,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                val count = withContext(Dispatchers.IO) { fileEngine.pasteFiles(clipboard, currentDir) }
                                onUpdateClipboard(ClipboardState())
                                Toast.makeText(context, "Pasted $count item(s)", Toast.LENGTH_SHORT).show()
                                refreshTrigger++
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste Here", fontSize = 12.sp)
                    }
                    IconButton(onClick = { onUpdateClipboard(ClipboardState()) }) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel", tint = AmoledColors.TextSecondary)
                    }
                }
            }
        }

        // 3. Multi-Selection Batch Action Bar (Share, Copy, Move, Zip, Delete)
        if (selectedFiles.isNotEmpty()) {
            val selectedFileObjs = filesList.filter { it.absolutePath in selectedFiles }
            Surface(color = AmoledColors.ElevatedItem) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedFiles.size} selected", color = AmoledColors.CyanHighlight, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        fileEngine.shareFiles(selectedFileObjs)
                        selectedFiles = emptySet()
                    }) { Icon(Icons.Default.Share, "Share", tint = AmoledColors.TextPrimary) }
                    IconButton(onClick = {
                        onUpdateClipboard(ClipboardState(selectedFileObjs, isMove = false))
                        selectedFiles = emptySet()
                        Toast.makeText(context, "Copied! Navigate to destination & tap Paste.", Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Default.ContentCopy, "Copy", tint = AmoledColors.TextPrimary) }
                    IconButton(onClick = {
                        onUpdateClipboard(ClipboardState(selectedFileObjs, isMove = true))
                        selectedFiles = emptySet()
                        Toast.makeText(context, "Ready to move! Navigate to destination & tap Paste.", Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Default.ContentCut, "Move", tint = AmoledColors.TextPrimary) }
                    IconButton(onClick = {
                        scope.launch {
                            val zipOut = File(currentDir, "Archive_${System.currentTimeMillis() % 10000}.zip")
                            val ok = withContext(Dispatchers.IO) { fileEngine.compressToZip(selectedFileObjs, zipOut) }
                            selectedFiles = emptySet()
                            Toast.makeText(context, if (ok) "Created ${zipOut.name}" else "Zip failed", Toast.LENGTH_SHORT).show()
                            refreshTrigger++
                        }
                    }) { Icon(Icons.Default.FolderZip, "Compress ZIP", tint = AmoledColors.CyanHighlight) }
                    IconButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { selectedFileObjs.forEach { fileEngine.moveToRecycleBin(it) } }
                            selectedFiles = emptySet()
                            refreshTrigger++
                        }
                    }) { Icon(Icons.Default.Delete, "Delete", tint = AmoledColors.DangerRed) }
                    IconButton(onClick = { selectedFiles = emptySet() }) {
                        Icon(Icons.Default.Close, "Clear", tint = AmoledColors.TextSecondary)
                    }
                }
            }
        }

        // 4. Sort & Group Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = { sortOption = SortOption.entries[(sortOption.ordinal + 1) % SortOption.entries.size] },
                label = { Text("Sort: ${sortOption.name}", color = AmoledColors.TextPrimary, fontSize = 12.sp) }
            )
            AssistChip(
                onClick = { groupOption = GroupOption.entries[(groupOption.ordinal + 1) % GroupOption.entries.size] },
                label = { Text("Group: ${groupOption.name}", color = AmoledColors.TextPrimary, fontSize = 12.sp) }
            )
            AssistChip(
                onClick = { ascending = !ascending },
                label = { Text(if (ascending) "A → Z" else "Z → A", color = AmoledColors.CyanHighlight, fontSize = 12.sp) }
            )
        }

        // 5. File List with Real Thumbnails & Full Action Menu
        val grouped: Map<String, List<File>> = when (groupOption) {
            GroupOption.NONE -> mapOf("" to filesList)
            GroupOption.DATE -> filesList.groupBy { dateFormatter.format(Date(it.lastModified())) }
            GroupOption.TYPE -> filesList.groupBy { if (it.isDirectory) "Folders" else fileEngine.classifyFile(it).folderName }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filesList.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        Text("This folder is empty", color = AmoledColors.TextSecondary)
                    }
                }
            }

            grouped.forEach { (header, groupFiles) ->
                if (header.isNotEmpty()) {
                    item {
                        Text(
                            header,
                            color = AmoledColors.ElectricViolet,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                        )
                    }
                }

                items(groupFiles, key = { it.absolutePath }) { file ->
                    val isLocked = file.absolutePath in lockedPaths
                    val isSelected = file.absolutePath in selectedFiles
                    var menuExpanded by remember { mutableStateOf(false) }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) Color(0xFF231D3A) else AmoledColors.CardSurface
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) AmoledColors.ElectricViolet else AmoledColors.HairlineBorder
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (selectedFiles.isNotEmpty()) {
                                        selectedFiles = if (isSelected) selectedFiles - file.absolutePath else selectedFiles + file.absolutePath
                                    } else if (file.isDirectory) {
                                        if (isLocked && file.absolutePath !in unlockedSessionPaths) {
                                            pendingUnlockFolder = file
                                        } else {
                                            onNavigate(file)
                                        }
                                    } else {
                                        onOpenFile(file)
                                    }
                                },
                                onLongClick = {
                                    selectedFiles = if (isSelected) selectedFiles - file.absolutePath else selectedFiles + file.absolutePath
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumbnailView(
                                file = file,
                                thumbnailEngine = thumbnailEngine,
                                isLocked = isLocked,
                                size = 46.dp,
                                cornerRadius = 10.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    file.name,
                                    color = AmoledColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (file.isDirectory) {
                                        if (isLocked) "Locked Folder" else "${file.listFiles()?.size ?: 0} items"
                                    } else {
                                        "${formatFileSize(file.length())} • ${dateFormatter.format(Date(file.lastModified()))}"
                                    },
                                    color = AmoledColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }

                            if (!file.isDirectory) {
                                IconButton(onClick = { fileEngine.shareFiles(listOf(file)) }) {
                                    Icon(Icons.Default.Share, "Share", tint = AmoledColors.TextSecondary, modifier = Modifier.size(19.dp))
                                }
                            }

                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Default.MoreVert, "More", tint = AmoledColors.TextSecondary)
                                }
                                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    if (!file.isDirectory) {
                                        DropdownMenuItem(
                                            text = { Text("Share") },
                                            leadingIcon = { Icon(Icons.Default.Share, null) },
                                            onClick = { menuExpanded = false; fileEngine.shareFiles(listOf(file)) }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Copy") },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onUpdateClipboard(ClipboardState(listOf(file), isMove = false))
                                            Toast.makeText(context, "Copied! Go to destination & tap Paste.", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Move") },
                                        leadingIcon = { Icon(Icons.Default.ContentCut, null) },
                                        onClick = {
                                            menuExpanded = false
                                            onUpdateClipboard(ClipboardState(listOf(file), isMove = true))
                                            Toast.makeText(context, "Cut! Go to destination & tap Paste.", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null) },
                                        onClick = { menuExpanded = false; fileToRename = file }
                                    )
                                    if (file.extension.lowercase() == "zip") {
                                        DropdownMenuItem(
                                            text = { Text("Extract ZIP here") },
                                            leadingIcon = { Icon(Icons.Default.FolderZip, null) },
                                            onClick = {
                                                menuExpanded = false
                                                scope.launch {
                                                    val (_, msg) = withContext(Dispatchers.IO) { fileEngine.extractZipFile(file) }
                                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                    refreshTrigger++
                                                }
                                            }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("Compress to ZIP") },
                                            leadingIcon = { Icon(Icons.Default.FolderZip, null) },
                                            onClick = {
                                                menuExpanded = false
                                                scope.launch {
                                                    val zipFile = File(file.parentFile ?: currentDir, "${file.nameWithoutExtension}.zip")
                                                    val ok = withContext(Dispatchers.IO) { fileEngine.compressToZip(listOf(file), zipFile) }
                                                    Toast.makeText(context, if (ok) "Created ${zipFile.name}" else "Zip failed", Toast.LENGTH_SHORT).show()
                                                    refreshTrigger++
                                                }
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Properties & Details") },
                                        leadingIcon = { Icon(Icons.Default.Info, null) },
                                        onClick = { menuExpanded = false; onShowProperties(file) }
                                    )
                                    if (file.isDirectory) {
                                        DropdownMenuItem(
                                            text = { Text(if (isLocked) "Remove Folder Lock" else "Lock Folder (PIN)") },
                                            leadingIcon = { Icon(Icons.Default.Lock, null) },
                                            onClick = {
                                                menuExpanded = false
                                                if (isLocked) {
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { dao.unlockFolderPermanently(file.absolutePath) }
                                                        refreshTrigger++
                                                    }
                                                } else folderToLock = file
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (file.name.startsWith(".")) "Unhide Folder" else "Hide Folder") },
                                            leadingIcon = { Icon(Icons.Default.VisibilityOff, null) },
                                            onClick = {
                                                menuExpanded = false
                                                fileEngine.toggleHideFolder(file)
                                                refreshTrigger++
                                            }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("Move to Private Vault") },
                                            leadingIcon = { Icon(Icons.Default.Lock, null) },
                                            onClick = {
                                                menuExpanded = false
                                                scope.launch {
                                                    val ok = withContext(Dispatchers.IO) { vault.moveToEncryptedVault(file) }
                                                    Toast.makeText(context, if (ok) "Encrypted in Private Vault" else "Failed", Toast.LENGTH_SHORT).show()
                                                    refreshTrigger++
                                                }
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Move to Recycle Bin", color = AmoledColors.DangerRed) },
                                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = AmoledColors.DangerRed) },
                                        onClick = {
                                            menuExpanded = false
                                            scope.launch {
                                                withContext(Dispatchers.IO) { fileEngine.moveToRecycleBin(file) }
                                                refreshTrigger++
                                            }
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

    // New Folder Dialog
    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create New Folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = fileEngine.createNewFolder(currentDir, name)
                    Toast.makeText(context, if (ok) "Folder created" else "Could not create folder", Toast.LENGTH_SHORT).show()
                    showNewFolderDialog = false
                    refreshTrigger++
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") } }
        )
    }

    // Rename Dialog
    fileToRename?.let { target ->
        var newName by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { fileToRename = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("New name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val renamed = fileEngine.renameFile(target, newName)
                    Toast.makeText(context, if (renamed != null) "Renamed to ${renamed.name}" else "Rename failed", Toast.LENGTH_SHORT).show()
                    fileToRename = null
                    refreshTrigger++
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { fileToRename = null }) { Text("Cancel") } }
        )
    }

    // Lock Folder PIN Dialog
    folderToLock?.let { folder ->
        var pin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { folderToLock = null },
            title = { Text("Lock '${folder.name}'") },
            text = {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text("Enter 4+ digit PIN") },
                    visualTransformation = PasswordVisualTransformation()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pin.length >= 4) {
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.lockFolder(LockedFolderEntity(folder.absolutePath, vault.hashSecret(pin))) }
                            folderToLock = null
                            refreshTrigger++
                        }
                    }
                }) { Text("Lock") }
            },
            dismissButton = { TextButton(onClick = { folderToLock = null }) { Text("Cancel") } }
        )
    }

    // Unlock Locked Folder Dialog
    pendingUnlockFolder?.let { folder ->
        var pin by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { pendingUnlockFolder = null },
            title = { Text("Unlock '${folder.name}'") },
            text = {
                Column {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it },
                        label = { Text("Folder PIN or Master PIN") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                    if (err != null) Text(err!!, color = AmoledColors.DangerRed, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val lock = withContext(Dispatchers.IO) { dao.getLockForFolder(folder.absolutePath) }
                        val valid = (lock != null && lock.pinHash == vault.hashSecret(pin)) || vault.verifyMasterPin(pin)
                        if (valid) {
                            unlockedSessionPaths = unlockedSessionPaths + folder.absolutePath
                            pendingUnlockFolder = null
                            onNavigate(folder)
                        } else {
                            err = "Incorrect PIN. Use Vault tab for recovery."
                        }
                    }
                }) { Text("Unlock") }
            },
            dismissButton = { TextButton(onClick = { pendingUnlockFolder = null }) { Text("Cancel") } }
        )
    }
}
