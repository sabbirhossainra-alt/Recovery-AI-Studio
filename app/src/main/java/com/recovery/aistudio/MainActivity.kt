package com.recovery.aistudio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class VideoClipSegment(
    val id: Int,
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val speed: Float = 1.0f
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(500L)
}

data class CaptionItem(
    val id: Int,
    val text: String,
    val atMs: Long
)

data class EditorProject(
    val id: Int,
    val title: String,
    val ratio: String,
    val videoUri: String = "",
    val videoName: String = "",
    val videoDurationMs: Long = 30_000L,
    val audioUri: String = "",
    val audioName: String = "",
    val clips: List<VideoClipSegment> = emptyList(),
    val captions: List<CaptionItem> = emptyList()
)

private val bg = Color(0xFF090B10)
private val panel = Color(0xFF141822)
private val panelLight = Color(0xFF1E2433)
private val accent = Color(0xFF8B5CF6)
private val clipColor = Color(0xFF283552)
private val clipSelected = Color(0xFF3E2A78)
private val audioColor = Color(0xFF173B3A)
private val captionColor = Color(0xFF473317)
private val muted = Color(0xFF949BB0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RecoveryCapCutStudio() }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val tenth = ((ms % 1000L) / 100L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d.%d", min, sec, tenth)
}

private fun queryFileName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "media_file"
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) {
            val n = c.getString(idx)
            if (!n.isNullOrBlank()) name = n
        }
    }
    return name
}

private fun saveProjects(context: Context, list: List<EditorProject>) {
    val arr = JSONArray()
    list.forEach { p ->
        val clipsArr = JSONArray()
        p.clips.forEach { cl ->
            clipsArr.put(JSONObject().apply {
                put("id", cl.id)
                put("label", cl.label)
                put("startMs", cl.startMs)
                put("endMs", cl.endMs)
                put("speed", cl.speed.toDouble())
            })
        }
        val capArr = JSONArray()
        p.captions.forEach { cp ->
            capArr.put(JSONObject().apply {
                put("id", cp.id)
                put("text", cp.text)
                put("atMs", cp.atMs)
            })
        }
        arr.put(JSONObject().apply {
            put("id", p.id)
            put("title", p.title)
            put("ratio", p.ratio)
            put("videoUri", p.videoUri)
            put("videoName", p.videoName)
            put("videoDurationMs", p.videoDurationMs)
            put("audioUri", p.audioUri)
            put("audioName", p.audioName)
            put("clips", clipsArr)
            put("captions", capArr)
        })
    }
    context.getSharedPreferences("recovery_editor_v4", Context.MODE_PRIVATE)
        .edit().putString("projects", arr.toString()).apply()
}

private fun loadProjects(context: Context): List<EditorProject> {
    val raw = context.getSharedPreferences("recovery_editor_v4", Context.MODE_PRIVATE)
        .getString("projects", null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val dur = o.optLong("videoDurationMs", 30_000L).coerceAtLeast(3_000L)
            val clipsList = mutableListOf<VideoClipSegment>()
            val cArr = o.optJSONArray("clips")
            if (cArr != null) {
                for (j in 0 until cArr.length()) {
                    val co = cArr.optJSONObject(j) ?: continue
                    clipsList.add(
                        VideoClipSegment(
                            id = co.optInt("id", j + 1),
                            label = co.optString("label", "Clip ${j + 1}"),
                            startMs = co.optLong("startMs", 0L),
                            endMs = co.optLong("endMs", dur),
                            speed = co.optDouble("speed", 1.0).toFloat()
                        )
                    )
                }
            }
            if (clipsList.isEmpty()) {
                clipsList.add(VideoClipSegment(1, "Main Clip", 0L, dur, 1.0f))
            }
            val capsList = mutableListOf<CaptionItem>()
            val capArr = o.optJSONArray("captions")
            if (capArr != null) {
                for (k in 0 until capArr.length()) {
                    val cpo = capArr.optJSONObject(k) ?: continue
                    capsList.add(
                        CaptionItem(
                            id = cpo.optInt("id", k + 1),
                            text = cpo.optString("text", ""),
                            atMs = cpo.optLong("atMs", 0L)
                        )
                    )
                }
            }
            EditorProject(
                id = o.optInt("id", i + 1),
                title = o.optString("title", "Recap Edit"),
                ratio = o.optString("ratio", "16:9"),
                videoUri = o.optString("videoUri", ""),
                videoName = o.optString("videoName", ""),
                videoDurationMs = dur,
                audioUri = o.optString("audioUri", ""),
                audioName = o.optString("audioName", ""),
                clips = clipsList,
                captions = capsList
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@Composable
fun RecoveryCapCutStudio() {
    val context = LocalContext.current
    var projects by remember { mutableStateOf(loadProjects(context)) }
    var activeProjectId by remember { mutableStateOf<Int?>(null) }

    fun persist(updated: List<EditorProject>) {
        projects = updated
        saveProjects(context, updated)
    }

    val currentProject = projects.find { it.id == activeProjectId }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = bg,
            surface = panel,
            primary = accent,
            onPrimary = Color.White,
            onSurface = Color.White
        )
    ) {
        if (currentProject != null) {
            CapCutTimelineEditor(
                project = currentProject,
                onExit = { activeProjectId = null },
                onUpdateProject = { updatedProj ->
                    persist(projects.map { if (it.id == updatedProj.id) updatedProj else it })
                }
            )
        } else {
            ProjectHubScreen(
                projects = projects,
                onCreateNew = { title, ratio ->
                    val nextId = (projects.maxOfOrNull { it.id } ?: 0) + 1
                    val defaultDur = 30_000L
                    val proj = EditorProject(
                        id = nextId,
                        title = title.ifBlank { "Recap Project $nextId" },
                        ratio = ratio,
                        videoDurationMs = defaultDur,
                        clips = listOf(VideoClipSegment(1, "Clip 1", 0L, defaultDur, 1.0f))
                    )
                    persist(listOf(proj) + projects)
                    activeProjectId = nextId
                },
                onOpenProject = { id -> activeProjectId = id },
                onDeleteProject = { id -> persist(projects.filterNot { it.id == id }) }
            )
        }
    }
}

@Composable
fun ProjectHubScreen(
    projects: List<EditorProject>,
    onCreateNew: (String, String) -> Unit,
    onOpenProject: (Int) -> Unit,
    onDeleteProject: (Int) -> Unit
) {
    var newTitle by remember { mutableStateOf("") }
    var newRatio by remember { mutableStateOf("16:9") }
    var showNewDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("RECOVERY", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("CAPCUT-STYLE EDITOR", color = accent, fontSize = 10.sp, letterSpacing = 3.sp)
            }
            Button(
                onClick = {
                    newTitle = ""
                    showNewDialog = true
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                Text("+ New Edit", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(panel)
                .clickable {
                    newTitle = ""
                    showNewDialog = true
                }
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("▶  OPEN TIMELINE STUDIO", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                Text("Multi-track video · Split · Speed · Captions · Export", color = muted, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("PROJECTS (${projects.size})", color = muted, fontSize = 11.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))

        if (projects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(panel)
                    .padding(18.dp)
            ) {
                Text("No edit projects yet. Tap '+ New Edit' to open the timeline.", color = muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(projects, key = { it.id }) { p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(panel)
                            .clickable { onOpenProject(p.id) }
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "${p.ratio}  •  ${p.clips.size} clips  •  ${p.captions.size} captions",
                                color = muted,
                                fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = { onDeleteProject(p.id) }) {
                            Text("Delete", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        Text(
            "RECOVERY AI STUDIO  •  BUILD 004",
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
            color = Color(0xFF555D70),
            fontSize = 10.sp
        )
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            containerColor = panel,
            title = { Text("New Video Edit", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Edit Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("16:9", "9:16").forEach { r ->
                            FilterChip(
                                selected = newRatio == r,
                                onClick = { newRatio = r },
                                label = { Text(r) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showNewDialog = false
                    onCreateNew(newTitle.trim(), newRatio)
                }) {
                    Text("Open Editor", color = accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) {
                    Text("Cancel", color = muted)
                }
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun CapCutTimelineEditor(
    project: EditorProject,
    onExit: () -> Unit,
    onUpdateProject: (EditorProject) -> Unit
) {
    val context = LocalContext.current

    var ratio by remember(project.id) { mutableStateOf(project.ratio) }
    var videoUriStr by remember(project.id) { mutableStateOf(project.videoUri) }
    var videoName by remember(project.id) { mutableStateOf(project.videoName) }
    var durationMs by remember(project.id) { mutableStateOf(project.videoDurationMs.coerceAtLeast(5_000L)) }
    var audioUriStr by remember(project.id) { mutableStateOf(project.audioUri) }
    var audioName by remember(project.id) { mutableStateOf(project.audioName) }
    var clips by remember(project.id) { mutableStateOf(project.clips) }
    var captions by remember(project.id) { mutableStateOf(project.captions) }

    var selectedClipId by remember(project.id) { mutableStateOf(project.clips.firstOrNull()?.id) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Ready to edit") }
    var isExporting by remember { mutableStateOf(false) }

    var showCaptionDialog by remember { mutableStateOf(false) }
    var draftCaption by remember { mutableStateOf("") }
    var showSpeedDialog by remember { mutableStateOf(false) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build()
    }

    DisposableEffect(Unit) {
        onDispose {
            exoPlayer.release()
        }
    }

    LaunchedEffect(videoUriStr) {
        if (videoUriStr.isNotBlank()) {
            try {
                val uri = Uri.parse(videoUriStr)
                exoPlayer.setMediaItem(MediaItem.fromUri(uri))
                exoPlayer.prepare()
            } catch (_: Exception) {
                statusText = "Could not load video URI"
            }
        }
    }

    LaunchedEffect(isPlaying) {
        exoPlayer.playWhenReady = isPlaying
        while (isPlaying) {
            val realDur = exoPlayer.duration
            if (realDur > 1000L && realDur != durationMs) {
                durationMs = realDur
                if (clips.size == 1 && clips.first().startMs == 0L) {
                    clips = listOf(clips.first().copy(endMs = realDur))
                }
            }
            playheadMs = if (videoUriStr.isNotBlank() && exoPlayer.currentPosition >= 0L) {
                exoPlayer.currentPosition.coerceAtMost(durationMs)
            } else {
                (playheadMs + 100L).let { if (it > durationMs) 0L else it }
            }
            if (videoUriStr.isNotBlank() && exoPlayer.playbackState == Player.STATE_ENDED) {
                isPlaying = false
                playheadMs = 0L
                exoPlayer.seekTo(0L)
            }
            kotlinx.coroutines.delay(100L)
        }
    }

    fun syncSave(
        newRatio: String = ratio,
        newClips: List<VideoClipSegment> = clips,
        newCaptions: List<CaptionItem> = captions,
        newVideoUri: String = videoUriStr,
        newVideoName: String = videoName,
        newDuration: Long = durationMs,
        newAudioUri: String = audioUriStr,
        newAudioName: String = audioName
    ) {
        onUpdateProject(
            project.copy(
                ratio = newRatio,
                videoUri = newVideoUri,
                videoName = newVideoName,
                videoDurationMs = newDuration,
                audioUri = newAudioUri,
                audioName = newAudioName,
                clips = newClips,
                captions = newCaptions
            )
        )
    }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryFileName(context, uri)
            videoUriStr = uri.toString()
            videoName = name
            playheadMs = 0L
            val freshClip = listOf(VideoClipSegment(1, name, 0L, durationMs, 1.0f))
            clips = freshClip
            selectedClipId = 1
            syncSave(
                newVideoUri = uri.toString(),
                newVideoName = name,
                newClips = freshClip
            )
            statusText = "Loaded video: $name"
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryFileName(context, uri)
            audioUriStr = uri.toString()
            audioName = name
            syncSave(newAudioUri = uri.toString(), newAudioName = name)
            statusText = "Added audio track: $name"
        }
    }

    fun exportEditedVideo() {
        if (videoUriStr.isBlank()) {
            statusText = "Select a video first to export MP4"
            return
        }
        if (isExporting) return
        isExporting = true
        statusText = "Exporting MP4..."

        val targetClip = clips.find { it.id == selectedClipId } ?: clips.first()
        val outFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")

        val speedEffect = if (targetClip.speed != 1.0f) {
            Effects(emptyList(), listOf(SpeedChangeEffect(targetClip.speed)))
        } else {
            Effects.EMPTY
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(videoUriStr))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(targetClip.startMs)
                    .setEndPositionMs(targetClip.endMs)
                    .build()
            )
            .build()

        val editedItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(speedEffect)
            .build()

        val sequence = EditedMediaItemSequence(listOf(editedItem))
        val composition = Composition.Builder(listOf(sequence)).build()

        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    isExporting = false
                    try {
                        val fileName = "Recovery_${project.title.replace(" ", "_")}_${System.currentTimeMillis()}.mp4"
                        val values = ContentValues().apply {
                            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/RecoveryAIStudio")
                            }
                        }
                        val resolver = context.contentResolver
                        val destUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        if (destUri != null) {
                            resolver.openOutputStream(destUri)?.use { out ->
                                FileInputStream(outFile).use { input -> input.copyTo(out) }
                            }
                        }
                        outFile.delete()
                        statusText = "Exported to Movies/RecoveryAIStudio: $fileName"
                    } catch (_: Exception) {
                        statusText = "Rendered temp MP4, saving to gallery failed"
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    isExporting = false
                    outFile.delete()
                    statusText = "Export error: ${exportException.errorCodeName}"
                }
            })
            .build()

        transformer.start(composition, outFile.absolutePath)
    }

    val activeCaption = captions.lastOrNull { it.atMs <= playheadMs && playheadMs <= it.atMs + 4000L }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar (CapCut style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(panel)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                isPlaying = false
                syncSave()
                onExit()
            }) {
                Text("← Projects", color = Color.White, fontWeight = FontWeight.SemiBold)
            }

            Text(
                project.title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = panelLight,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable {
                        ratio = if (ratio == "16:9") "9:16" else "16:9"
                        syncSave(newRatio = ratio)
                    }
                ) {
                    Text(
                        ratio,
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }

                Button(
                    onClick = { exportEditedVideo() },
                    enabled = !isExporting,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Text(
                        if (isExporting) "..." else "Export",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Preview Area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.15f)
                .background(Color.Black)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            val previewBoxModifier = if (ratio == "9:16") {
                Modifier.fillMaxHeight().aspectRatio(9f / 16f)
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            }

            Box(
                modifier = previewBoxModifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(panel),
                contentAlignment = Alignment.Center
            ) {
                if (videoUriStr.isNotBlank()) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                            }
                        },
                        update = { view -> view.player = exoPlayer },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No Video in Timeline", color = muted, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { videoPicker.launch("video/*") }) {
                            Text("+ Import Video", color = accent)
                        }
                    }
                }

                if (activeCaption != null) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
                    ) {
                        Text(
                            activeCaption.text,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Transport & Timecode Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(panel)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${formatTime(playheadMs)} / ${formatTime(durationMs)}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isPlaying) "⏸ Pause" else "▶ Play",
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(panelLight)
                        .clickable {
                            val nextPlay = !isPlaying
                            if (nextPlay && videoUriStr.isNotBlank()) {
                                exoPlayer.seekTo(playheadMs)
                            }
                            isPlaying = nextPlay
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Scrubber Slider
        Slider(
            value = if (durationMs > 0L) (playheadMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
            onValueChange = { frac ->
                isPlaying = false
                val target = (frac * durationMs).toLong()
                playheadMs = target
                if (videoUriStr.isNotBlank()) exoPlayer.seekTo(target)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        )

        // Multi-Track Timeline (Video, Audio, Captions)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.95f)
                .background(panel)
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("VIDEO TRACK", color = muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                clips.forEach { clip ->
                    val isSel = clip.id == selectedClipId
                    val widthDp = ((clip.durationMs / 1000f) * 14f).coerceIn(84f, 240f).dp
                    Column(
                        modifier = Modifier
                            .width(widthDp)
                            .height(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) clipSelected else clipColor)
                            .border(
                                width = if (isSel) 2.dp else 1.dp,
                                color = if (isSel) accent else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                selectedClipId = clip.id
                                playheadMs = clip.startMs
                                if (videoUriStr.isNotBlank()) exoPlayer.seekTo(clip.startMs)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            clip.label,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${clip.speed}x • ${formatTime(clip.durationMs)}",
                            color = muted,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            Text("VOICE / AUDIO TRACK", color = muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(audioColor)
                    .clickable { audioPicker.launch("audio/*") }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (audioName.isNotBlank()) "♪ $audioName" else "+ Tap to attach Voiceover / BGM",
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text("TEXT / CAPTIONS (${captions.size})", color = muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (captions.isEmpty()) {
                    Text("No captions yet", color = muted, fontSize = 11.sp)
                } else {
                    captions.forEach { cap ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(captionColor)
                                .clickable {
                                    playheadMs = cap.atMs
                                    if (videoUriStr.isNotBlank()) exoPlayer.seekTo(cap.atMs)
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "[${formatTime(cap.atMs)}] ${cap.text}",
                                color = Color.White,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "✕",
                                color = muted,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable {
                                    val updated = captions.filterNot { it.id == cap.id }
                                    captions = updated
                                    syncSave(newCaptions = updated)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Status Line
        Text(
            statusText,
            color = accent,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )

        // Bottom CapCut Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(panelLight)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorToolBtn("＋", "Media") { videoPicker.launch("video/*") }
            EditorToolBtn("✂", "Split") {
                val target = clips.find { it.id == selectedClipId } ?: clips.firstOrNull()
                if (target != null && playheadMs > target.startMs + 400L && playheadMs < target.endMs - 400L) {
                    val nextId = (clips.maxOfOrNull { it.id } ?: 0) + 1
                    val left = target.copy(endMs = playheadMs)
                    val right = VideoClipSegment(
                        id = nextId,
                        label = "${target.label} (2)",
                        startMs = playheadMs,
                        endMs = target.endMs,
                        speed = target.speed
                    )
                    val idx = clips.indexOfFirst { it.id == target.id }
                    val updated = clips.toMutableList().apply {
                        set(idx, left)
                        add(idx + 1, right)
                    }
                    clips = updated
                    selectedClipId = nextId
                    syncSave(newClips = updated)
                    statusText = "Split clip at ${formatTime(playheadMs)}"
                } else {
                    statusText = "Move playhead inside a clip to split"
                }
            }
            EditorToolBtn("⚡", "Speed") { showSpeedDialog = true }
            EditorToolBtn("T", "Text") {
                draftCaption = ""
                showCaptionDialog = true
            }
            EditorToolBtn("♪", "Audio") { audioPicker.launch("audio/*") }
            EditorToolBtn("🗑", "Delete") {
                if (clips.size > 1) {
                    val targetId = selectedClipId ?: clips.first().id
                    val updated = clips.filterNot { it.id == targetId }
                    clips = updated
                    selectedClipId = updated.first().id
                    syncSave(newClips = updated)
                    statusText = "Clip deleted"
                } else {
                    statusText = "At least one clip must stay on track"
                }
            }
        }
    }

    if (showCaptionDialog) {
        AlertDialog(
            onDismissRequest = { showCaptionDialog = false },
            containerColor = panel,
            title = { Text("Add Caption at ${formatTime(playheadMs)}", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = draftCaption,
                    onValueChange = { draftCaption = it },
                    label = { Text("Recap subtitle / hook text") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (draftCaption.isNotBlank()) {
                        val nextId = (captions.maxOfOrNull { it.id } ?: 0) + 1
                        val updated = captions + CaptionItem(nextId, draftCaption.trim(), playheadMs)
                        captions = updated
                        syncSave(newCaptions = updated)
                        statusText = "Caption added"
                    }
                    showCaptionDialog = false
                }) {
                    Text("Add", color = accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCaptionDialog = false }) {
                    Text("Cancel", color = muted)
                }
            }
        )
    }

    if (showSpeedDialog) {
        val target = clips.find { it.id == selectedClipId } ?: clips.firstOrNull()
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = panel,
            title = { Text("Clip Speed", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spVal ->
                        val isCurr = target?.speed == spVal
                        FilterChip(
                            selected = isCurr,
                            onClick = {
                                if (target != null) {
                                    val updated = clips.map {
                                        if (it.id == target.id) it.copy(speed = spVal) else it
                                    }
                                    clips = updated
                                    syncSave(newClips = updated)
                                    statusText = "Speed set to ${spVal}x"
                                }
                                showSpeedDialog = false
                            },
                            label = { Text("${spVal}x") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text("Close", color = accent)
                }
            }
        )
    }
}

@Composable
private fun EditorToolBtn(
    symbol: String,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(symbol, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(label, color = muted, fontSize = 11.sp)
    }
}
