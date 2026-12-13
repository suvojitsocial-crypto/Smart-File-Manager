package com.smartfiles.ai.ui

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfiles.ai.data.FavouriteFolderEntity
import com.smartfiles.ai.engine.*
import java.io.File

@Composable
fun AmoledHomeScreen(
    storages: List<StorageVolumeInfo>,
    cloudProviders: List<CloudProviderInfo>,
    recentFiles: List<File>,
    favourites: List<FavouriteFolderEntity>,
    smartSortSource: File,
    undoAvailable: Boolean,
    statusMessage: String?,
    thumbnailEngine: ThumbnailEngine,
    onRefreshStorages: () -> Unit,
    onOpenFolder: (File) -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onChangeSmartSortFolder: () -> Unit,
    onRunSmartSort: () -> Unit,
    onUndoSmartSort: () -> Unit,
    onOpenFile: (File) -> Unit,
    onShareFile: (File) -> Unit,
    onShowProperties: (File) -> Unit,
    onOpenCloud: (CloudProviderInfo) -> Unit,
    onOpenNetworkTab: () -> Unit,
    onMountUsbSaf: () -> Unit,
    onOpenManageStorage: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenZipTools: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenAiChat: () -> Unit,
    onUploadSimilarSearch: () -> Unit,
    onVoiceSearch: () -> Unit
) {
    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    Box(modifier = Modifier.fillMaxSize().background(AmoledColors.PitchBlack)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. One-Click Smart Sort Card (Custom Folder Path Picker!)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoFixHigh, null, tint = AmoledColors.AmberGold, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "One-Click Smart Sort",
                                color = AmoledColors.ElectricViolet,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }

                        // Folder Path Display + Change Folder Button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                color = AmoledColors.ElevatedItem,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = smartSortSource.absolutePath,
                                    color = AmoledColors.TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                            OutlinedButton(
                                onClick = onChangeSmartSortFolder,
                                border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Change", color = AmoledColors.TextPrimary, fontSize = 12.sp)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onRunSmartSort,
                                colors = ButtonDefaults.buttonColors(containerColor = AmoledColors.ElectricViolet),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Sort Now", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            if (undoAvailable) {
                                OutlinedButton(
                                    onClick = onUndoSmartSort,
                                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Undo Last Sort", color = AmoledColors.TextPrimary)
                                }
                            }
                        }

                        if (!statusMessage.isNullOrBlank()) {
                            Text(statusMessage, color = AmoledColors.CyanHighlight, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. Categories Card (2-Column Grid matching uploaded screenshot 68538.jpg)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        val row1 = listOf(
                            Triple("Downloads", Icons.Default.Download, Color(0xFF4ADE80)) to { onOpenFolder(downloadsDir) },
                            Triple("Docs", Icons.Default.Description, AmoledColors.AmberGold) to { onOpenCategory(FileCategory.DOCUMENTS) }
                        )
                        val row2 = listOf(
                            Triple("Images", Icons.Default.Image, Color(0xFFF472B6)) to { onOpenCategory(FileCategory.PHOTOS) },
                            Triple("Audio", Icons.Default.AudioFile, Color(0xFF818CF8)) to { onOpenCategory(FileCategory.MUSIC) }
                        )
                        val row3 = listOf(
                            Triple("Videos", Icons.Default.VideoFile, AmoledColors.ElectricViolet) to { onOpenCategory(FileCategory.VIDEOS) },
                            Triple("Install files", Icons.Default.Android, AmoledColors.SuccessGreen) to { onOpenCategory(FileCategory.APK) }
                        )
                        val row4 = listOf(
                            Triple("ZIP / Archives", Icons.Default.FolderZip, AmoledColors.CyanHighlight) to { onOpenCategory(FileCategory.COMPRESSED) },
                            Triple("Others", Icons.Default.Category, AmoledColors.TextSecondary) to { onOpenCategory(FileCategory.OTHERS) }
                        )

                        listOf(row1, row2, row3, row4).forEach { pair ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { (meta, action) ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(onClick = action)
                                            .padding(vertical = 6.dp, horizontal = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(AmoledColors.ElevatedItem),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(meta.second, null, tint = meta.third, modifier = Modifier.size(22.dp))
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            meta.first,
                                            color = AmoledColors.TextPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Recent Files Horizontal Strip with REAL Thumbnails + Share/Details
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent files", color = AmoledColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Icon(Icons.Default.ChevronRight, null, tint = AmoledColors.TextSecondary)
                        }
                        Spacer(Modifier.height(12.dp))
                        if (recentFiles.isEmpty()) {
                            Text("No recent files found.", color = AmoledColors.TextSecondary, fontSize = 12.sp)
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(recentFiles, key = { it.absolutePath }) { file ->
                                    Column(
                                        modifier = Modifier
                                            .width(96.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(AmoledColors.ElevatedItem)
                                            .clickable { onOpenFile(file) }
                                            .padding(6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        FileThumbnailView(
                                            file = file,
                                            thumbnailEngine = thumbnailEngine,
                                            size = 82.dp,
                                            cornerRadius = 10.dp
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            file.name,
                                            color = AmoledColors.TextPrimary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            Icon(
                                                Icons.Default.Share,
                                                contentDescription = "Share",
                                                tint = AmoledColors.TextSecondary,
                                                modifier = Modifier.size(16.dp).clickable { onShareFile(file) }
                                            )
                                            Icon(
                                                Icons.Default.Info,
                                                contentDescription = "Details",
                                                tint = AmoledColors.TextSecondary,
                                                modifier = Modifier.size(16.dp).clickable { onShowProperties(file) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. Favourites Section
            item {
                SectionHeaderRow(title = "Favourites")
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        val displayFavs = if (favourites.isEmpty()) {
                            listOf(FavouriteFolderEntity(downloadsDir.absolutePath, "Download"))
                        } else favourites
                        displayFavs.forEach { fav ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenFolder(File(fav.folderPath)) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Folder, null, tint = AmoledColors.TextPrimary, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(14.dp))
                                Text(fav.label, color = AmoledColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.ChevronRight, null, tint = AmoledColors.TextSecondary)
                            }
                        }
                    }
                }
            }

            // 5. Storage Section (Internal + External USB OTG + SD Card + All Cloud Drives + Network!)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Storage & Cloud", color = AmoledColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Mount USB",
                            color = AmoledColors.CyanHighlight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onMountUsbSaf)
                        )
                        Text(
                            "Refresh",
                            color = AmoledColors.ElectricViolet,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onRefreshStorages)
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // Local + External USB / SD Drives
                        storages.forEach { vol ->
                            val pct = if (vol.totalBytes > 0) ((vol.usedBytes.toDouble() / vol.totalBytes) * 100).toInt() else 0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenFolder(File(vol.rootPath)) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = when {
                                        vol.isUsb -> Icons.Default.Usb
                                        vol.isExternal -> Icons.Default.SdStorage
                                        else -> Icons.Default.PhoneAndroid
                                    },
                                    contentDescription = null,
                                    tint = if (vol.isExternal) AmoledColors.CyanHighlight else AmoledColors.TextPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            vol.label,
                                            color = AmoledColors.TextPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (vol.totalBytes > 0) {
                                            Text(
                                                "${formatFileSize(vol.usedBytes)} / ${formatFileSize(vol.totalBytes)}",
                                                color = AmoledColors.TextSecondary,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("$pct% used", color = AmoledColors.CyanHighlight, fontSize = 12.sp)
                                        LinearProgressIndicator(
                                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                                            color = AmoledColors.CyanHighlight,
                                            trackColor = AmoledColors.ElevatedItem,
                                            modifier = Modifier.width(110.dp).height(6.dp).clip(RoundedCornerShape(4.dp))
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = AmoledColors.HairlineBorder)

                        // All Available Cloud Drives (Google Drive, OneDrive, Dropbox, TeraBox, MEGA...)
                        cloudProviders.forEach { cloud ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenCloud(cloud) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Cloud,
                                    contentDescription = null,
                                    tint = when (cloud.name) {
                                        "Google Drive" -> Color(0xFF34A853)
                                        "OneDrive" -> Color(0xFF0EA5E9)
                                        "Dropbox" -> Color(0xFF3B82F6)
                                        "MEGA Cloud" -> Color(0xFFEF4444)
                                        else -> AmoledColors.ElectricViolet
                                    },
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cloud.name, color = AmoledColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        cloud.subtitle,
                                        color = if (cloud.isInstalled) AmoledColors.CyanHighlight else AmoledColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                Icon(Icons.Default.ChevronRight, null, tint = AmoledColors.TextSecondary)
                            }
                        }

                        HorizontalDivider(color = AmoledColors.HairlineBorder)

                        // Network Storage
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenNetworkTab),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Dns, null, tint = AmoledColors.TextPrimary, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Network storage", color = AmoledColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text("SMB, NAS, FTP, SFTP, WebDAV", color = AmoledColors.TextSecondary, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = AmoledColors.TextSecondary)
                        }
                    }
                }
            }

            // 6. Utilities Section (Manage Storage, Recycle Bin, ZIP Tools, App Info & Update)
            item {
                SectionHeaderRow(title = "Utilities & Tools")
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmoledColors.CardSurface),
                    border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        UtilityRowItem(Icons.Default.PieChart, "Manage storage", "Analyze space & large files", onOpenManageStorage)
                        UtilityRowItem(Icons.Default.Delete, "Recycle bin", "Restore deleted files", onOpenRecycleBin)
                        UtilityRowItem(Icons.Default.FolderZip, "ZIP Extractor", "Browse & extract .zip archives", onOpenZipTools)
                        UtilityRowItem(Icons.Default.SystemUpdate, "App Info & Update", "Version details & check updates", onOpenAppInfo)
                    }
                }
            }
        }

        // Bottom Floating Search + AI Assistant + Upload Similar Search + Mic Bar (matching 68538.jpg + mockup!)
        Surface(
            color = AmoledColors.CardSurface,
            border = BorderStroke(1.dp, AmoledColors.HairlineBorder),
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
                .height(54.dp)
                .clickable(onClick = onOpenAiChat)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "AI", tint = AmoledColors.ElectricViolet)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Ask AI, search files...",
                    color = AmoledColors.TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onUploadSimilarSearch) {
                    Icon(Icons.Default.UploadFile, contentDescription = "Upload for similar search", tint = AmoledColors.CyanHighlight)
                }
                IconButton(onClick = onVoiceSearch) {
                    Icon(Icons.Default.Mic, contentDescription = "Speak to Search", tint = AmoledColors.TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(title: String) {
    Text(
        text = title,
        color = AmoledColors.TextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}

@Composable
private fun UtilityRowItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = AmoledColors.TextPrimary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = AmoledColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = AmoledColors.TextSecondary, fontSize = 12.sp)
        }
        Icon(Icons.Default.ChevronRight, null, tint = AmoledColors.TextSecondary)
    }
}
