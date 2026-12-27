package com.example.ui.components

import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.ui.theme.LocalThemePalette
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ResolvedSongFileInfo(
    val fileName: String,
    val folderName: String,
    val fullPath: String,
    val sizeBytes: Long?,
    val hasEmbeddedArtwork: Boolean,
    val formatLabel: String
)

@Composable
fun SongInfoDialog(
    track: Track,
    onDismiss: () -> Unit,
    onEditTags: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val palette = LocalThemePalette.current
    val isLight = palette.isLight

    var fileInfo by remember(track.id) {
        mutableStateOf(
            ResolvedSongFileInfo(
                fileName = resolveDisplayFileName(track),
                folderName = resolveFolderDisplayName(track),
                fullPath = resolveDisplayPath(track),
                sizeBytes = null,
                hasEmbeddedArtwork = !track.artworkUri.isNullOrBlank(),
                formatLabel = resolveFormatLabel(track)
            )
        )
    }

    LaunchedEffect(track.id, track.uri, track.fileName, track.folderPath) {
        fileInfo = withContext(Dispatchers.IO) {
            inspectTrackFileInfo(context, track)
        }
    }

    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val cardBg = when {
        liquidGlassEnabled && isLight -> Color.White.copy(alpha = 0.42f)
        liquidGlassEnabled -> Color.White.copy(alpha = 0.06f)
        isLight -> Color.White
        else -> Color(0xFF1F2533)
    }
    val cardBorder = when {
        liquidGlassEnabled && isLight -> Color.Black.copy(alpha = 0.09f)
        liquidGlassEnabled -> Color.White.copy(alpha = 0.14f)
        isLight -> Color.Black.copy(alpha = 0.08f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val dividerColor = if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
    val titleColor = if (isLight) Color(0xFF111318) else Color(0xFFF4F6FA)
    val mutedColor = if (isLight) Color(0xFF4F5766) else Color(0xFFB4BCCB)

    val shareSummary = remember(track, fileInfo) {
        buildSongInfoShareText(track, fileInfo)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 24.dp,
            isLightOverride = isLight,
            shadowElevation = 24.dp,
            fallbackAlphaScale = 0.90f,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("song_info_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides titleColor) {
                Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Song Info",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = titleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${track.artist} - ${track.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("song_info_close_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close Song Info",
                            tint = titleColor
                        )
                    }
                }

                HorizontalDivider(color = dividerColor)

                // Scrollable grouped cards
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Audio card
                    SongInfoGroupCard(
                        title = "Audio",
                        backgroundColor = cardBg,
                        borderColor = cardBorder,
                        labelColor = mutedColor
                    ) {
                        SongInfoField("Format", fileInfo.formatLabel, mutedColor, titleColor)
                        if (track.sampleRateHz > 0) {
                            SongInfoField("Sample rate", formatSampleRate(track.sampleRateHz), mutedColor, titleColor)
                        }
                        if (track.channels > 0) {
                            val channelText = when (track.channels) {
                                1 -> "Mono (1 ch)"
                                2 -> "Stereo (2 ch)"
                                else -> "${track.channels} ch"
                            }
                            SongInfoField("Channels", channelText, mutedColor, titleColor)
                        }
                        if (track.bitrateKbps > 0) {
                            SongInfoField("Bitrate", "${track.bitrateKbps} kbps", mutedColor, titleColor)
                        }
                        if (track.bitDepth > 0 && track.isLossless) {
                            SongInfoField("Bit depth", "${track.bitDepth}-bit", mutedColor, titleColor)
                        }
                        SongInfoField("Duration", formatDuration(track.durationMs), mutedColor, titleColor)
                    }

                    // Tags card
                    SongInfoGroupCard(
                        title = "Tags",
                        backgroundColor = cardBg,
                        borderColor = cardBorder,
                        labelColor = mutedColor
                    ) {
                        SongInfoField("Title", track.title, mutedColor, titleColor)
                        SongInfoField("Artist", track.artist, mutedColor, titleColor)
                        if (track.albumArtist.isNotBlank() &&
                            !track.albumArtist.equals(track.artist, ignoreCase = true)
                        ) {
                            SongInfoField("Album Artist", track.albumArtist, mutedColor, titleColor)
                        }
                        if (track.album.isNotBlank()) {
                            SongInfoField("Album", track.album, mutedColor, titleColor)
                        }
                        if (track.genre.isNotBlank()) {
                            SongInfoField("Genre", track.genre, mutedColor, titleColor)
                        }
                        if (track.year > 0) {
                            SongInfoField("Year", track.year.toString(), mutedColor, titleColor)
                        }
                        if (track.trackNumber > 0) {
                            SongInfoField("Track #", track.trackNumber.toString(), mutedColor, titleColor)
                        }
                        SongInfoField(
                            "Embedded artwork",
                            if (fileInfo.hasEmbeddedArtwork) "Yes" else "No",
                            mutedColor,
                            titleColor
                        )
                    }

                    // File card
                    SongInfoGroupCard(
                        title = "File",
                        backgroundColor = cardBg,
                        borderColor = cardBorder,
                        labelColor = mutedColor
                    ) {
                        SongInfoField("File name", fileInfo.fileName, mutedColor, titleColor)
                        if (fileInfo.folderName.isNotBlank()) {
                            SongInfoField("Folder", fileInfo.folderName, mutedColor, titleColor)
                        }
                        SongInfoField("Path", fileInfo.fullPath, mutedColor, titleColor)
                        SongInfoField(
                            "Size",
                            fileInfo.sizeBytes?.let(::formatFileSizeBytes) ?: if (track.isResolvableOnlineTrack && !isLocalFileUri(track.uri)) "Streaming" else "Unknown",
                            mutedColor,
                            titleColor
                        )
                    }
                }

                HorizontalDivider(color = dividerColor)

                // Bottom action bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Song Info", shareSummary))
                            Toast.makeText(context, "Song info copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("song_info_copy_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Copy song info",
                            tint = titleColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "${track.artist} - ${track.title}")
                                putExtra(Intent.EXTRA_TEXT, shareSummary)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, "Share song info"))
                            }.onFailure {
                                Toast.makeText(context, "No app available to share", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("song_info_share_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share song info",
                            tint = titleColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    if (onEditTags != null) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onEditTags()
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = cardBg,
                                contentColor = titleColor
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("song_info_edit_tags_btn")
                        ) {
                            Text("Edit tags")
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(contentColor = titleColor),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("song_info_close_btn")
                    ) {
                        Text("Close", fontWeight = FontWeight.Medium)
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SongInfoGroupCard(
    title: String,
    backgroundColor: Color,
    borderColor: Color,
    labelColor: Color,
    content: @Composable () -> Unit
) {
    Surface(
        color = backgroundColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = labelColor
            )
            content()
        }
    }
}

@Composable
private fun SongInfoField(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor.copy(alpha = 0.85f)
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor
        )
    }
}

internal fun resolveFolderDisplayName(track: Track): String {
    val cleanFolder = track.folderPath.trim().trimEnd('/')
    if (cleanFolder.isNotBlank()) {
        return cleanFolder.substringAfterLast('/').ifBlank { cleanFolder }
    }
    if (track.uri.startsWith("file://")) {
        val parent = track.uri.removePrefix("file://").substringBeforeLast('/', "")
        return parent.substringAfterLast('/').trim()
    }
    return ""
}

private fun resolveDisplayFileName(track: Track): String {
    if (track.fileName.isNotBlank()) return track.fileName
    val cleanUri = track.uri.substringBefore('?').substringBefore('#')
    val lastSeg = cleanUri.substringAfterLast('/').trim()
    if (lastSeg.isNotBlank() && !track.isUnresolvedRemoteUri) {
        return runCatching { Uri.decode(lastSeg) }.getOrDefault(lastSeg)
    }
    val ext = track.codec.name.lowercase(Locale.US)
    return "${track.artist} - ${track.title}.$ext"
}

private fun resolveDisplayPath(track: Track): String {
    val uri = track.uri.trim()
    if (uri.startsWith("file://")) {
        return runCatching { Uri.parse(uri).path }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: uri.removePrefix("file://")
    }
    if (track.folderPath.startsWith("/") && track.fileName.isNotBlank()) {
        return "${track.folderPath.trimEnd('/')}/${track.fileName}"
    }
    if (track.folderPath.startsWith("/")) {
        return track.folderPath
    }
    return uri
}

private fun resolveFormatLabel(track: Track): String {
    val ext = track.fileName.substringAfterLast('.', "").trim()
    if (ext.isNotBlank() && ext.length <= 5) {
        return ext.uppercase(Locale.US)
    }
    val uriExt = track.uri.substringBefore('?').substringAfterLast('/', "").substringAfterLast('.', "").trim()
    if (uriExt.isNotBlank() && uriExt.length <= 5 && isLocalFileUri(track.uri)) {
        return uriExt.uppercase(Locale.US)
    }
    return track.codec.label.uppercase(Locale.US)
}

private fun isLocalFileUri(uri: String): Boolean {
    val clean = uri.trim().lowercase(Locale.US)
    return clean.startsWith("file://") || clean.startsWith("content://") || clean.startsWith("/")
}

private fun formatSampleRate(sampleRateHz: Int): String {
    if (sampleRateHz <= 0) return "Unknown"
    return if (sampleRateHz % 1000 == 0) {
        "${sampleRateHz / 1000} kHz"
    } else {
        String.format(Locale.US, "%.1f kHz", sampleRateHz / 1000f)
    }
}

private fun formatFileSizeBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

private fun inspectTrackFileInfo(context: Context, track: Track): ResolvedSongFileInfo {
    val rawUri = track.uri.trim()
    var sizeBytes: Long? = null
    var fullPath = resolveDisplayPath(track)
    var fileName = resolveDisplayFileName(track)
    val folderName = resolveFolderDisplayName(track)

    // Attempt direct file lookup
    val fileCandidate: File? = when {
        rawUri.startsWith("file://") -> Uri.parse(rawUri).path?.let(::File)
        rawUri.startsWith("/") -> File(rawUri)
        track.folderPath.startsWith("/") && track.fileName.isNotBlank() -> File(track.folderPath, track.fileName)
        else -> null
    }
    if (fileCandidate != null && fileCandidate.exists()) {
        sizeBytes = fileCandidate.length().takeIf { it > 0L }
        fullPath = fileCandidate.absolutePath
        fileName = fileCandidate.name
    } else if (rawUri.startsWith("content://")) {
        val parsed = runCatching { Uri.parse(rawUri) }.getOrNull()
        if (parsed != null) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }
            if (sizeBytes == null) {
                runCatching {
                    context.contentResolver.query(
                        parsed,
                        arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DISPLAY_NAME),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                val s = cursor.getLong(sizeIdx)
                                if (s > 0L) sizeBytes = s
                            }
                            val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                            if (dataIdx >= 0 && !cursor.isNull(dataIdx)) {
                                val d = cursor.getString(dataIdx)
                                if (!d.isNullOrBlank()) fullPath = d
                            }
                            val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                            if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                                val n = cursor.getString(nameIdx)
                                if (!n.isNullOrBlank()) fileName = n
                            }
                        }
                    }
                }
            }
        }
    }

    // Check embedded artwork presence for local files
    var hasEmbeddedArt = !track.artworkUri.isNullOrBlank()
    if (isLocalFileUri(rawUri)) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                if (rawUri.startsWith("content://")) {
                    retriever.setDataSource(context, Uri.parse(rawUri))
                } else {
                    val path = if (rawUri.startsWith("file://")) Uri.parse(rawUri).path else rawUri
                    if (!path.isNullOrBlank() && File(path).exists()) {
                        retriever.setDataSource(path)
                    } else {
                        return@runCatching
                    }
                }
                val pic = retriever.embeddedPicture
                hasEmbeddedArt = pic != null && pic.isNotEmpty()
            } finally {
                retriever.release()
            }
        }
    }

    return ResolvedSongFileInfo(
        fileName = fileName,
        folderName = folderName,
        fullPath = fullPath,
        sizeBytes = sizeBytes,
        hasEmbeddedArtwork = hasEmbeddedArt,
        formatLabel = resolveFormatLabel(track)
    )
}

private fun buildSongInfoShareText(track: Track, info: ResolvedSongFileInfo): String = buildString {
    appendLine("Song Info")
    appendLine("Title: ${track.title}")
    appendLine("Artist: ${track.artist}")
    if (track.album.isNotBlank()) appendLine("Album: ${track.album}")
    appendLine("Format: ${info.formatLabel}")
    if (track.sampleRateHz > 0) appendLine("Sample rate: ${formatSampleRate(track.sampleRateHz)}")
    if (track.bitrateKbps > 0) appendLine("Bitrate: ${track.bitrateKbps} kbps")
    appendLine("Duration: ${formatDuration(track.durationMs)}")
    appendLine("File: ${info.fileName}")
    if (info.folderName.isNotBlank()) appendLine("Folder: ${info.folderName}")
    info.sizeBytes?.let { appendLine("Size: ${formatFileSizeBytes(it)}") }
}.trim()

internal fun isTrackDeletableFromMobile(track: Track): Boolean {
    val uri = track.uri.trim()
    if (track.isUnresolvedRemoteUri || uri.startsWith("http://") || uri.startsWith("https://")) {
        return false
    }
    return track.sourceType == SourceType.LOCAL || uri.startsWith("file://") || uri.startsWith("content://")
}

internal suspend fun executeDeleteFromMobile(
    context: Context,
    track: Track,
    onNeedIntentSender: (IntentSender) -> Unit,
    onDeleted: () -> Unit,
    onFailed: (String) -> Unit
) {
    val outcome = withContext(Dispatchers.IO) {
        val rawUri = track.uri.trim()
        when {
            rawUri.startsWith("content://media/") -> {
                val mediaUri = Uri.parse(rawUri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pi = runCatching {
                        MediaStore.createDeleteRequest(context.contentResolver, listOf(mediaUri))
                    }.getOrNull()
                    if (pi != null) {
                        return@withContext DeleteDispatchOutcome.NeedsPrompt(pi.intentSender)
                    }
                }
                try {
                    val deletedRows = context.contentResolver.delete(mediaUri, null, null)
                    if (deletedRows > 0) {
                        return@withContext DeleteDispatchOutcome.Deleted
                    }
                } catch (sec: SecurityException) {
                    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                        return@withContext DeleteDispatchOutcome.NeedsPrompt(sec.userAction.actionIntent.intentSender)
                    }
                }
                val direct = tryDeleteDirectFile(context, track)
                if (direct) DeleteDispatchOutcome.Deleted else DeleteDispatchOutcome.Failed("Storage permission required to delete this audio file.")
            }
            rawUri.startsWith("content://") -> {
                val docDeleted = runCatching {
                    DocumentFile.fromSingleUri(context, Uri.parse(rawUri))?.delete() == true
                }.getOrDefault(false)
                if (docDeleted || tryDeleteDirectFile(context, track)) {
                    DeleteDispatchOutcome.Deleted
                } else {
                    DeleteDispatchOutcome.Failed("Could not delete file from selected folder.")
                }
            }
            else -> {
                if (tryDeleteDirectFile(context, track)) {
                    DeleteDispatchOutcome.Deleted
                } else {
                    DeleteDispatchOutcome.Failed("Could not delete file on device storage.")
                }
            }
        }
    }

    when (outcome) {
        is DeleteDispatchOutcome.NeedsPrompt -> onNeedIntentSender(outcome.intentSender)
        DeleteDispatchOutcome.Deleted -> onDeleted()
        is DeleteDispatchOutcome.Failed -> onFailed(outcome.reason)
    }
}

private sealed interface DeleteDispatchOutcome {
    data object Deleted : DeleteDispatchOutcome
    data class NeedsPrompt(val intentSender: IntentSender) : DeleteDispatchOutcome
    data class Failed(val reason: String) : DeleteDispatchOutcome
}

private fun tryDeleteDirectFile(context: Context, track: Track): Boolean {
    val fileCandidates = buildList {
        if (track.uri.startsWith("file://")) {
            Uri.parse(track.uri).path?.let { add(File(it)) }
        }
        if (track.folderPath.startsWith("/") && track.fileName.isNotBlank()) {
            add(File(track.folderPath, track.fileName))
        }
    }.distinctBy { it.absolutePath }

    var deletedAny = false
    for (file in fileCandidates) {
        if (!file.exists()) {
            deletedAny = true
        } else if (file.delete()) {
            deletedAny = true
            val metaSidecar = File("${file.absolutePath}.meta.txt")
            if (metaSidecar.exists()) {
                runCatching { metaSidecar.delete() }
            }
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            }
        }
    }
    return deletedAny
}
