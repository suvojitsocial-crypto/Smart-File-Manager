package com.smartfiles.ai

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.speech.RecognizerIntent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import com.smartfiles.ai.data.*
import com.smartfiles.ai.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val db = AppDatabase.getInstance(applicationContext)
        val dao = db.dao()
        val fileEngine = FileEngine(applicationContext, dao)
        val securityVault = SecurityVault(applicationContext)
        val faceAiEngine = FaceAiEngine(applicationContext, dao)
        val aiAssistant = AiAssistantEngine(dao, fileEngine, faceAiEngine)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF4F46E5),
                    secondary = Color(0xFF0EA5E9),
                    background = Color(0xFFF8FAFC),
                    surface = Color.White
                )
            ) {
                SmartFilesRootApp(
                    activity = this,
                    dao = dao,
                    fileEngine = fileEngine,
                    vault = securityVault,
                    faceAi = faceAiEngine,
                    aiAssistant = aiAssistant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartFilesRootApp(
    activity: FragmentActivity,
    dao: SmartFilesDao,
    fileEngine: FileEngine,
    vault: SecurityVault,
    faceAi: FaceAiEngine,
    aiAssistant: AiAssistantEngine
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var hasStoragePermission by remember { mutableStateOf(checkStoragePermission()) }
    var showAiChatSheet by remember { mutableStateOf(false) }
    var showHiddenFiles by remember { mutableStateOf(false) }
    var currentDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    var undoAvailable by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    val storageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasStoragePermission = checkStoragePermission()
    }

    LaunchedEffect(Unit) {
        undoAvailable = withContext(Dispatchers.IO) { dao.getLastSortBatchId() != null }
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun openFileExternally(file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
        } catch (_: Exception) {
            Toast.makeText(context, "No app found to open ${file.name}", Toast.LENGTH_SHORT).show()
        }
    }

    if (!hasStoragePermission) {
        PermissionGateScreen(
            onGrantClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    storageSettingsLauncher.launch(intent)
                } else {
                    hasStoragePermission = true
                }
            }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SmartFiles AI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            text = when (selectedTab) {
                                0 -> "Dashboard & Smart Sort"
                                1 -> currentDir.name.ifEmpty { "Storage" }
                                2 -> "Face AI & Group Links"
                                3 -> "Vault, Locks & Recycle Bin"
                                else -> "Network & Cloud Storage"
                            },
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF4F46E5),
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { showHiddenFiles = !showHiddenFiles }) {
                        Icon(
                            if (showHiddenFiles) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Toggle Hidden Files"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAiChatSheet = true },
                containerColor = Color(0xFF4F46E5),
                contentColor = Color.White,
                icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "AI Chat") },
                text = { Text("AI Chat") }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, null) },
                    label = { Text("Home") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Folder, null) },
                    label = { Text("Files") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Face, null) },
                    label = { Text("People") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Lock, null) },
                    label = { Text("Vault") }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Cloud, null) },
                    label = { Text("Cloud") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> HomeDashboardTab(
                    fileEngine = fileEngine,
                    undoAvailable = undoAvailable,
                    statusMessage = statusMessage,
                    onOpenFolder = { dir ->
                        currentDir = dir
                        selectedTab = 1
                    },
                    onRunSmartSort = {
                        scope.launch {
                            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                            val base = Environment.getExternalStorageDirectory()
                            val report = withContext(Dispatchers.IO) {
                                fileEngine.runOneClickSmartSort(downloads, base)
                            }
                            undoAvailable = report.totalMoved > 0
                            statusMessage = if (report.totalMoved > 0) {
                                "Sorted ${report.totalMoved} files into dedicated category folders!"
                            } else {
                                "Downloads folder has no loose files to organize."
                            }
                        }
                    },
                    onUndoSmartSort = {
                        scope.launch {
                            val restored = withContext(Dispatchers.IO) { fileEngine.undoLastSmartSort() }
                            undoAvailable = false
                            statusMessage = "Restored $restored file(s) to original locations."
                        }
                    }
                )

                1 -> FileBrowserTab(
                    currentDir = currentDir,
                    onNavigate = { currentDir = it },
                    showHidden = showHiddenFiles,
                    dao = dao,
                    fileEngine = fileEngine,
                    vault = vault,
                    onOpenFile = ::openFileExternally
                )

                2 -> PeopleAiTab(
                    dao = dao,
                    faceAi = faceAi,
                    onOpenPhoto = ::openFileExternally
                )

                3 -> SecurityVaultTab(
                    activity = activity,
                    dao = dao,
                    fileEngine = fileEngine,
                    vault = vault
                )

                4 -> NetworkCloudTab(dao = dao)
            }
        }
    }

    if (showAiChatSheet) {
        AiChatBottomSheet(
            aiAssistant = aiAssistant,
            fileEngine = fileEngine,
            dao = dao,
            onDismiss = { showAiChatSheet = false },
            onOpenFile = ::openFileExternally
        )
    }
}

private fun checkStoragePermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else true
}

@Composable
fun PermissionGateScreen(onGrantClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.FolderShared, null, tint = Color(0xFF4F46E5), modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("All Files Access Required", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "SmartFiles AI needs storage permission to organize folders, access SD cards/USB OTG, run on-device Face AI, and manage your Recycle Bin.",
            color = Color.Gray
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrantClick, modifier = Modifier.fillMaxWidth()) {
            Text("Grant Storage Permission")
        }
    }
}

@Composable
fun HomeDashboardTab(
    fileEngine: FileEngine,
    undoAvailable: Boolean,
    statusMessage: String?,
    onOpenFolder: (File) -> Unit,
    onRunSmartSort: () -> Unit,
    onUndoSmartSort: () -> Unit
) {
    val storages = remember { fileEngine.getAvailableStorages() }
    val base = Environment.getExternalStorageDirectory()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Dedicated One-Click Smart Sort Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF4F46E5)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoFixHigh, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("One-Click Smart Sort", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Instantly separate Documents, Photos, Music, Videos, Compressed & Others into dedicated folders.",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRunSmartSort,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF4F46E5))
                        ) {
                            Text("Sort Downloads Now", fontWeight = FontWeight.Bold)
                        }
                        if (undoAvailable) {
                            OutlinedButton(
                                onClick = onUndoSmartSort,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) {
                                Text("Undo Last Sort")
                            }
                        }
                    }
                    if (statusMessage != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(statusMessage, color = Color(0xFFE0E7FF), fontSize = 12.sp)
                    }
                }
            }
        }

        // Storage Drives (Internal + External SD / USB OTG)
        item {
            Text("Storage Drives", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        items(storages) { vol ->
            val progress = if (vol.totalBytes > 0) vol.usedBytes.toFloat() / vol.totalBytes.toFloat() else 0f
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onOpenFolder(File(vol.rootPath)) },
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (vol.isExternal) Icons.Default.SdStorage else Icons.Default.PhoneAndroid,
                            null,
                            tint = Color(0xFF4F46E5)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vol.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${formatFileSize(vol.usedBytes)} / ${formatFileSize(vol.totalBytes)}",
                                fontSize = 12.sp,
                                color = Color.Gray
                            )
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = Color.Gray)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Dedicated Smart Category Folders
        item {
            Text("Dedicated Category Folders", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        item {
            val categories = listOf(
                Triple("Documents", Icons.Default.Description, File(base, "SmartFiles_Documents")),
                Triple("Photos", Icons.Default.PhotoLibrary, File(base, "SmartFiles_Photos")),
                Triple("Music", Icons.Default.MusicNote, File(base, "SmartFiles_Music")),
                Triple("Videos", Icons.Default.VideoLibrary, File(base, "SmartFiles_Videos")),
                Triple("Compressed", Icons.Default.FolderZip, File(base, "SmartFiles_Compressed")),
                Triple("Others", Icons.Default.Category, File(base, "SmartFiles_Others"))
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (title, icon, folder) ->
                            Card(
                                modifier = Modifier.weight(1f).clickable {
                                    folder.mkdirs()
                                    onOpenFolder(folder)
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(icon, null, tint = Color(0xFF4F46E5))
                                    Spacer(Modifier.width(10.dp))
                                    Text(title, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FileBrowserTab(
    currentDir: File,
    onNavigate: (File) -> Unit,
    showHidden: Boolean,
    dao: SmartFilesDao,
    fileEngine: FileEngine,
    vault: SecurityVault,
    onOpenFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var sortOption by remember { mutableStateOf(SortOption.NAME) }
    var groupOption by remember { mutableStateOf(GroupOption.NONE) }
    var ascending by remember { mutableStateOf(true) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var lockedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var unlockedSessionPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    var pendingUnlockFolder by remember { mutableStateOf<File?>(null) }
    var folderToLock by remember { mutableStateOf<File?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(refreshTrigger) {
        lockedPaths = withContext(Dispatchers.IO) { dao.getLockedFolders().map { it.folderPath }.toSet() }
    }

    val files = remember(currentDir, showHidden, sortOption, ascending, refreshTrigger) {
        fileEngine.listDirectory(currentDir, showHidden, sortOption, ascending)
    }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Navigation & Sort / Group Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (currentDir.parentFile != null && currentDir.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
                AssistChip(
                    onClick = { currentDir.parentFile?.let(onNavigate) },
                    label = { Text("Up") },
                    leadingIcon = { Icon(Icons.Default.ArrowUpward, null, modifier = Modifier.size(16.dp)) }
                )
            }
            AssistChip(
                onClick = { showNewFolderDialog = true },
                label = { Text("New Folder") },
                leadingIcon = { Icon(Icons.Default.CreateNewFolder, null, modifier = Modifier.size(16.dp)) }
            )
            AssistChip(
                onClick = {
                    val next = (sortOption.ordinal + 1) % SortOption.entries.size
                    sortOption = SortOption.entries[next]
                },
                label = { Text("Sort: ${sortOption.name}") }
            )
            AssistChip(
                onClick = {
                    val next = (groupOption.ordinal + 1) % GroupOption.entries.size
                    groupOption = GroupOption.entries[next]
                },
                label = { Text("Group: ${groupOption.name}") }
            )
            AssistChip(
                onClick = { ascending = !ascending },
                label = { Text(if (ascending) "Asc" else "Desc") }
            )
        }

        val grouped: Map<String, List<File>> = when (groupOption) {
            GroupOption.NONE -> mapOf("" to files)
            GroupOption.DATE -> files.groupBy { dateFormatter.format(Date(it.lastModified())) }
            GroupOption.TYPE -> files.groupBy { if (it.isDirectory) "Folders" else fileEngine.classifyFile(it).folderName }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            grouped.forEach { (header, groupFiles) ->
                if (header.isNotEmpty()) {
                    item {
                        Text(
                            header,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF4F46E5),
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                        )
                    }
                }
                items(groupFiles, key = { it.absolutePath }) { file ->
                    val isLocked = file.absolutePath in lockedPaths
                    var menuExpanded by remember { mutableStateOf(false) }

                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (file.isDirectory) {
                                if (isLocked && file.absolutePath !in unlockedSessionPaths) {
                                    pendingUnlockFolder = file
                                } else {
                                    onNavigate(file)
                                }
                            } else {
                                onOpenFile(file)
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when {
                                    isLocked -> Icons.Default.FolderSpecial
                                    file.isDirectory -> Icons.Default.Folder
                                    else -> Icons.Default.InsertDriveFile
                                },
                                contentDescription = null,
                                tint = if (isLocked) Color(0xFFDC2626) else Color(0xFF4F46E5)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (file.isDirectory) {
                                        if (isLocked) "Locked Folder" else "Folder"
                                    } else {
                                        "${formatFileSize(file.length())} • ${dateFormatter.format(Date(file.lastModified()))}"
                                    },
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Options")
                                }
                                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                    if (file.isDirectory) {
                                        DropdownMenuItem(
                                            text = { Text(if (isLocked) "Remove Folder Lock" else "Lock Folder with PIN") },
                                            onClick = {
                                                menuExpanded = false
                                                if (isLocked) {
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { dao.unlockFolderPermanently(file.absolutePath) }
                                                        refreshTrigger++
                                                    }
                                                } else {
                                                    folderToLock = file
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (file.name.startsWith(".")) "Unhide Folder" else "Hide Folder") },
                                            onClick = {
                                                menuExpanded = false
                                                fileEngine.toggleHideFolder(file)
                                                refreshTrigger++
                                            }
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = { Text("Move to Private Vault (AES-256)") },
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
                                        text = { Text("Move to Recycle Bin") },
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

    // Create Folder Dialog
    if (showNewFolderDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") })
            },
            confirmButton = {
                TextButton(onClick = {
                    fileEngine.createNewFolder(currentDir, name)
                    showNewFolderDialog = false
                    refreshTrigger++
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Set Folder PIN Dialog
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
                            withContext(Dispatchers.IO) {
                                dao.lockFolder(LockedFolderEntity(folder.absolutePath, vault.hashSecret(pin)))
                            }
                            folderToLock = null
                            refreshTrigger++
                        }
                    }
                }) { Text("Lock") }
            },
            dismissButton = {
                TextButton(onClick = { folderToLock = null }) { Text("Cancel") }
            }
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
                    if (err != null) Text(err!!, color = Color.Red, fontSize = 12.sp)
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
                            err = "Incorrect PIN. Use Vault tab for Password Recovery."
                        }
                    }
                }) { Text("Unlock") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlockFolder = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun PeopleAiTab(
    dao: SmartFilesDao,
    faceAi: FaceAiEngine,
    onOpenPhoto: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    var persons by remember { mutableStateOf<List<PersonEntity>>(emptyList()) }
    var selectedPersonIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var displayedPhotos by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanInfo by remember { mutableStateOf("Tap Scan to group device photos by face & link group pictures.") }
    var renamingPerson by remember { mutableStateOf<PersonEntity?>(null) }

    suspend fun reloadPeople() {
        persons = withContext(Dispatchers.IO) { dao.getAllPersons() }
        if (selectedPersonIds.isNotEmpty()) {
            displayedPhotos = withContext(Dispatchers.IO) { faceAi.searchPhotosByPeople(selectedPersonIds) }
        }
    }

    LaunchedEffect(Unit) { reloadPeople() }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("On-Device Face AI", fontWeight = FontWeight.Bold)
                    Text(scanInfo, fontSize = 12.sp, color = Color.Gray)
                }
                Button(
                    enabled = !scanning,
                    onClick = {
                        scanning = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { faceAi.scanDevicePhotos() }
                            scanInfo = "Scanned ${result.scannedPhotos} new photos • ${result.peopleCount} people found."
                            reloadPeople()
                            scanning = false
                        }
                    }
                ) {
                    Text(if (scanning) "Scanning..." else "Scan Faces")
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Tap 1 person for their folder, or 2+ people to find shared Group Photos:",
            fontSize = 12.sp,
            color = Color.Gray
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            persons.forEach { person ->
                val isSelected = person.personId in selectedPersonIds
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) Color(0xFFE0E7FF) else Color.Transparent)
                        .clickable {
                            selectedPersonIds = if (isSelected) selectedPersonIds - person.personId else selectedPersonIds + person.personId
                            scope.launch {
                                displayedPhotos = withContext(Dispatchers.IO) {
                                    faceAi.searchPhotosByPeople(selectedPersonIds)
                                }
                            }
                        }
                        .padding(8.dp)
                ) {
                    AsyncImage(
                        model = File(person.coverFacePath),
                        contentDescription = person.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(62.dp).clip(CircleShape)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(person.displayName, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Rename",
                        fontSize = 10.sp,
                        color = Color(0xFF4F46E5),
                        modifier = Modifier.clickable { renamingPerson = person }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (selectedPersonIds.isNotEmpty()) {
            Text(
                "Matched Photos (${displayedPhotos.size}) • Zero-duplication links",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(displayedPhotos) { path ->
                    val file = File(path)
                    AsyncImage(
                        model = file,
                        contentDescription = file.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenPhoto(file) }
                    )
                }
            }
        }
    }

    renamingPerson?.let { person ->
        var newName by remember { mutableStateOf(person.displayName) }
        AlertDialog(
            onDismissRequest = { renamingPerson = null },
            title = { Text("Rename Person") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Name") }) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.renamePerson(person.personId, newName.trim()) }
                        renamingPerson = null
                        reloadPeople()
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingPerson = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SecurityVaultTab(
    activity: FragmentActivity,
    dao: SmartFilesDao,
    fileEngine: FileEngine,
    vault: SecurityVault
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var vaultUnlocked by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var vaultFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var trashItems by remember { mutableStateOf<List<RecycleBinEntity>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(refresh, vaultUnlocked) {
        trashItems = withContext(Dispatchers.IO) { dao.getTrashItems() }
        if (vaultUnlocked) {
            vaultFiles = withContext(Dispatchers.IO) { vault.listVaultFiles() }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Private Vault Section
        item {
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.EnhancedEncryption, null, tint = Color(0xFF4F46E5))
                        Spacer(Modifier.width(8.dp))
                        Text("AES-256 Private Vault", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!vaultUnlocked) {
                        Text("Default Demo PIN: 1234", fontSize = 12.sp, color = Color.Gray)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it },
                            label = { Text("Enter Master PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (vault.verifyMasterPin(pinInput)) {
                                    vaultUnlocked = true
                                    pinInput = ""
                                } else {
                                    Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("Unlock") }

                            if (vault.canUseBiometrics()) {
                                OutlinedButton(onClick = {
                                    vault.authenticateBiometric(
                                        activity = activity,
                                        onSuccess = { vaultUnlocked = true },
                                        onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                                    )
                                }) { Text("Biometric") }
                            }
                            TextButton(onClick = { showRecoveryDialog = true }) {
                                Text("Forgot PIN?")
                            }
                        }
                    } else {
                        Text("Unlocked • ${vaultFiles.size} encrypted file(s)", color = Color(0xFF16A34A), fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("12-Word Recovery Key:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text(vault.getRecoveryKey(), fontSize = 12.sp, color = Color(0xFF4F46E5))
                        Spacer(Modifier.height(8.dp))
                        vaultFiles.forEach { vf ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    vf.name.substringAfter("_").removeSuffix(".sfvault"),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = {
                                    scope.launch {
                                        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                        withContext(Dispatchers.IO) { vault.exportFromVault(vf, downloads) }
                                        Toast.makeText(context, "Decrypted to Downloads", Toast.LENGTH_SHORT).show()
                                        refresh++
                                    }
                                }) { Text("Decrypt") }
                            }
                        }
                        OutlinedButton(onClick = { vaultUnlocked = false }) { Text("Lock Vault") }
                    }
                }
            }
        }

        // Recycle Bin Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recycle Bin (${trashItems.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (trashItems.isNotEmpty()) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { fileEngine.emptyRecycleBin() }
                            refresh++
                        }
                    }) { Text("Empty Bin", color = Color.Red) }
                }
            }
        }

        if (trashItems.isEmpty()) {
            item { Text("No deleted files in Recycle Bin.", color = Color.Gray, fontSize = 13.sp) }
        } else {
            items(trashItems, key = { it.trashId }) { item ->
                Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, tint = Color.Gray)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.fileName, fontWeight = FontWeight.Medium)
                            Text(formatFileSize(item.fileSize), fontSize = 11.sp, color = Color.Gray)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { fileEngine.restoreFromRecycleBin(item) }
                                refresh++
                            }
                        }) { Text("Restore") }
                    }
                }
            }
        }
    }

    if (showRecoveryDialog) {
        var keyText by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Password Recovery") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter your 12-word Recovery Key to reset your Master PIN:", fontSize = 12.sp)
                    OutlinedTextField(value = keyText, onValueChange = { keyText = it }, label = { Text("12-Word Recovery Key") })
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it },
                        label = { Text("New PIN (4+ digits)") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = vault.recoverWithKey(keyText, newPin)
                    Toast.makeText(context, if (ok) "PIN Reset Successfully!" else "Invalid Recovery Key", Toast.LENGTH_SHORT).show()
                    if (ok) showRecoveryDialog = false
                }) { Text("Reset PIN") }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun NetworkCloudTab(dao: SmartFilesDao) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<NetworkProfileEntity>>(emptyList()) }
    var showAddDialog by remember { mutableStateOf(false) }

    suspend fun reload() {
        profiles = withContext(Dispatchers.IO) { dao.getNetworkProfiles() }
    }

    LaunchedEffect(Unit) { reload() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Network & Cloud Drives", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Button(onClick = { showAddDialog = true }) { Text("Add Drive") }
            }
        }
        item {
            Text(
                "Add LAN SMB/NAS servers, FTP/SFTP hosts, or link Google Drive / OneDrive / Dropbox endpoints.",
                fontSize = 12.sp,
                color = Color.Gray
            )
        }
        items(profiles, key = { it.id }) { p ->
            Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CloudQueue, null, tint = Color(0xFF4F46E5))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Text("${p.protocol} • ${p.host}:${p.port}", fontSize = 12.sp, color = Color.Gray)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.deleteNetworkProfile(p) }
                            reload()
                        }
                    }) { Icon(Icons.Default.Delete, null, tint = Color.Gray) }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("Home NAS") }
        var protocol by remember { mutableStateOf("SMB") }
        var host by remember { mutableStateOf("192.168.1.10") }
        var port by remember { mutableStateOf("445") }
        var user by remember { mutableStateOf("admin") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Network / Cloud Storage") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Label") })
                    OutlinedTextField(value = protocol, onValueChange = { protocol = it }, label = { Text("Protocol (SMB / FTP / SFTP / GDRIVE)") })
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / Endpoint") })
                    OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") })
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            dao.insertNetworkProfile(
                                NetworkProfileEntity(
                                    name = name,
                                    protocol = protocol.uppercase(),
                                    host = host,
                                    port = port.toIntOrNull() ?: 445,
                                    username = user
                                )
                            )
                        }
                        showAddDialog = false
                        reload()
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatBottomSheet(
    aiAssistant: AiAssistantEngine,
    fileEngine: FileEngine,
    dao: SmartFilesDao,
    onDismiss: () -> Unit,
    onOpenFile: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var messages by remember {
        mutableStateOf(
            listOf(
                AiChatMessage(
                    isUser = false,
                    text = "Hi! Type or tap the microphone to search files, find people's photos, restore Recycle Bin items, or run One-Click Smart Sort."
                )
            )
        )
    }

    fun sendQuery(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        messages = messages + AiChatMessage(isUser = true, text = trimmed)
        input = ""
        scope.launch {
            val reply = withContext(Dispatchers.IO) { aiAssistant.processPrompt(trimmed) }
            messages = messages + reply
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            sendQuery(spoken)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(540.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text("AI Speak & Write Search", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Locked & Vault files are automatically excluded for privacy.", fontSize = 11.sp, color = Color.Gray)
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
                    ) {
                        Surface(
                            color = if (msg.isUser) Color(0xFF4F46E5) else Color(0xFFF1F5F9),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    msg.text,
                                    color = if (msg.isUser) Color.White else Color(0xFF0F172A),
                                    fontSize = 14.sp
                                )

                                msg.matchedFiles.forEach { file ->
                                    Spacer(Modifier.height(6.dp))
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().clickable { onOpenFile(file) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.InsertDriveFile, null, tint = Color(0xFF4F46E5), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(file.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }

                                if (msg.pendingAction != null) {
                                    Spacer(Modifier.height(8.dp))
                                    Button(onClick = {
                                        scope.launch {
                                            val resultText = withContext(Dispatchers.IO) {
                                                when (msg.pendingAction) {
                                                    PendingAiAction.RUN_SMART_SORT -> {
                                                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                                        val report = fileEngine.runOneClickSmartSort(dl, Environment.getExternalStorageDirectory())
                                                        "Done! Organized ${report.totalMoved} files into dedicated folders."
                                                    }
                                                    PendingAiAction.RESTORE_LAST_TRASH -> {
                                                        val first = dao.getTrashItems().firstOrNull()
                                                        if (first != null && fileEngine.restoreFromRecycleBin(first)) {
                                                            "Restored '${first.fileName}' to its original location."
                                                        } else {
                                                            "Nothing to restore."
                                                        }
                                                    }
                                                }
                                            }
                                            messages = messages + AiChatMessage(isUser = false, text = resultText)
                                        }
                                    }) { Text("Confirm Action") }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask or speak to search files...") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                IconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your file search...")
                        }
                        runCatching { voiceLauncher.launch(intent) }
                    },
                    modifier = Modifier.clip(CircleShape).background(Color(0xFFE0E7FF))
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Speak", tint = Color(0xFF4F46E5))
                }
                IconButton(
                    onClick = { sendQuery(input) },
                    modifier = Modifier.clip(CircleShape).background(Color(0xFF4F46E5))
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
