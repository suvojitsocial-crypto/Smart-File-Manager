package com.smartfiles.ai.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

@Composable
fun PeopleAiScreen(
    dao: SmartFilesDao,
    faceAi: FaceAiEngine,
    onOpenPhoto: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    var persons by remember { mutableStateOf<List<PersonEntity>>(emptyList()) }
    var selectedPersonIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var displayedPhotos by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanInfo by remember { mutableStateOf("Scan photos offline to group by person & link group photos.") }
    var renamingPerson by remember { mutableStateOf<PersonEntity?>(null) }

    suspend fun reloadPeople() {
        persons = withContext(Dispatchers.IO) { dao.getAllPersons() }
        if (selectedPersonIds.isNotEmpty()) {
            displayedPhotos = withContext(Dispatchers.IO) { faceAi.searchPhotosByPeople(selectedPersonIds) }
        }
    }

    LaunchedEffect(Unit) { reloadPeople() }

    Column(modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack).padding(14.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
            border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("On-Device Face AI", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold)
                    Text(scanInfo, fontSize = 12.sp, color = AmoledColors.TextSecondary)
                }
                Button(
                    enabled = !scanning,
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                    onClick = {
                        scanning = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { faceAi.scanDevicePhotos() }
                            scanInfo = "Scanned ${result.scannedPhotos} new photos • ${result.peopleCount} people."
                            reloadPeople()
                            scanning = false
                        }
                    }
                ) { Text(if (scanning) "Scanning..." else "Scan Faces") }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Tap 1 person for their folder, or 2+ people for shared Group Photos:", fontSize = 12.sp, color = AmoledColors.TextSecondary)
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
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Color(0xFF231D3A) else AmoledColors.CardSurface)
                        .clickable {
                            selectedPersonIds = if (isSelected) selectedPersonIds - person.personId else selectedPersonIds + person.personId
                            scope.launch {
                                displayedPhotos = withContext(Dispatchers.IO) { faceAi.searchPhotosByPeople(selectedPersonIds) }
                            }
                        }
                        .padding(10.dp)
                ) {
                    AsyncImage(
                        model = File(person.coverFacePath),
                        contentDescription = person.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(62.dp).clip(CircleShape)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(person.displayName, color = AmoledColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Rename",
                        fontSize = 10.sp,
                        color = AmoledColors.CyanHighlight,
                        modifier = Modifier.clickable { renamingPerson = person }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        if (selectedPersonIds.isNotEmpty()) {
            Text("Matched Photos (${displayedPhotos.size}) • Zero-duplication links", color = AmoledColors.TextPrimary, fontWeight = FontWeight.SemiBold)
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
                            .clip(RoundedCornerShape(10.dp))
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
            dismissButton = { TextButton(onClick = { renamingPerson = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun VaultAndRecycleScreen(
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
        if (vaultUnlocked) vaultFiles = withContext(Dispatchers.IO) { vault.listVaultFiles() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, tint = AmoledColors.ElectricViolet)
                        Spacer(Modifier.width(8.dp))
                        Text("AES-256 Private Vault", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!vaultUnlocked) {
                        Text("Default PIN: 1234", fontSize = 12.sp, color = AmoledColors.TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it },
                            label = { Text("Master PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                                onClick = {
                                    if (vault.verifyMasterPin(pinInput)) {
                                        vaultUnlocked = true
                                        pinInput = ""
                                    } else Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                                }
                            ) { Text("Unlock") }

                            if (vault.canUseBiometrics()) {
                                OutlinedButton(onClick = {
                                    vault.authenticateBiometric(
                                        activity = activity,
                                        onSuccess = { vaultUnlocked = true },
                                        onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                                    )
                                }) { Text("Biometric") }
                            }
                            TextButton(onClick = { showRecoveryDialog = true }) { Text("Forgot PIN?") }
                        }
                    } else {
                        Text("Unlocked • ${vaultFiles.size} encrypted file(s)", color = AmoledColors.SuccessGreen, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("12-Word Recovery Key:", color = AmoledColors.TextSecondary, fontSize = 12.sp)
                        Text(vault.getRecoveryKey(), fontSize = 12.sp, color = AmoledColors.CyanHighlight)
                        Spacer(Modifier.height(8.dp))
                        vaultFiles.forEach { vf ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    vf.name.substringAfter("_").removeSuffix(".sfvault"),
                                    color = AmoledColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = {
                                    scope.launch {
                                        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                        withContext(Dispatchers.IO) { vault.exportFromVault(vf, dl) }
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

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recycle Bin (${trashItems.size})", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (trashItems.isNotEmpty()) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { fileEngine.emptyRecycleBin() }
                            refresh++
                        }
                    }) { Text("Empty Bin", color = AmoledColors.DangerRed) }
                }
            }
        }

        if (trashItems.isEmpty()) {
            item { Text("No deleted files in Recycle Bin.", color = AmoledColors.TextSecondary, fontSize = 13.sp) }
        } else {
            items(trashItems, key = { it.trashId }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Delete, null, tint = AmoledColors.TextSecondary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.fileName, color = AmoledColors.TextPrimary, fontWeight = FontWeight.Medium)
                            Text(formatFileSize(item.fileSize), fontSize = 11.sp, color = AmoledColors.TextSecondary)
                        }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { fileEngine.restoreFromRecycleBin(item) }
                                refresh++
                            }
                        }) { Text("Restore", color = AmoledColors.CyanHighlight) }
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
                    Text("Enter your 12-word Recovery Key to reset Master PIN:", fontSize = 12.sp)
                    OutlinedTextField(value = keyText, onValueChange = { keyText = it }, label = { Text("12-Word Key") })
                    OutlinedTextField(value = newPin, onValueChange = { newPin = it }, label = { Text("New PIN (4+ digits)") }, visualTransformation = PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = vault.recoverWithKey(keyText, newPin)
                    Toast.makeText(context, if (ok) "PIN Reset!" else "Invalid Key", Toast.LENGTH_SHORT).show()
                    if (ok) showRecoveryDialog = false
                }) { Text("Reset PIN") }
            },
            dismissButton = { TextButton(onClick = { showRecoveryDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun CloudAndNetworkScreen(
    dao: SmartFilesDao,
    cloudProviders: List<CloudProviderInfo>,
    onOpenCloud: (CloudProviderInfo) -> Unit
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<NetworkProfileEntity>>(emptyList()) }
    var showAddDialog by remember { mutableStateOf(false) }

    suspend fun reload() { profiles = withContext(Dispatchers.IO) { dao.getNetworkProfiles() } }
    LaunchedEffect(Unit) { reload() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Available Cloud Drives", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        items(cloudProviders) { cloud ->
            Card(
                colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpenCloud(cloud) }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Cloud, null, tint = if (cloud.isInstalled) AmoledColors.CyanHighlight else AmoledColors.TextSecondary)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cloud.name, color = AmoledColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(cloud.subtitle, color = AmoledColors.TextSecondary, fontSize = 12.sp)
                    }
                    Text(if (cloud.isInstalled) "Open" else "Connect", color = AmoledColors.ElectricViolet, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Network Storage (SMB / FTP)", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                    onClick = { showAddDialog = true }
                ) { Text("Add Server") }
            }
        }

        items(profiles, key = { it.id }) { p ->
            Card(
                colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Dns, null, tint = AmoledColors.ElectricViolet)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.name, color = AmoledColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text("${p.protocol} • ${p.host}:${p.port}", fontSize = 12.sp, color = AmoledColors.TextSecondary)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.deleteNetworkProfile(p) }
                            reload()
                        }
                    }) { Icon(Icons.Default.Delete, null, tint = AmoledColors.TextSecondary) }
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
            title = { Text("Add Network Server") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Label") })
                    OutlinedTextField(value = protocol, onValueChange = { protocol = it }, label = { Text("SMB / FTP / SFTP / WEBDAV") })
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("IP / Hostname") })
                    OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") })
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            dao.insertNetworkProfile(NetworkProfileEntity(name = name, protocol = protocol.uppercase(), host = host, port = port.toIntOrNull() ?: 445, username = user))
                        }
                        showAddDialog = false
                        reload()
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun FilePropertiesDialog(
    info: FilePropertiesInfo,
    onDismiss: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("File Properties & Details", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailRow("Name", info.name)
                DetailRow("Type", info.mimeType)
                DetailRow("Path", info.fullPath)
                DetailRow("Size", "${formatFileSize(info.sizeBytes)} (${info.sizeBytes} bytes)")
                if (info.isDirectory) DetailRow("Contains", "${info.itemCount} items")
                if (info.imageDimensions != null) DetailRow("Resolution", info.imageDimensions)
                DetailRow("Modified", fmt.format(Date(info.lastModified)))
                DetailRow("Permissions", "Read: ${info.canRead} | Write: ${info.canWrite} | Hidden: ${info.isHidden}")
                if (info.sha256Short != null) DetailRow("SHA-256", info.sha256Short)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        Text(label, fontSize = 11.sp, color = AmoledColors.CyanHighlight, fontWeight = FontWeight.SemiBold)
        Text(value, fontSize = 13.sp, color = AmoledColors.TextPrimary)
    }
}

@Composable
fun FolderPathPickerDialog(
    initialDir: File,
    onSelect: (File) -> Unit,
    onDismiss: () -> Unit
) {
    var browseDir by remember { mutableStateOf(initialDir) }
    val subDirs = remember(browseDir) {
        browseDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose Smart Sort Folder") },
        text = {
            Column(modifier = Modifier.height(320.dp)) {
                Text(browseDir.absolutePath, fontSize = 11.sp, color = AmoledColors.CyanHighlight)
                Spacer(Modifier.height(6.dp))
                if (browseDir.parentFile != null && browseDir.absolutePath != Environment.getExternalStorageDirectory().absolutePath) {
                    TextButton(onClick = { browseDir.parentFile?.let { browseDir = it } }) {
                        Text("⬆ Up one folder")
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(subDirs) { dir ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { browseDir = dir }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, null, tint = AmoledColors.ElectricViolet, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                onClick = { onSelect(browseDir) }
            ) { Text("Select This Folder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AppInfoAndUpdateDialog(
    updateEngine: AppUpdateEngine,
    thumbnailEngine: ThumbnailEngine,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var repoText by remember { mutableStateOf(updateEngine.getUpdateRepo()) }
    var checkResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var busy by remember { mutableStateOf(false) }

    val localApkPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val tmp = File(context.cacheDir, "local_update.apk")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                updateEngine.launchApkInstaller(tmp)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Info & Update", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("Application", "SmartFiles AI")
                DetailRow("Version", "v${updateEngine.getCurrentVersionName()} (Build ${updateEngine.getCurrentVersionCode()})")
                DetailRow("Package", context.packageName)

                HorizontalDivider(color = AmoledColors.HairlineBorder)
                OutlinedTextField(
                    value = repoText,
                    onValueChange = { repoText = it },
                    label = { Text("GitHub Repo for Updates (user/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                        onClick = {
                            updateEngine.setUpdateRepo(repoText)
                            busy = true
                            scope.launch {
                                checkResult = withContext(Dispatchers.IO) { updateEngine.checkForUpdate() }
                                busy = false
                            }
                        }
                    ) { Text(if (busy) "Checking..." else "Check Update") }

                    OutlinedButton(onClick = { localApkPicker.launch("application/vnd.android.package-archive") }) {
                        Text("Local APK", fontSize = 12.sp)
                    }
                }

                checkResult?.let { res ->
                    Text(
                        text = res.errorMessage ?: "Latest: v${res.latestVersion} • ${res.releaseNotes}",
                        fontSize = 12.sp,
                        color = if (res.updateAvailable) AmoledColors.SuccessGreen else AmoledColors.TextSecondary
                    )
                    if (res.updateAvailable && res.downloadUrl != null) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    val (_, msg) = withContext(Dispatchers.IO) { updateEngine.downloadAndInstallApk(res.downloadUrl) }
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    busy = false
                                }
                            }
                        ) { Text("Download & Install Update") }
                    }
                }

                HorizontalDivider(color = AmoledColors.HairlineBorder)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        thumbnailEngine.clearCache()
                        Toast.makeText(context, "Thumbnail cache cleared", Toast.LENGTH_SHORT).show()
                    }) { Text("Clear Cache") }
                    TextButton(onClick = {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }) { Text("Android App Info") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun ManageStorageDialog(
    fileEngine: FileEngine,
    onDismiss: () -> Unit
) {
    var breakdown by remember { mutableStateOf<Map<FileCategory, Pair<Int, Long>>?>(null) }
    LaunchedEffect(Unit) {
        breakdown = withContext(Dispatchers.IO) { fileEngine.analyzeStorageByCategory() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Storage Analysis", fontWeight = FontWeight.Bold) },
        text = {
            if (breakdown == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Analyzing storage categories...")
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    breakdown!!.forEach { (cat, pair) ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${cat.folderName} (${pair.first})", color = AmoledColors.TextPrimary)
                            Text(formatFileSize(pair.second), color = AmoledColors.CyanHighlight, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhancedAiChatBottomSheet(
    aiAssistant: AiAssistantEngine,
    fileEngine: FileEngine,
    dao: SmartFilesDao,
    thumbnailEngine: ThumbnailEngine,
    smartSortSource: File,
    autoLaunchUpload: Boolean = false,
    autoLaunchVoice: Boolean = false,
    onDismiss: () -> Unit,
    onOpenFile: (File) -> Unit
) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var messages by remember {
        mutableStateOf(
            listOf(
                AiChatMessage(
                    isUser = false,
                    text = "Hi! Chat with me, tap 🎤 to speak, or tap 📤 Upload to pick any photo/file and find similar files on your phone.",
                    suggestions = listOf("Storage cleanup suggestions", "Run Smart Sort", "Find my PDF files", "Restore Recycle Bin")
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
            val reply = withContext(Dispatchers.IO) { aiAssistant.processPrompt(trimmed, smartSortSource) }
            messages = messages + reply
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) sendQuery(spoken)
    }

    val uploadSimilarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            messages = messages + AiChatMessage(isUser = true, text = "📤 Uploaded a file to find similar files...")
            scope.launch {
                val reply = withContext(Dispatchers.IO) { aiAssistant.searchSimilarByUploadedUri(uri) }
                messages = messages + reply
            }
        }
    }

    LaunchedEffect(autoLaunchUpload, autoLaunchVoice) {
        if (autoLaunchUpload) {
            runCatching { uploadSimilarLauncher.launch("*/*") }
        } else if (autoLaunchVoice) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to SmartFiles AI...")
            }
            runCatching { voiceLauncher.launch(intent) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AmoledColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(580.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = AmoledColors.ElectricViolet)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("SmartFiles AI Assistant", color = AmoledColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Chat • Speak • Upload Similar Search", fontSize = 11.sp, color = AmoledColors.TextSecondary)
                }
                IconButton(onClick = { showApiKeyDialog = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "AI Settings", tint = AmoledColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))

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
                            color = if (msg.isUser) AmoledColors.ElectricViolet else AmoledColors.ElevatedItem,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(msg.text, color = Color.White, fontSize = 14.sp)

                                msg.matchedFiles.forEach { file ->
                                    Spacer(Modifier.height(6.dp))
                                    Surface(
                                        color = AmoledColors.CardSurface,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().clickable { onOpenFile(file) }
                                    ) {
                                        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            FileThumbnailView(file = file, thumbnailEngine = thumbnailEngine, size = 34.dp, cornerRadius = 6.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(file.name, color = AmoledColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(formatFileSize(file.length()), color = AmoledColors.TextSecondary, fontSize = 10.sp)
                                            }
                                            IconButton(onClick = { fileEngine.shareFiles(listOf(file)) }) {
                                                Icon(Icons.Default.Share, "Share", tint = AmoledColors.CyanHighlight, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }

                                if (msg.pendingAction != null) {
                                    Spacer(Modifier.height(8.dp))
                                    Button(
                                        colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                                        onClick = {
                                            scope.launch {
                                                val resultText = withContext(Dispatchers.IO) {
                                                    when (msg.pendingAction) {
                                                        PendingAiAction.RUN_SMART_SORT -> {
                                                            val report = fileEngine.runOneClickSmartSort(smartSortSource, smartSortSource)
                                                            "Done! Organized ${report.totalMoved} file(s) inside ${smartSortSource.name}."
                                                        }
                                                        PendingAiAction.RESTORE_LAST_TRASH -> {
                                                            val first = dao.getTrashItems().firstOrNull()
                                                            if (first != null && fileEngine.restoreFromRecycleBin(first)) {
                                                                "Restored '${first.fileName}' to its original folder."
                                                            } else "Nothing to restore."
                                                        }
                                                    }
                                                }
                                                messages = messages + AiChatMessage(isUser = false, text = resultText)
                                            }
                                        }
                                    ) { Text("Confirm Action") }
                                }

                                if (msg.suggestions.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        msg.suggestions.forEach { chip ->
                                            AssistChip(
                                                onClick = { sendQuery(chip) },
                                                label = { Text(chip, fontSize = 11.sp, color = AmoledColors.CyanHighlight) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = { uploadSimilarLauncher.launch("*/*") },
                    modifier = Modifier.clip(CircleShape).background(AmoledColors.ElevatedItem)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = "Upload photo/file for similar search", tint = AmoledColors.CyanHighlight)
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask AI or search...", fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                IconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to SmartFiles AI...")
                        }
                        runCatching { voiceLauncher.launch(intent) }
                    },
                    modifier = Modifier.clip(CircleShape).background(AmoledColors.ElevatedItem)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Speak", tint = AmoledColors.TextPrimary)
                }
                IconButton(
                    onClick = { sendQuery(input) },
                    modifier = Modifier.clip(CircleShape).background(AmoledColors.ElectricViolet)
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showApiKeyDialog) {
        var key by remember { mutableStateOf(aiAssistant.getGeminiApiKey()) }
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            title = { Text("Live AI Chat Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Optional: Enter a Gemini API Key for full conversational AI chat & smart suggestions (leave blank for 100% offline assistant).", fontSize = 12.sp)
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text("Gemini API Key") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    aiAssistant.setGeminiApiKey(key)
                    showApiKeyDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showApiKeyDialog = false }) { Text("Cancel") } }
        )
    }
}
