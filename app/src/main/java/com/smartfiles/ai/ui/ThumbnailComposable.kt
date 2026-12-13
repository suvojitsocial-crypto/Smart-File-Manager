package com.smartfiles.ai.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartfiles.ai.engine.FileCategory
import com.smartfiles.ai.engine.ThumbnailEngine
import java.io.File

@Composable
fun FileThumbnailView(
    file: File,
    thumbnailEngine: ThumbnailEngine,
    isLocked: Boolean = false,
    size: Dp = 48.dp,
    cornerRadius: Dp = 12.dp
) {
    var bitmap by remember(file.absolutePath, file.lastModified()) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.absolutePath, file.lastModified()) {
        if (!file.isDirectory && !isLocked) {
            bitmap = thumbnailEngine.getThumbnail(file)
        }
    }

    val ext = file.extension.lowercase()
    val (bgColor, iconTint, icon) = when {
        isLocked -> Triple(Color(0xFF3B1519), AmoledColors.DangerRed, Icons.Default.Lock)
        file.isDirectory -> Triple(Color(0xFF231D3A), AmoledColors.ElectricViolet, Icons.Default.Folder)
        ext in FileCategory.PHOTOS.extensions -> Triple(Color(0xFF2E1A2B), Color(0xFFF472B6), Icons.Default.Image)
        ext in FileCategory.VIDEOS.extensions -> Triple(Color(0xFF221A3B), Color(0xFFA78BFA), Icons.Default.VideoFile)
        ext in FileCategory.MUSIC.extensions -> Triple(Color(0xFF3A1A1E), Color(0xFFFB7185), Icons.Default.AudioFile)
        ext in FileCategory.DOCUMENTS.extensions -> Triple(Color(0xFF332613), AmoledColors.AmberGold, Icons.Default.Description)
        ext in FileCategory.COMPRESSED.extensions -> Triple(Color(0xFF152C38), AmoledColors.CyanHighlight, Icons.Default.FolderZip)
        ext in FileCategory.APK.extensions -> Triple(Color(0xFF122E21), AmoledColors.SuccessGreen, Icons.Default.Android)
        else -> Triple(AmoledColors.ElevatedItem, AmoledColors.TextSecondary, Icons.Default.InsertDriveFile)
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(size * 0.52f))
        }
    }
}
