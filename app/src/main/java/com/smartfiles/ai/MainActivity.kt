package com.smartfiles.ai

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import com.smartfiles.ai.data.AppDatabase
import com.smartfiles.ai.data.FavouriteFolderEntity
import com.smartfiles.ai.data.SmartFilesDao
import com.smartfiles.ai.engine.*
import com.smartfiles.ai.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val db = AppDatabase.getInstance(applicationContext)
        val dao = db.dao()
        val fileEngine = FileEngine(applicationContext, dao)
        val securityVault = SecurityVault(applicationContext)
        val faceAiEngine = FaceAiEngine(applicationContext, dao)
        val thumbnailEngine = ThumbnailEngine(applicationContext)
        val aiAssistant = AiAssistantEngine(applicationContext, dao, fileEngine, faceAiEngine)
        val updateEngine = AppUpdateEngine(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AmoledColors.ElectricViolet,
                    secondary = AmoledColors.CyanHighlight,
                    background = AmoledColors.PitchBlack,
                    surface = AmoledColors.CardSurface,
                    onBackground = AmoledColors.TextPrimary,
                    onSurface = AmoledColors.TextPrimary
                )
            ) {
                SmartFilesRootApp(
                    activity = this,
                    dao = dao,
                    fileEngine = fileEngine,
                    vault = securityVault,
                    faceAi = faceAiEngine,
                    thumbnailEngine = thumbnailEngine,
                    aiAssistant = aiAssistant,
                    updateEngine = updateEngine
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
    thumbnailEngine: ThumbnailEngine,
    aiAssistant: AiAssistantEngine,
    updateEngine: AppUpdateEngine
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var hasStoragePermission by remember { mutableStateOf(checkStoragePermission()) }
    var showHiddenFiles by remember { mutableStateOf(false) }

    var currentDir by remember { mutableStateOf(Environment.getExternalStorageDirectory()) }
    var activeCategoryFilter by remember { mutableStateOf<FileCategory?>(null) }
    var clipboard by remember { mutableStateOf(ClipboardState()) }

    var smartSortSource by remember {
        mutableStateOf(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
    }
    var undoAvailable by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var storages by remember { mutableStateOf<List<StorageVolumeInfo>>(emptyList()) }
    var cloudProviders by remember { mutableStateOf<List<CloudProviderInfo>>(emptyList()) }
    var recentFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var favourites by remember { mutableStateOf<List<FavouriteFolderEntity>>(emptyList()) }

    var showAiChatSheet by remember { mutableStateOf(false) }
    var aiAutoUpload by remember { mutableStateOf(false) }
    var aiAutoVoice by remember { mutableStateOf(false) }
    var showSmartSortPicker by remember { mutableStateOf(false) }
    var showAppInfoDialog by remember { mutableStateOf(false) }
    var showManageStorageDialog by remember { mutableStateOf(false) }
    var propertiesFile by remember { mutableStateOf<FilePropertiesInfo?>(null) }
    var overflowMenu by remember { mutableStateOf(false) }

    fun reloadDashboardData() {
        scope.launch {
            storages = withContext(Dispatchers.IO) { fileEngine.getAvailableStorages() }
            cloudProviders = withContext(Dispatchers.IO) { fileEngine.getAvailableCloudProviders() }
            recentFiles = withContext(Dispatchers.IO) { fileEngine.getRecentFiles() }
            favourites = withContext(Dispatchers.IO) { dao.getFavourites() }
            undoAvailable = withContext(Dispatchers.IO) { dao.getLastSortBatchId() != null }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val storageSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasStoragePermission = checkStoragePermission()
        if (hasStoragePermission) reloadDashboardData()
    }

    // SAF USB OTG Tree Picker fallback (for phones that restrict raw /storage USB paths)
    val usbSafLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            reloadDashboardData()
            Toast.makeText(context, "USB / External storage permission granted! Storage list refreshed.", Toast.LENGTH_LONG).show()
        }
    }

    // Live USB OTG Attach / Detach Listener
    DisposableEffect(context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                reloadDashboardData()
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(hasStoragePermission) {
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        if (hasStoragePermission) reloadDashboardData()
    }

    fun navigateUpInExplorer() {
        val rootPath = Environment.getExternalStorageDirectory().absolutePath
        val parent = currentDir.parentFile
        if (activeCategoryFilter != null) {
            activeCategoryFilter = null
            selectedTab = 0
        } else if (parent != null && currentDir.absolutePath != rootPath && parent.canRead()) {
            currentDir = parent
        } else {
            selectedTab = 0
        }
    }

    // Hardware / Gesture Back Button support!
    BackHandler(enabled = selectedTab != 0) {
        if (selectedTab == 1) navigateUpInExplorer() else selectedTab = 0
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
        containerColor = AmoledColors.PitchBlack,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = AmoledColors.PitchBlack,
                    titleContentColor = AmoledColors.TextPrimary,
                    actionIconContentColor = AmoledColors.TextPrimary
                ),
                title = {
                    Text("SmartFiles AI", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                },
                actions = {
                    // Compact App Info & Update Pill Button
                    Surface(
                        color = AmoledColors.CardSurface,
                        border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.clickable { showAppInfoDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Info, null, tint = AmoledColors.TextSecondary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Info", color = AmoledColors.TextPrimary, fontSize = 11.sp)
                            Text(" | ", color = AmoledColors.HairlineBorder, fontSize = 11.sp)
                            Text("Update", color = AmoledColors.CyanHighlight, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Box {
                        IconButton(onClick = { overflowMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = overflowMenu, onDismissRequest = { overflowMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (showHiddenFiles) "Hide Hidden Files" else "Show Hidden Files") },
                                leadingIcon = { Icon(if (showHiddenFiles) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) },
                                onClick = { overflowMenu = false; showHiddenFiles = !showHiddenFiles }
                            )
                            DropdownMenuItem(
                                text = { Text("Refresh USB / Storage") },
                                leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                onClick = { overflowMenu = false; reloadDashboardData() }
                            )
                            DropdownMenuItem(
                                text = { Text("App Info & Check Update") },
                                leadingIcon = { Icon(Icons.Default.SystemUpdate, null) },
                                onClick = { overflowMenu = false; showAppInfoDialog = true }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = AmoledColors.CardSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0; reloadDashboardData() },
                    icon = { Icon(Icons.Default.Home, null) },
                    label = { Text("Home", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { activeCategoryFilter = null; selectedTab = 1 },
                    icon = { Icon(Icons.Default.Folder, null) },
                    label = { Text("Files", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Face, null) },
                    label = { Text("People", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Lock, null) },
                    label = { Text("Vault", fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Cloud, null) },
                    label = { Text("Cloud", fontSize = 11.sp) }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> AmoledHomeScreen(
                    storages = storages,
                    cloudProviders = cloudProviders,
                    recentFiles = recentFiles,
                    favourites = favourites,
                    smartSortSource = smartSortSource,
                    undoAvailable = undoAvailable,
                    statusMessage = statusMessage,
                    thumbnailEngine = thumbnailEngine,
                    onRefreshStorages = { reloadDashboardData(); Toast.makeText(context, "Refreshed storages", Toast.LENGTH_SHORT).show() },
                    onOpenFolder = { dir ->
                        activeCategoryFilter = null
                        currentDir = dir
                        selectedTab = 1
                    },
                    onOpenCategory = { cat ->
                        activeCategoryFilter = cat
                        selectedTab = 1
                    },
                    onChangeSmartSortFolder = { showSmartSortPicker = true },
                    onRunSmartSort = {
                        scope.launch {
                            val report = withContext(Dispatchers.IO) {
                                fileEngine.runOneClickSmartSort(smartSortSource, smartSortSource)
                            }
                            undoAvailable = report.totalMoved > 0
                            statusMessage = if (report.totalMoved > 0) {
                                "Sorted ${report.totalMoved} file(s) inside ${smartSortSource.name}!"
                            } else {
                                "No loose files to sort in ${smartSortSource.name}."
                            }
                            reloadDashboardData()
                        }
                    },
                    onUndoSmartSort = {
                        scope.launch {
                            val restored = withContext(Dispatchers.IO) { fileEngine.undoLastSmartSort() }
                            undoAvailable = false
                            statusMessage = "Restored $restored file(s) back to original locations."
                            reloadDashboardData()
                        }
                    },
                    onOpenFile = ::openFileExternally,
                    onShareFile = { fileEngine.shareFiles(listOf(it)) },
                    onShowProperties = { file ->
                        scope.launch {
                            propertiesFile = withContext(Dispatchers.IO) { fileEngine.getFileProperties(file) }
                        }
                    },
                    onOpenCloud = { fileEngine.openCloudProvider(it) },
                    onOpenNetworkTab = { selectedTab = 4 },
                    onMountUsbSaf = { usbSafLauncher.launch(null) },
                    onOpenManageStorage = { showManageStorageDialog = true },
                    onOpenRecycleBin = { selectedTab = 3 },
                    onOpenZipTools = { activeCategoryFilter = FileCategory.COMPRESSED; selectedTab = 1 },
                    onOpenAppInfo = { showAppInfoDialog = true },
                    onOpenAiChat = { aiAutoUpload = false; aiAutoVoice = false; showAiChatSheet = true },
                    onUploadSimilarSearch = { aiAutoUpload = true; aiAutoVoice = false; showAiChatSheet = true },
                    onVoiceSearch = { aiAutoUpload = false; aiAutoVoice = true; showAiChatSheet = true }
                )

                1 -> AmoledExplorerScreen(
                    currentDir = currentDir,
                    categoryFilter = activeCategoryFilter,
                    onClearCategoryFilter = { activeCategoryFilter = null; selectedTab = 0 },
                    onNavigate = { currentDir = it },
                    onNavigateBack = ::navigateUpInExplorer,
                    showHidden = showHiddenFiles,
                    clipboard = clipboard,
                    onUpdateClipboard = { clipboard = it },
                    dao = dao,
                    fileEngine = fileEngine,
                    vault = vault,
                    thumbnailEngine = thumbnailEngine,
                    onOpenFile = ::openFileExternally,
                    onShowProperties = { file ->
                        scope.launch {
                            propertiesFile = withContext(Dispatchers.IO) { fileEngine.getFileProperties(file) }
                        }
                    },
                    onFavouriteChanged = { reloadDashboardData() }
                )

                2 -> PeopleAiScreen(dao = dao, faceAi = faceAi, onOpenPhoto = ::openFileExternally)

                3 -> VaultAndRecycleScreen(activity = activity, dao = dao, fileEngine = fileEngine, vault = vault)

                4 -> CloudAndNetworkScreen(dao = dao, cloudProviders = cloudProviders, onOpenCloud = { fileEngine.openCloudProvider(it) })
            }
        }
    }

    if (showAiChatSheet) {
        EnhancedAiChatBottomSheet(
            aiAssistant = aiAssistant,
            fileEngine = fileEngine,
            dao = dao,
            thumbnailEngine = thumbnailEngine,
            smartSortSource = smartSortSource,
            autoLaunchUpload = aiAutoUpload,
            autoLaunchVoice = aiAutoVoice,
            onDismiss = { showAiChatSheet = false },
            onOpenFile = ::openFileExternally
        )
    }

    if (showSmartSortPicker) {
        FolderPathPickerDialog(
            initialDir = smartSortSource,
            onSelect = { chosen ->
                smartSortSource = chosen
                showSmartSortPicker = false
                statusMessage = "Smart Sort target set to: ${chosen.absolutePath}"
            },
            onDismiss = { showSmartSortPicker = false }
        )
    }

    if (showAppInfoDialog) {
        AppInfoAndUpdateDialog(
            updateEngine = updateEngine,
            thumbnailEngine = thumbnailEngine,
            onDismiss = { showAppInfoDialog = false }
        )
    }

    if (showManageStorageDialog) {
        ManageStorageDialog(
            fileEngine = fileEngine,
            onDismiss = { showManageStorageDialog = false }
        )
    }

    propertiesFile?.let { props ->
        FilePropertiesDialog(info = props, onDismiss = { propertiesFile = null })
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
        modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.Folder, null, tint = AmoledColors.ElectricViolet, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("All Files Access Required", color = AmoledColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "SmartFiles AI needs All Files Access to browse Internal Storage, SD Cards, USB OTG drives, show file thumbnails, extract ZIP files, and run Face AI.",
            color = AmoledColors.TextSecondary
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onGrantClick,
            colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Grant Storage Permission") }
    }
}
