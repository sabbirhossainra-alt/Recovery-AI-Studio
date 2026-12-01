package com.recovery.aistudio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import org.json.JSONArray
import org.json.JSONObject

data class SceneBeat(
    val timeTag: String,
    val note: String
)

data class VideoProject(
    val id: Int,
    val title: String,
    val category: String,
    val pacing: String,
    val aspectRatio: String,
    val hookLine: String = "",
    val scriptNotes: String = "",
    val videoName: String = "",
    val audioName: String = "",
    val autoCutSummary: String = "Not configured",
    val audioTraceSummary: String = "Not configured",
    val scenes: List<SceneBeat> = emptyList()
)

private val bg = Color(0xFF090B10)
private val panel = Color(0xFF151923)
private val panelSoft = Color(0xFF1D2332)
private val accent = Color(0xFF8B5CF6)
private val accentSoft = Color(0xFF2B1F4A)
private val muted = Color(0xFF9299AA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RecoveryStudioApp() }
    }
}

private fun queryFileName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "selected_media"
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) {
            val display = cursor.getString(idx)
            if (!display.isNullOrBlank()) name = display
        }
    }
    return name
}

private fun saveProjectsToPrefs(context: Context, projects: List<VideoProject>) {
    val arr = JSONArray()
    projects.forEach { p ->
        val obj = JSONObject().apply {
            put("id", p.id)
            put("title", p.title)
            put("category", p.category)
            put("pacing", p.pacing)
            put("aspectRatio", p.aspectRatio)
            put("hookLine", p.hookLine)
            put("scriptNotes", p.scriptNotes)
            put("videoName", p.videoName)
            put("audioName", p.audioName)
            put("autoCutSummary", p.autoCutSummary)
            put("audioTraceSummary", p.audioTraceSummary)
            val scArr = JSONArray()
            p.scenes.forEach { s ->
                scArr.put(JSONObject().apply {
                    put("timeTag", s.timeTag)
                    put("note", s.note)
                })
            }
            put("scenes", scArr)
        }
        arr.put(obj)
    }
    context.getSharedPreferences("recovery_ai_studio_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("projects_json", arr.toString())
        .apply()
}

private fun loadProjectsFromPrefs(context: Context): List<VideoProject> {
    val raw = context.getSharedPreferences("recovery_ai_studio_prefs", Context.MODE_PRIVATE)
        .getString("projects_json", null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val scList = mutableListOf<SceneBeat>()
            val scArr = o.optJSONArray("scenes")
            if (scArr != null) {
                for (j in 0 until scArr.length()) {
                    val sObj = scArr.optJSONObject(j)
                    if (sObj != null) {
                        scList.add(
                            SceneBeat(
                                timeTag = sObj.optString("timeTag", "00:00"),
                                note = sObj.optString("note", "")
                            )
                        )
                    }
                }
            }
            VideoProject(
                id = o.optInt("id", i + 1),
                title = o.optString("title", "Untitled Recap"),
                category = o.optString("category", "Movie Recap"),
                pacing = o.optString("pacing", "Slow-Burn Tension"),
                aspectRatio = o.optString("aspectRatio", "16:9"),
                hookLine = o.optString("hookLine", ""),
                scriptNotes = o.optString("scriptNotes", ""),
                videoName = o.optString("videoName", ""),
                audioName = o.optString("audioName", ""),
                autoCutSummary = o.optString("autoCutSummary", "Not configured"),
                audioTraceSummary = o.optString("audioTraceSummary", "Not configured"),
                scenes = scList
            )
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecoveryStudioApp() {
    val context = LocalContext.current
    var projects by remember { mutableStateOf(loadProjectsFromPrefs(context)) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf<String?>(null) }
    var editingProjectId by remember { mutableStateOf<Int?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    var draftTitle by remember { mutableStateOf("") }
    var draftHook by remember { mutableStateOf("") }
    var draftCategory by remember { mutableStateOf("Movie Recap") }
    var draftPacing by remember { mutableStateOf("Slow-Burn Tension") }
    var draftRatio by remember { mutableStateOf("16:9") }
    var draftVideoName by remember { mutableStateOf("") }
    var draftAudioName by remember { mutableStateOf("") }

    fun updateAndPersist(newList: List<VideoProject>, message: String? = null) {
        projects = newList
        saveProjectsToPrefs(context, newList)
        if (message != null) statusBanner = message
    }

    val createVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            draftVideoName = queryFileName(context, uri)
            statusBanner = "Video selected: $draftVideoName"
        }
    }

    val createAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            draftAudioName = queryFileName(context, uri)
            statusBanner = "Voice/Audio selected: $draftAudioName"
        }
    }

    val activeProject = projects.find { it.id == editingProjectId }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = bg,
            surface = panel,
            primary = accent,
            onPrimary = Color.White,
            onSurface = Color.White
        )
    ) {
        if (activeProject != null) {
            ProjectWorkspaceScreen(
                project = activeProject,
                onBack = { editingProjectId = null },
                onSaveProject = { updated ->
                    updateAndPersist(
                        projects.map { if (it.id == updated.id) updated else it },
                        "Saved \"${updated.title}\""
                    )
                },
                onDeleteProject = { targetId ->
                    updateAndPersist(
                        projects.filterNot { it.id == targetId },
                        "Project removed"
                    )
                    editingProjectId = null
                },
                onOpenTool = { tool -> activeTool = tool }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "RECOVERY",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            "AI STUDIO",
                            color = accent,
                            fontSize = 11.sp,
                            letterSpacing = 4.sp
                        )
                    }
                    Surface(
                        color = panel,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            "✦  RECAP SUITE",
                            color = muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                statusBanner?.let { msg ->
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(accentSoft)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            msg,
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "✕",
                            color = muted,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .clickable { statusBanner = null }
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    "Your creative space",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Build sharp movie recaps, voice beats & scene flow.",
                    color = muted,
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(14.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(panel)
                        .clickable {
                            draftTitle = ""
                            draftHook = ""
                            draftVideoName = ""
                            draftAudioName = ""
                            showCreateSheet = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("✦", color = accent, fontSize = 30.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "START A NEW RECAP PROJECT",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            "Footage · Voiceover · Hook · Ratio",
                            color = muted,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        draftTitle = ""
                        draftHook = ""
                        draftVideoName = ""
                        draftAudioName = ""
                        showCreateSheet = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Text(
                        "+   Create Project",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(Modifier.height(20.dp))

                Text(
                    "AI TOOLS",
                    color = muted,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ToolCard("✂", "Auto Cut", Modifier.weight(1f)) {
                        activeTool = "Auto Cut"
                    }
                    ToolCard("♫", "Audio Trace", Modifier.weight(1f)) {
                        activeTool = "Audio Trace"
                    }
                    ToolCard("◈", "Scene Match", Modifier.weight(1f)) {
                        activeTool = "Scene Match"
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    "RECENT PROJECTS (${projects.size})",
                    color = muted,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp
                )
                Spacer(Modifier.height(8.dp))

                if (projects.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(panel)
                            .padding(16.dp)
                    ) {
                        Text(
                            "No projects yet — tap Create Project to start",
                            color = muted,
                            fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.weight(1f))
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(projects, key = { it.id }) { proj ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(panel)
                                    .clickable { editingProjectId = proj.id }
                                    .padding(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        proj.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        proj.aspectRatio,
                                        color = accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${proj.category}  •  ${proj.pacing}  •  ${proj.scenes.size} scenes",
                                    color = muted,
                                    fontSize = 12.sp
                                )
                                if (proj.videoName.isNotBlank() || proj.audioName.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        listOfNotNull(
                                            proj.videoName.takeIf { it.isNotBlank() }?.let { "🎬 $it" },
                                            proj.audioName.takeIf { it.isNotBlank() }?.let { "🎙 $it" }
                                        ).joinToString("   "),
                                        color = Color(0xFFB7C0D6),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    "RECOVERY AI STUDIO  •  BUILD 003",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = Color(0xFF555D70),
                    fontSize = 10.sp
                )
            }
        }

        if (showCreateSheet) {
            ModalBottomSheet(
                onDismissRequest = { showCreateSheet = false },
                containerColor = panel
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Create Recap Project",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("Project Title") },
                        placeholder = { Text("e.g. Survival Thriller Recap") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftHook,
                        onValueChange = { draftHook = it },
                        label = { Text("Opening Hook Line (Optional)") },
                        placeholder = { Text("First 5-second curiosity hook...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Format & Pacing", color = muted, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Movie Recap", "Scene Breakdown", "Horror/Suspense").forEach { cat ->
                            FilterChip(
                                selected = draftCategory == cat,
                                onClick = { draftCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Slow-Burn Tension", "Fast Recap").forEach { pace ->
                            FilterChip(
                                selected = draftPacing == pace,
                                onClick = { draftPacing = pace },
                                label = { Text(pace) }
                            )
                        }
                        listOf("16:9", "9:16").forEach { ratio ->
                            FilterChip(
                                selected = draftRatio == ratio,
                                onClick = { draftRatio = ratio },
                                label = { Text(ratio) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { createVideoPicker.launch("video/*") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (draftVideoName.isBlank()) "+ Video" else "🎬 Picked",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { createAudioPicker.launch("audio/*") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (draftAudioName.isBlank()) "+ Voice/Audio" else "🎙 Picked",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (draftVideoName.isNotBlank() || draftAudioName.isNotBlank()) {
                        Text(
                            listOfNotNull(
                                draftVideoName.takeIf { it.isNotBlank() }?.let { "Video: $it" },
                                draftAudioName.takeIf { it.isNotBlank() }?.let { "Audio: $it" }
                            ).joinToString("\n"),
                            color = muted,
                            fontSize = 11.sp
                        )
                    }

                    Button(
                        onClick = {
                            val finalTitle = draftTitle.trim().ifEmpty {
                                "Recap Project ${projects.size + 1}"
                            }
                            val nextId = (projects.maxOfOrNull { it.id } ?: 0) + 1
                            val created = VideoProject(
                                id = nextId,
                                title = finalTitle,
                                category = draftCategory,
                                pacing = draftPacing,
                                aspectRatio = draftRatio,
                                hookLine = draftHook.trim(),
                                videoName = draftVideoName,
                                audioName = draftAudioName,
                                scenes = listOf(
                                    SceneBeat("00:00", draftHook.trim().ifEmpty { "Cold hook & premise setup" }),
                                    SceneBeat("00:35", "Inciting incident & turning point")
                                )
                            )
                            updateAndPersist(
                                listOf(created) + projects,
                                "Created \"$finalTitle\""
                            )
                            showCreateSheet = false
                            editingProjectId = nextId
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        Text("Create & Open Studio", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

        activeTool?.let { toolName ->
            ToolConfiguratorDialog(
                toolName = toolName,
                targetProject = activeProject ?: projects.firstOrNull(),
                onDismiss = { activeTool = null },
                onApplyToProject = { projId, summary, newSceneNote ->
                    updateAndPersist(
                        projects.map { p ->
                            if (p.id != projId) p else {
                                val updatedScenes = if (newSceneNote != null) {
                                    val nextTime = String.format("%02d:00", p.scenes.size + 1)
                                    p.scenes + SceneBeat(nextTime, newSceneNote)
                                } else p.scenes
                                when (toolName) {
                                    "Auto Cut" -> p.copy(autoCutSummary = summary, scenes = updatedScenes)
                                    "Audio Trace" -> p.copy(audioTraceSummary = summary, scenes = updatedScenes)
                                    else -> p.copy(scenes = updatedScenes)
                                }
                            }
                        },
                        "$toolName applied: $summary"
                    )
                    activeTool = null
                }
            )
        }
    }
}

@Composable
fun ToolConfiguratorDialog(
    toolName: String,
    targetProject: VideoProject?,
    onDismiss: () -> Unit,
    onApplyToProject: (projectId: Int, summary: String, newSceneNote: String?) -> Unit
) {
    var silenceSec by remember { mutableStateOf("1.2s") }
    var voiceBoost by remember { mutableStateOf("Voice +6dB / BGM -14dB") }
    var sceneCue by remember { mutableStateOf("Key plot reveal & reaction shot") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = panel,
        title = {
            Text(toolName, color = Color.White, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (toolName) {
                    "Auto Cut" -> {
                        Text(
                            "Select pause/dead-air trim threshold for tight recap rhythm:",
                            color = muted,
                            fontSize = 13.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("0.8s", "1.2s", "2.0s").forEach { opt ->
                                FilterChip(
                                    selected = silenceSec == opt,
                                    onClick = { silenceSec = opt },
                                    label = { Text(opt) }
                                )
                            }
                        }
                    }
                    "Audio Trace" -> {
                        Text(
                            "Choose narration clarity & background balance profile:",
                            color = muted,
                            fontSize = 13.sp
                        )
                        listOf(
                            "Voice +6dB / BGM -14dB",
                            "Crisp Narration + Soft Ambience",
                            "High-Drama Ducking"
                        ).forEach { profile ->
                            FilterChip(
                                selected = voiceBoost == profile,
                                onClick = { voiceBoost = profile },
                                label = { Text(profile, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                    else -> {
                        Text(
                            "Add a scene beat matched to your narration:",
                            color = muted,
                            fontSize = 13.sp
                        )
                        OutlinedTextField(
                            value = sceneCue,
                            onValueChange = { sceneCue = it },
                            label = { Text("Scene Match Cue") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (targetProject == null) {
                    Text(
                        "Tip: Create a project first to save tool settings directly to it.",
                        color = accent,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            if (targetProject != null) {
                TextButton(onClick = {
                    when (toolName) {
                        "Auto Cut" -> onApplyToProject(targetProject.id, "Trim >$silenceSec", null)
                        "Audio Trace" -> onApplyToProject(targetProject.id, voiceBoost, null)
                        else -> onApplyToProject(
                            targetProject.id,
                            "Matched: ${sceneCue.trim().ifEmpty { "Scene Beat" }}",
                            sceneCue.trim().ifEmpty { "Matched scene beat" }
                        )
                    }
                }) {
                    Text("Apply", color = accent, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = muted)
            }
        }
    )
}

@Composable
fun ProjectWorkspaceScreen(
    project: VideoProject,
    onBack: () -> Unit,
    onSaveProject: (VideoProject) -> Unit,
    onDeleteProject: (Int) -> Unit,
    onOpenTool: (String) -> Unit
) {
    val context = LocalContext.current
    var title by remember(project.id) { mutableStateOf(project.title) }
    var hookLine by remember(project.id) { mutableStateOf(project.hookLine) }
    var scriptNotes by remember(project.id) { mutableStateOf(project.scriptNotes) }
    var videoName by remember(project.id) { mutableStateOf(project.videoName) }
    var audioName by remember(project.id) { mutableStateOf(project.audioName) }
    var scenes by remember(project.id) { mutableStateOf(project.scenes) }
    var newSceneTime by remember { mutableStateOf("01:30") }
    var newSceneNote by remember { mutableStateOf("") }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) videoName = queryFileName(context, uri)
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) audioName = queryFileName(context, uri)
    }

    fun currentState(): VideoProject = project.copy(
        title = title.trim().ifEmpty { project.title },
        hookLine = hookLine.trim(),
        scriptNotes = scriptNotes,
        videoName = videoName,
        audioName = audioName,
        scenes = scenes
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                onSaveProject(currentState())
                onBack()
            }) {
                Text("← Back", color = accent, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = {
                    val fullText = buildString {
                        appendLine("Title: ${title.ifBlank { project.title }}")
                        if (hookLine.isNotBlank()) appendLine("Hook: $hookLine")
                        if (scenes.isNotEmpty()) {
                            appendLine("\nScenes:")
                            scenes.forEach { appendLine("[${it.timeTag}] ${it.note}") }
                        }
                        if (scriptNotes.isNotBlank()) appendLine("\nScript:\n$scriptNotes")
                    }
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Recap Script", fullText))
                }) {
                    Text("Copy", color = Color.White)
                }
                TextButton(onClick = { onDeleteProject(project.id) }) {
                    Text("Delete", color = Color(0xFFFF6B6B))
                }
            }
        }

        Text(
            "${project.category}  •  ${project.pacing}  •  ${project.aspectRatio}",
            color = accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Project Title") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = hookLine,
            onValueChange = { hookLine = it },
            label = { Text("Opening Hook") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(panel)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("MEDIA SOURCES", color = muted, fontSize = 11.sp, letterSpacing = 2.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { videoPicker.launch("video/*") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Select Video", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { audioPicker.launch("audio/*") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Select Audio", maxLines = 1)
                }
            }
            Text(
                "Video: ${videoName.ifBlank { "None selected" }}",
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "Audio: ${audioName.ifBlank { "None selected" }}",
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "Auto Cut: ${project.autoCutSummary}  |  Audio: ${project.audioTraceSummary}",
                color = muted,
                fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    onSaveProject(currentState())
                    onOpenTool("Auto Cut")
                }) {
                    Text("✂ Auto Cut", color = accent, fontSize = 12.sp)
                }
                TextButton(onClick = {
                    onSaveProject(currentState())
                    onOpenTool("Audio Trace")
                }) {
                    Text("♫ Audio Trace", color = accent, fontSize = 12.sp)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(panel)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("SCENE BEATS (${scenes.size})", color = muted, fontSize = 11.sp, letterSpacing = 2.sp)
            scenes.forEachIndexed { idx, beat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(panelSoft)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(beat.timeTag, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(beat.note, color = Color.White, fontSize = 13.sp)
                    }
                    Text(
                        "✕",
                        color = muted,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable {
                                scenes = scenes.filterIndexed { i, _ -> i != idx }
                            }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newSceneTime,
                    onValueChange = { newSceneTime = it },
                    label = { Text("Time") },
                    singleLine = true,
                    modifier = Modifier.width(92.dp)
                )
                OutlinedTextField(
                    value = newSceneNote,
                    onValueChange = { newSceneNote = it },
                    label = { Text("Scene beat note") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newSceneNote.isNotBlank()) {
                            scenes = scenes + SceneBeat(
                                timeTag = newSceneTime.trim().ifEmpty { "00:00" },
                                note = newSceneNote.trim()
                            )
                            newSceneNote = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Text("Add")
                }
            }
        }

        OutlinedTextField(
            value = scriptNotes,
            onValueChange = { scriptNotes = it },
            label = { Text("Full Recap Narration Script") },
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
        )

        Button(
            onClick = { onSaveProject(currentState()) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = accent)
        ) {
            Text("Save Project", color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ToolCard(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(panel)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(icon, fontSize = 22.sp, color = accent)
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
