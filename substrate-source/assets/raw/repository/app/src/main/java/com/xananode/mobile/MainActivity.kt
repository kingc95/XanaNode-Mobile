package com.xananode.mobile

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            XanaNodeMobileApp(repository = SubstrateRepository(applicationContext))
        }
    }
}

private data class EditorState(
    val workspaceKey: String = "",
    val nodeId: String = "",
    val title: String = "",
    val type: String = "observation",
    val subtype: String = "",
    val extraFields: Map<String, String> = emptyMap(),
    val summary: String = "",
    val body: String = "",
    val sourceUrl: String = "",
    val assetPath: String = "",
    val mimeType: String = "",
    val draftOnly: Boolean = true,
    val intakeAnalysis: MobileIntakeAnalysis? = null
)

private enum class MobileView {
    LIST,
    DETAIL,
    EDITOR
}

private enum class HomeTab {
    CAPTURE,
    NODES
}

private fun schemaSubtypeLabel(node: MobileNode): String? =
    node.takeIf { it.type == "schema" }?.subtype?.takeIf { it.isNotBlank() }?.replace('_', ' ')

private fun resolvedProtocolId(node: MobileNode, workspace: WorkspaceState): String =
    node.protocolId?.takeIf { it.isNotBlank() } ?: protocolIdFor(node.id, node.type, workspace.manifest.namespace)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XanaNodeMobileApp(repository: SubstrateRepository) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val packageInfo = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
    }
    val nodeTypeRegistry = remember { repository.loadNodeTypeRegistry() }
    val workspaces = remember { mutableStateListOf<WorkspaceSummary>() }
    var activeWorkspace by remember { mutableStateOf<WorkspaceState?>(null) }
    var editor by remember { mutableStateOf(EditorState()) }
    var health by remember { mutableStateOf<HealthSnapshot?>(null) }
    var notice by remember { mutableStateOf("Capture notes, files, and links into a local substrate.") }
    var activeView by remember { mutableStateOf(MobileView.LIST) }
    var homeTab by remember { mutableStateOf(HomeTab.CAPTURE) }
    var selectedNodeTypeFilter by remember { mutableStateOf<String?>(null) }
    var selectedNodeId by remember { mutableStateOf<String?>(null) }

    var createDialogOpen by remember { mutableStateOf(false) }
    var workspacePickerOpen by remember { mutableStateOf(false) }
    var urlDialogOpen by remember { mutableStateOf(false) }
    var captureDialogOpen by remember { mutableStateOf(false) }
    var helpDialogOpen by remember { mutableStateOf(false) }
    var newWorkspaceName by remember { mutableStateOf("New XanaNode Substrate") }
    var newWorkspaceNamespace by remember { mutableStateOf("my.substrate") }
    var newAuthorName by remember { mutableStateOf("") }
    var newAuthorId by remember { mutableStateOf("") }
    var newAuthorEmail by remember { mutableStateOf("") }
    var newRepositoryUrl by remember { mutableStateOf("local") }
    var newDefaultBranch by remember { mutableStateOf("main") }
    var includeStarterTrail by remember { mutableStateOf(false) }
    var capturedUrl by remember { mutableStateOf("") }
    var capturedUrlNotes by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<Pair<String, java.io.File>?>(null) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    fun setEditorFromNode(workspace: WorkspaceState, node: MobileNode) {
        selectedNodeId = node.id
        editor = EditorState(
            workspaceKey = workspace.summary.key,
            nodeId = node.id,
            title = node.title,
            type = node.type,
            subtype = node.subtype.orEmpty(),
            extraFields = node.extraFields.mapValues { formatMobileFieldValue(it.value) },
            summary = node.summary,
            body = node.body,
            sourceUrl = node.sourceUrl.orEmpty(),
            assetPath = node.assetPath.orEmpty(),
            mimeType = node.mimeType.orEmpty(),
            draftOnly = node.draftOnly,
            intakeAnalysis = node.intakeAnalysis
        )
    }

    fun reloadWorkspaces(selectKey: String? = activeWorkspace?.summary?.key) {
        workspaces.clear()
        workspaces.addAll(repository.listWorkspaces())
        val key = selectKey ?: workspaces.firstOrNull()?.key
        activeWorkspace = key?.let { repository.loadWorkspace(it) }
        health = key?.let { repository.health(it) }
        activeView = MobileView.LIST
        homeTab = HomeTab.CAPTURE
        selectedNodeId = null
        activeWorkspace?.nodes?.firstOrNull()?.let { node ->
            setEditorFromNode(activeWorkspace!!, node)
        }
    }

    fun openNodeDetail(workspace: WorkspaceState, node: MobileNode) {
        setEditorFromNode(workspace, node)
        activeView = MobileView.DETAIL
        homeTab = HomeTab.NODES
    }

    fun handleSystemBack() {
        when (activeView) {
            MobileView.EDITOR -> activeView = MobileView.DETAIL
            MobileView.DETAIL -> {
                activeView = MobileView.LIST
                homeTab = HomeTab.NODES
            }
            MobileView.LIST -> {
                if (homeTab == HomeTab.NODES) {
                    homeTab = HomeTab.CAPTURE
                }
            }
        }
    }

    fun startQuickNote(workspace: WorkspaceState) {
        val seed = MobileNode(
            id = "draft-${System.currentTimeMillis()}",
            title = "Quick note",
            type = "observation",
            subtype = "",
            summary = "",
            body = "",
            draftOnly = true
        )
        setEditorFromNode(workspace, seed)
        activeView = MobileView.EDITOR
        notice = "Started a fresh mobile note."
    }

    fun stageDraftNode(workspace: WorkspaceState, node: MobileNode, nextNotice: String) {
        setEditorFromNode(workspace, node)
        activeView = MobileView.EDITOR
        homeTab = HomeTab.CAPTURE
        notice = nextNotice
    }

    fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    LaunchedEffect(Unit) { reloadWorkspaces() }

    BackHandler(
        enabled = activeView != MobileView.LIST || homeTab == HomeTab.NODES
    ) {
        handleSystemBack()
    }

    val importSubstrateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val workspace = repository.importArchive(uri)
            withContext(Dispatchers.Main) {
                reloadWorkspaces(workspace.summary.key)
                notice = "Opened ${workspace.manifest.name} from a XanaNode substrate file."
            }
        }
    }

    val importMediaLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val workspace = activeWorkspace ?: run {
            notice = "Create or open a workspace before importing media."
            return@rememberLauncherForActivityResult
        }
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching {
                repository.stageMediaDraft(workspace.summary.key, uri)
            }.onSuccess { staged ->
                withContext(Dispatchers.Main) {
                    stageDraftNode(workspace, staged, "Staged file capture. Review it before saving into the substrate.")
                }
            }.onFailure { error ->
                withContext(Dispatchers.Main) {
                    notice = "File intake failed: ${error.message ?: "unknown error"}"
                }
            }
        }
    }

    val capturePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val workspace = activeWorkspace
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (!success || workspace == null || uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching {
                repository.stageMediaDraft(workspace.summary.key, uri, notes = "Captured live with XanaNode Mobile.")
            }.onSuccess { staged ->
                withContext(Dispatchers.Main) {
                    stageDraftNode(workspace, staged, "Captured a photo. Review the draft before saving it into the substrate.")
                }
            }.onFailure { error ->
                withContext(Dispatchers.Main) {
                    notice = "Photo capture intake failed: ${error.message ?: "unknown error"}"
                }
            }
        }
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { success ->
        val workspace = activeWorkspace
        val uri = pendingCaptureUri
        pendingCaptureUri = null
        if (!success || workspace == null || uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching {
                repository.stageMediaDraft(workspace.summary.key, uri, notes = "Captured live with XanaNode Mobile.")
            }.onSuccess { staged ->
                withContext(Dispatchers.Main) {
                    stageDraftNode(workspace, staged, "Captured a video. Review the draft before saving it into the substrate.")
                }
            }.onFailure { error ->
                withContext(Dispatchers.Main) {
                    notice = "Video capture intake failed: ${error.message ?: "unknown error"}"
                }
            }
        }
    }

        val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val payload = pendingExport ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                repository.copyExportToUri(payload.second, uri)
                withContext(Dispatchers.Main) {
                    notice = "Exported ${payload.first} as a portable .substrate archive."
                    pendingExport = null
                }
            }
        } else {
            pendingExport = null
        }
    }

    MaterialTheme(colorScheme = xanaDarkColors()) {
        if (createDialogOpen) {
            AlertDialog(
                onDismissRequest = { createDialogOpen = false },
                title = { Text("New substrate workspace") },
                text = {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            OutlinedTextField(
                                value = newWorkspaceName,
                                onValueChange = {
                                    newWorkspaceName = it
                                    if (newWorkspaceNamespace == "my.substrate" || newWorkspaceNamespace.isBlank()) {
                                        newWorkspaceNamespace = slugify(it, "substrate").replace("-", ".")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Workspace name") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newWorkspaceNamespace,
                                onValueChange = { newWorkspaceNamespace = it.lowercase().replace(" ", ".") },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Namespace") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newAuthorName,
                                onValueChange = {
                                    newAuthorName = it
                                    if (newAuthorId == "christian-siefen" || newAuthorId.isBlank()) {
                                        newAuthorId = slugify(it, "author")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Author name") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newAuthorId,
                                onValueChange = { newAuthorId = slugify(it, "author") },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Author id") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newAuthorEmail,
                                onValueChange = { newAuthorEmail = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Author email") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newRepositoryUrl,
                                onValueChange = { newRepositoryUrl = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Repository URL") }
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = newDefaultBranch,
                                onValueChange = { newDefaultBranch = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Default branch") }
                            )
                        }
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = includeStarterTrail,
                                        onCheckedChange = { includeStarterTrail = it }
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Include optional start-here trail", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "Leave this off if you want a blank compliant substrate with no default entry trail.",
                                            color = Color(0xFFAFBDD2),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        createDialogOpen = false
                        scope.launch(Dispatchers.IO) {
                            val workspace = repository.createWorkspace(
                                MobileWorkspaceCreateRequest(
                                    name = newWorkspaceName,
                                    namespace = newWorkspaceNamespace,
                                    authorName = newAuthorName,
                                    authorId = newAuthorId,
                                    authorEmail = newAuthorEmail,
                                    repositoryUrl = newRepositoryUrl,
                                    defaultBranch = newDefaultBranch,
                                    includeStarterTrail = includeStarterTrail
                                )
                            )
                            withContext(Dispatchers.Main) {
                                reloadWorkspaces(workspace.summary.key)
                                notice = "Created ${workspace.manifest.name}."
                            }
                        }
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(onClick = { createDialogOpen = false }) { Text("Cancel") } }
            )
        }

        if (workspacePickerOpen) {
            AlertDialog(
                onDismissRequest = { workspacePickerOpen = false },
                title = { Text("Recent workspaces") },
                text = {
                    if (workspaces.isEmpty()) {
                        Text("No local workspaces yet.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(workspaces) { workspace ->
                                Card(
                                    onClick = {
                                        activeWorkspace = repository.loadWorkspace(workspace.key)
                                        health = repository.health(workspace.key)
                                        activeWorkspace?.nodes?.firstOrNull()?.let { node -> setEditorFromNode(activeWorkspace!!, node) }
                                        activeView = MobileView.LIST
                                        homeTab = HomeTab.CAPTURE
                                        workspacePickerOpen = false
                                        notice = "Opened ${workspace.name}."
                                    },
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111925))
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(workspace.name, fontWeight = FontWeight.SemiBold)
                                        Text(workspace.namespace, color = MaterialTheme.colorScheme.primary)
                                        Text("${workspace.nodeCount} nodes", color = Color(0xFF95ABC6))
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { workspacePickerOpen = false }) { Text("Close") }
                }
            )
        }

        if (helpDialogOpen) {
            AlertDialog(
                onDismissRequest = { helpDialogOpen = false },
                title = { Text("About XanaNode Mobile") },
                text = {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("XanaNode Mobile", fontWeight = FontWeight.SemiBold)
                                    Text("Relationships preserve knowledge", color = MaterialTheme.colorScheme.primary)
                                    Text("Created by Christian Siefen.", color = Color(0xFFE3ECF7))
                                    Text(
                                        "Version ${packageInfo?.versionName ?: "0.1.0"}",
                                        color = Color(0xFF95ABC6),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        item {
                            ActionField("XanaNode.com", "Open the canonical public home for XanaNode.") {
                                openExternalUrl("https://xananode.com")
                            }
                        }
                        item {
                            ActionField("Protocol terms", "Read the canonical public substrate and protocol concepts.") {
                                openExternalUrl("https://xananode.com")
                            }
                        }
                        item {
                            ActionField("XanaNode Protocol", "Open the protocol repository on GitHub.") {
                                openExternalUrl("https://github.com/kingc95/XanaNode-Protocol")
                            }
                        }
                        item {
                            ActionField("XanaNode Core SDK", "Open the Core SDK repository on GitHub.") {
                                openExternalUrl("https://github.com/kingc95/XanaNode-Core-SDK")
                            }
                        }
                        item {
                            ActionField("XanaNode Workspace", "Open the Workspace repository on GitHub.") {
                                openExternalUrl("https://github.com/kingc95/XanaNode-Workspace")
                            }
                        }
                        item {
                            ActionField("XanaNode Studio", "Open the Studio repository on GitHub.") {
                                openExternalUrl("https://github.com/kingc95/XanaNode-Studio")
                            }
                        }
                        item {
                            ActionField("XanaNode Hugo", "Open the Hugo projection repository on GitHub.") {
                                openExternalUrl("https://github.com/kingc95/XanaNode-Hugo")
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { helpDialogOpen = false }) { Text("Close") }
                }
            )
        }

        if (urlDialogOpen) {
            AlertDialog(
                onDismissRequest = { urlDialogOpen = false },
                title = { Text("Capture URL") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = capturedUrl,
                            onValueChange = { capturedUrl = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("URL") }
                        )
                        OutlinedTextField(
                            value = capturedUrlNotes,
                            onValueChange = { capturedUrlNotes = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Notes") }
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val workspace = activeWorkspace
                        if (workspace == null) {
                            notice = "Create or open a workspace before capturing a URL."
                            urlDialogOpen = false
                        } else {
                            val url = capturedUrl
                            val notes = capturedUrlNotes
                            urlDialogOpen = false
                            capturedUrl = ""
                            capturedUrlNotes = ""
                            scope.launch(Dispatchers.IO) {
                                runCatching {
                                    repository.stageUrlDraft(url, notes)
                                }.onSuccess { staged ->
                                    withContext(Dispatchers.Main) {
                                        stageDraftNode(workspace, staged, "Staged URL capture. Review the source draft before saving it.")
                                    }
                                }.onFailure { error ->
                                    withContext(Dispatchers.Main) {
                                        notice = "URL intake failed: ${error.message ?: "unknown error"}"
                                    }
                                }
                            }
                        }
                    }) { Text("Capture") }
                },
                dismissButton = {
                    TextButton(onClick = { urlDialogOpen = false }) { Text("Cancel") }
                }
            )
        }

        if (captureDialogOpen) {
            AlertDialog(
                onDismissRequest = { captureDialogOpen = false },
                title = { Text("Capture now") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Add something live into the current substrate.")
                        OutlinedButton(
                            onClick = {
                                val workspace = activeWorkspace
                                if (workspace == null) {
                                    captureDialogOpen = false
                                    createDialogOpen = true
                                } else {
                                    captureDialogOpen = false
                                    val uri = repository.createPendingCaptureUri("photo", "jpg")
                                    pendingCaptureUri = uri
                                    capturePhotoLauncher.launch(uri)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CameraAlt, null)
                            Spacer(Modifier.size(8.dp))
                            Text("Take photo")
                        }
                        OutlinedButton(
                            onClick = {
                                val workspace = activeWorkspace
                                if (workspace == null) {
                                    captureDialogOpen = false
                                    createDialogOpen = true
                                } else {
                                    captureDialogOpen = false
                                    val uri = repository.createPendingCaptureUri("video", "mp4")
                                    pendingCaptureUri = uri
                                    captureVideoLauncher.launch(uri)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Videocam, null)
                            Spacer(Modifier.size(8.dp))
                            Text("Record video")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { captureDialogOpen = false }) { Text("Close") }
                }
            )
        }

        fun handleScannedQr(rawValue: String) {
            val workspace = activeWorkspace
            if (workspace == null) {
                notice = "Create or open a workspace before scanning into a substrate."
                createDialogOpen = true
                return
            }
            if (rawValue.startsWith("http://", ignoreCase = true) || rawValue.startsWith("https://", ignoreCase = true)) {
                capturedUrl = rawValue
                capturedUrlNotes = "Scanned from a QR code with XanaNode Mobile."
                urlDialogOpen = true
                notice = "Scanned a QR code and staged its URL for intake."
                return
            }
            val seed = MobileNode(
                id = "qr-${System.currentTimeMillis()}",
                title = "Scanned QR code",
                type = "observation",
                subtype = "captured_note",
                summary = rawValue.take(180),
                body = rawValue,
                draftOnly = true
            )
            setEditorFromNode(workspace, seed)
            activeView = MobileView.EDITOR
            notice = "Scanned a QR code and opened it as a note for review."
        }

        fun startQrScan() {
            val workspace = activeWorkspace
            if (workspace == null) {
                notice = "Create or open a workspace before scanning into a substrate."
                createDialogOpen = true
                return
            }
            val hostActivity = activity ?: run {
                notice = "QR scanning needs a live activity context."
                return
            }
            val scanner = GmsBarcodeScanning.getClient(
                hostActivity,
                GmsBarcodeScannerOptions.Builder()
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                    .build()
            )
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    barcode.rawValue?.takeIf { it.isNotBlank() }?.let { handleScannedQr(it) }
                }
                .addOnFailureListener {
                    notice = "QR scan did not finish."
                }
                .addOnCanceledListener {
                    notice = "QR scan cancelled."
                }
        }

        Scaffold(
        ) { padding ->
            Surface(modifier = Modifier.fillMaxSize()) {
                if (activeView == MobileView.EDITOR) {
                    EditorPane(
                        editor = editor,
                        workspace = activeWorkspace,
                        nodeTypeRegistry = nodeTypeRegistry,
                        contentPadding = padding,
                        onChange = { editor = it },
                        onBack = { activeView = MobileView.LIST },
                        onSave = {
                            val workspace = activeWorkspace
                            if (workspace != null) {
                                scope.launch(Dispatchers.IO) {
                                    runCatching {
                                        val selectedTypeDef = nodeTypeRegistry.firstOrNull { it.type == editor.type }
                                        repository.saveNode(
                                            workspace.summary.key,
                                            MobileNode(
                                                id = editor.nodeId,
                                                title = editor.title,
                                                type = editor.type,
                                                subtype = editor.subtype.ifBlank { null },
                                                summary = editor.summary,
                                                body = editor.body,
                                                sourceUrl = editor.sourceUrl.ifBlank { null },
                                                assetPath = editor.assetPath.ifBlank { null },
                                                mimeType = editor.mimeType.ifBlank { null },
                                                mediaType = editor.mimeType.takeIf { it.isNotBlank() }?.let { repositoryMediaKind(it) },
                                                assetRole = editor.assetPath.takeIf { it.isNotBlank() }?.let { "captured_media" },
                                                draftOnly = editor.draftOnly,
                                                extraFields = parseMobileExtraFields(
                                                    editor.extraFields,
                                                    selectedTypeDef?.editableFields.orEmpty()
                                                ),
                                                intakeAnalysis = editor.intakeAnalysis
                                            )
                                        )
                                    }.onSuccess { updated ->
                                        withContext(Dispatchers.Main) {
                                            activeWorkspace = updated
                                            health = repository.health(updated.summary.key)
                                            updated.nodes.firstOrNull { it.id == deriveNodeId(editor.nodeId, editor.title, editor.type) || it.title == editor.title }?.let { saved ->
                                                setEditorFromNode(updated, saved)
                                            }
                                            notice = "Saved ${editor.title.ifBlank { "draft node" }}."
                                            activeView = MobileView.DETAIL
                                        }
                                    }.onFailure { error ->
                                        withContext(Dispatchers.Main) {
                                            notice = "Save failed: ${error.message ?: "unknown error"}"
                                        }
                                    }
                                }
                            } else {
                                notice = "Create or open a workspace first."
                            }
                        },
                        onDuplicate = {
                            val workspace = activeWorkspace
                            val current = workspace?.nodes?.firstOrNull { it.id == editor.nodeId }
                            if (workspace != null && current != null) {
                                val copy = repository.duplicateNodeTemplate(current)
                                setEditorFromNode(workspace, copy)
                                notice = "Prepared a fresh copy of this node."
                            }
                        },
                        onDelete = {
                            val workspace = activeWorkspace
                            if (workspace != null) {
                                scope.launch(Dispatchers.IO) {
                                    val updated = repository.deleteNode(workspace.summary.key, editor.nodeId)
                                    withContext(Dispatchers.Main) {
                                        activeWorkspace = updated
                                        health = repository.health(updated.summary.key)
                                        updated.nodes.firstOrNull()?.let { setEditorFromNode(updated, it) }
                                        notice = "Removed node from the local substrate."
                                        activeView = MobileView.LIST
                                        homeTab = HomeTab.NODES
                                    }
                                }
                            }
                        }
                    )
                } else if (activeView == MobileView.DETAIL) {
                    NodeDetailPane(
                        workspace = activeWorkspace,
                        node = activeWorkspace?.nodes?.firstOrNull { it.id == selectedNodeId },
                        repository = repository,
                        onBack = {
                            activeView = MobileView.LIST
                            homeTab = HomeTab.NODES
                        },
                        onEdit = {
                            activeView = MobileView.EDITOR
                        }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(16.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 120.dp),
                        state = rememberLazyListState()
                    ) {
                        item {
                            MobileHeader(
                                notice = notice,
                                workspace = activeWorkspace,
                                onOpenRecent = { workspacePickerOpen = true },
                                onNewWorkspace = { createDialogOpen = true },
                                onOpenHelp = { helpDialogOpen = true }
                            )
                        }
                        item {
                            HomeTabs(
                                selected = homeTab,
                                onSelected = { homeTab = it }
                            )
                        }
                        if (homeTab == HomeTab.CAPTURE) {
                            item {
                                CaptureActions(
                                    hasWorkspace = activeWorkspace != null,
                                    onQuickNote = {
                                        val workspace = activeWorkspace
                                        if (workspace != null) startQuickNote(workspace) else createDialogOpen = true
                                    },
                                    onCaptureNow = { captureDialogOpen = true },
                                    onScanQr = { startQrScan() },
                                    onAddFile = { importMediaLauncher.launch(arrayOf("*/*")) },
                                    onAddUrl = { urlDialogOpen = true },
                                    onOpenSubstrate = { importSubstrateLauncher.launch(arrayOf("*/*")) },
                                    onExport = {
                                        val workspace = activeWorkspace
                                        if (workspace != null) {
                                            scope.launch(Dispatchers.IO) {
                                                val archive = repository.exportWorkspace(workspace.summary.key)
                                                withContext(Dispatchers.Main) {
                                                    pendingExport = workspace.manifest.name to archive
                                                    exportLauncher.launch("${workspace.manifest.namespace}.substrate")
                                                }
                                            }
                                        } else {
                                            notice = "Create or open a workspace first."
                                        }
                                    }
                                )
                            }
                            item {
                                WorkspaceHealthCard(workspace = activeWorkspace, health = health)
                            }
                        } else {
                            item {
                                NodeTypeFilterRow(
                                    workspace = activeWorkspace,
                                    selectedType = selectedNodeTypeFilter,
                                    onSelectedType = { selectedNodeTypeFilter = it }
                                )
                            }
                            item {
                                NodeListPane(
                                    workspace = activeWorkspace,
                                    selectedTypeFilter = selectedNodeTypeFilter,
                                    onSelect = { node ->
                                        activeWorkspace?.let { workspace ->
                                            openNodeDetail(workspace, node)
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

@Composable
private fun HomeTabs(
    selected: HomeTab,
    onSelected: (HomeTab) -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        TabRow(selectedTabIndex = if (selected == HomeTab.CAPTURE) 0 else 1) {
            Tab(
                selected = selected == HomeTab.CAPTURE,
                onClick = { onSelected(HomeTab.CAPTURE) },
                text = { Text("Capture") }
            )
            Tab(
                selected = selected == HomeTab.NODES,
                onClick = { onSelected(HomeTab.NODES) },
                text = { Text("Nodes") }
            )
        }
    }
}

@Composable
private fun CompactEditorHeader(
    workspace: WorkspaceState?,
    onBack: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0C131D))) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onBack) {
                Text("Back")
            }
            Column {
                Text(workspace?.manifest?.name ?: "Editor", fontWeight = FontWeight.SemiBold)
                Text("Edit this node", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun MobileHeader(
    notice: String,
    workspace: WorkspaceState?,
    onOpenRecent: () -> Unit,
    onNewWorkspace: () -> Unit,
    onOpenHelp: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0C131D))) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.xananode_launcher),
                    contentDescription = "XanaNode",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(34.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("XanaNode Mobile", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text("Relationships preserve knowledge", color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                workspace?.manifest?.name ?: "Open a workspace or start a fresh local substrate.",
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Capture the world as notes, links, scans, photos, files, and evidence that can federate back into your desktop stack later.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE3ECF7)
            )
            Text(notice, style = MaterialTheme.typography.bodySmall, color = Color(0xFF95ABC6))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onOpenRecent, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FolderOpen, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Recent")
                }
                OutlinedButton(onClick = onNewWorkspace, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.size(8.dp))
                    Text("New")
                }
            }
            OutlinedButton(onClick = onOpenHelp, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Info, null)
                Spacer(Modifier.size(8.dp))
                Text("Help and links")
            }
        }
    }
}

@Composable
private fun CaptureActions(
    hasWorkspace: Boolean,
    onQuickNote: () -> Unit,
    onCaptureNow: () -> Unit,
    onScanQr: () -> Unit,
    onAddFile: () -> Unit,
    onAddUrl: () -> Unit,
    onOpenSubstrate: () -> Unit,
    onExport: () -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Capture", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onCaptureNow, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.CameraAlt, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Camera")
                }
                Button(onClick = onQuickNote, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Note")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                CaptureIconButton(
                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan QR") },
                    enabled = hasWorkspace,
                    onClick = onScanQr,
                    modifier = Modifier.weight(1f)
                )
                CaptureIconButton(
                    icon = { Icon(Icons.Default.AttachFile, contentDescription = "Add file") },
                    enabled = hasWorkspace,
                    onClick = onAddFile,
                    modifier = Modifier.weight(1f)
                )
                CaptureIconButton(
                    icon = { Icon(Icons.Default.Link, contentDescription = "Add URL") },
                    enabled = hasWorkspace,
                    onClick = onAddUrl,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(onClick = onOpenSubstrate, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.FolderOpen, null)
                Spacer(Modifier.size(8.dp))
                Text("Open substrate")
            }
            OutlinedButton(onClick = onExport, enabled = hasWorkspace, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Download, null)
                Spacer(Modifier.size(8.dp))
                Text("Export .substrate")
            }
        }
    }
}

@Composable
private fun CaptureIconButton(
    icon: @Composable () -> Unit,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
    ) {
        icon()
    }
}

@Composable
private fun WorkspaceHealthCard(
    workspace: WorkspaceState?,
    health: HealthSnapshot?
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(workspace?.summary?.namespace ?: "No namespace yet", color = MaterialTheme.colorScheme.primary)
            Text(workspace?.let { "${it.nodes.size} nodes in this substrate" } ?: "Create or open a workspace to begin.")
            health?.facts?.take(3)?.forEach { fact ->
                Text(fact, color = Color(0xFFAFBDD2))
            }
            health?.issues?.takeIf { it.isNotEmpty() }?.forEach { issue ->
                Text(issue, color = Color(0xFFFFB4A9))
            }
        }
    }
}

@Composable
private fun NodeListPane(
    workspace: WorkspaceState?,
    selectedTypeFilter: String?,
    onSelect: (MobileNode) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        if (workspace == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Text("Open or create a workspace, then start capturing notes, media, and links.")
            }
        } else {
            val grouped = workspace.nodes
                .sortedWith(compareBy<MobileNode>({ it.type }, { it.title.lowercase() }))
                .filter { selectedTypeFilter == null || it.type == selectedTypeFilter }
                .groupBy { it.type }
            val expandedTypes = remember(grouped.keys) { mutableStateListOf<String>().apply { addAll(grouped.keys.sorted()) } }
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nodes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${grouped.values.sumOf { it.size }} visible nodes in ${workspace.manifest.namespace}",
                    color = Color(0xFF95ABC6),
                    style = MaterialTheme.typography.bodySmall
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(520.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    state = rememberLazyListState(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 120.dp)
                ) {
                    grouped.forEach { (type, nodes) ->
                        item {
                            Card(
                                onClick = {
                                    if (expandedTypes.contains(type)) expandedTypes.remove(type) else expandedTypes.add(type)
                                },
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1621)),
                                border = BorderStroke(1.dp, Color(0xFF223249))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${type.uppercase()} (${nodes.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(if (expandedTypes.contains(type)) "Hide" else "Show", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        if (expandedTypes.contains(type)) {
                            items(nodes) { node ->
                                Card(
                                    onClick = { onSelect(node) },
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111925)),
                                    border = BorderStroke(1.dp, Color(0xFF223249))
                                ) {
                                     Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                         Text(node.title, fontWeight = FontWeight.SemiBold)
                                         schemaSubtypeLabel(node)?.let {
                                             Text("Schema subtype: $it", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                                         }
                                         Text(
                                             resolvedProtocolId(node, workspace),
                                             color = Color(0xFF6FD7CC),
                                             style = MaterialTheme.typography.bodySmall
                                         )
                                         Text(
                                              when {
                                                  node.summary.isNotBlank() -> node.summary
                                                 node.sourceUrl?.isNotBlank() == true -> node.sourceUrl
                                                node.assetPath?.isNotBlank() == true -> node.assetPath
                                                else -> "No summary yet."
                                            },
                                            color = Color(0xFFAFBDD2)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            AssistChip(onClick = {}, label = { Text(node.type.uppercase()) })
                                            node.subtype?.takeIf { it.isNotBlank() }?.let {
                                                AssistChip(onClick = {}, label = { Text(it) })
                                            }
                                        }
                                    }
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
private fun NodeTypeFilterRow(
    workspace: WorkspaceState?,
    selectedType: String?,
    onSelectedType: (String?) -> Unit
) {
    val types = workspace?.nodes?.map { it.type }?.distinct()?.sorted().orEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Filter by type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    AssistChip(onClick = { onSelectedType(null) }, label = { Text("All") })
                }
                items(types) { type ->
                    AssistChip(
                        onClick = { onSelectedType(if (selectedType == type) null else type) },
                        label = { Text(type.uppercase()) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorPane(
    editor: EditorState,
    workspace: WorkspaceState?,
    nodeTypeRegistry: List<ProtocolNodeTypeDef>,
    contentPadding: PaddingValues,
    onChange: (EditorState) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var customFieldKey by remember(editor.nodeId, editor.type) { mutableStateOf("") }
    var customFieldValue by remember(editor.nodeId, editor.type) { mutableStateOf("") }
    val selectedTypeDef = nodeTypeRegistry.firstOrNull { it.type == editor.type }
        ?: ProtocolNodeTypeDef(
            type = editor.type.ifBlank { "observation" },
            label = editor.type.ifBlank { "Observation" },
            purpose = "Current node type.",
            allowedSubtypes = emptyList(),
            editableFields = emptyList()
        )
    val subtypeChoices = selectedTypeDef.allowedSubtypes
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(16.dp)
            .imePadding()
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 120.dp),
        state = rememberLazyListState()
    ) {
        item {
            CompactEditorHeader(workspace = workspace, onBack = onBack)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                    Text("Back to list")
                }
                Button(onClick = onSave, enabled = editor.workspaceKey.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Save, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Save")
                }
            }
        }
        item {
            Text("Node editor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        workspace?.let { currentWorkspace ->
            item {
                Text(
                    protocolIdFor(
                        localId = deriveNodeId(editor.nodeId, editor.title, editor.type),
                        type = editor.type,
                        namespace = currentWorkspace.manifest.namespace
                    ),
                    color = Color(0xFF59E1D5),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        item {
            OutlinedTextField(
                value = editor.title,
                onValueChange = { onChange(editor.copy(title = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Title") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )
        }
        item {
            RegistryChoiceField(
                label = "Type",
                value = "${selectedTypeDef.label} (${selectedTypeDef.type})",
                supportingText = selectedTypeDef.purpose,
                options = nodeTypeRegistry,
                optionKey = { it.type },
                optionLabel = { "${it.label} (${it.type})" },
                optionDescription = { it.purpose },
                onSelected = { typeDef ->
                    onChange(
                        editor.copy(
                            type = typeDef.type,
                            subtype = editor.subtype.takeIf { it in typeDef.allowedSubtypes }.orEmpty(),
                            extraFields = editor.extraFields.filterKeys { key ->
                                typeDef.editableFields.any { it.key == key } || key !in selectedTypeDef.editableFields.map { it.key }.toSet()
                            }
                        )
                    )
                }
            )
        }
        item {
            if (subtypeChoices.isNotEmpty()) {
                RegistryChoiceField(
                    label = "Subtype",
                    value = editor.subtype.ifBlank { "No subtype" },
                    supportingText = "Allowed ${selectedTypeDef.label.lowercase()} subtypes from the protocol registry.",
                    options = listOf("" to "No subtype") + subtypeChoices.map { it to it },
                    optionKey = { it.first.ifBlank { "none" } },
                    optionLabel = { it.second },
                    optionDescription = { null },
                    onSelected = { onChange(editor.copy(subtype = it.first)) }
                )
            } else {
                OutlinedTextField(
                    value = "No canonical subtypes for ${selectedTypeDef.label}",
                    onValueChange = {},
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Subtype") },
                    readOnly = true
                )
            }
        }
        items(selectedTypeDef.editableFields, key = { "field-${it.key}" }) { field ->
            val currentValue = editor.extraFields[field.key].orEmpty()
            when (field.valueKind) {
                "boolean" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = currentValue == "true",
                            onCheckedChange = { checked ->
                                val nextFields = editor.extraFields.toMutableMap()
                                if (checked) nextFields[field.key] = "true" else nextFields.remove(field.key)
                                onChange(editor.copy(extraFields = nextFields))
                            }
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(field.label, fontWeight = FontWeight.SemiBold)
                            if (field.help.isNotBlank()) {
                                Text(field.help, color = Color(0xFFC6D4E6), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                "enum" -> {
                    RegistryChoiceField(
                        label = field.label,
                        value = field.options.firstOrNull { it.value == currentValue }?.label ?: currentValue.ifBlank { "None" },
                        supportingText = field.help,
                        options = listOf(ProtocolEditableFieldOption("", "None")) + field.options,
                        optionKey = { if (it.value.isBlank()) "none" else it.value },
                        optionLabel = { it.label },
                        optionDescription = { null },
                        onSelected = { option ->
                            val nextFields = editor.extraFields.toMutableMap()
                            if (option.value.isBlank()) nextFields.remove(field.key) else nextFields[field.key] = option.value
                            onChange(editor.copy(extraFields = nextFields))
                        }
                    )
                }
                else -> {
                    OutlinedTextField(
                        value = currentValue,
                        onValueChange = { nextValue ->
                            val nextFields = editor.extraFields.toMutableMap()
                            if (nextValue.isBlank()) nextFields.remove(field.key) else nextFields[field.key] = nextValue
                            onChange(editor.copy(extraFields = nextFields))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(field.label) },
                        supportingText = {
                            if (field.help.isNotBlank()) {
                                Text(field.help)
                            }
                        },
                        placeholder = {
                            if (field.valueKind == "string_list") Text("comma, separated, values")
                        }
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Custom fields", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Add protocol-safe extra properties when this node needs details the standard fields do not cover yet.",
                        color = Color(0xFFC6D4E6),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = customFieldKey,
                        onValueChange = { customFieldKey = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Field name") }
                    )
                    OutlinedTextField(
                        value = customFieldValue,
                        onValueChange = { customFieldValue = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Field value") }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val key = customFieldKey.trim()
                                if (key.isNotBlank()) {
                                    val nextFields = editor.extraFields.toMutableMap()
                                    nextFields[key] = customFieldValue
                                    onChange(editor.copy(extraFields = nextFields))
                                    customFieldKey = ""
                                    customFieldValue = ""
                                }
                            },
                            enabled = customFieldKey.isNotBlank()
                        ) {
                            Text("Add field")
                        }
                    }
                    editor.extraFields
                        .filterKeys { key -> selectedTypeDef.editableFields.none { it.key == key } }
                        .toSortedMap()
                        .forEach { (key, value) ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(key, fontWeight = FontWeight.SemiBold)
                                    TextButton(onClick = {
                                        val nextFields = editor.extraFields.toMutableMap()
                                        nextFields.remove(key)
                                        onChange(editor.copy(extraFields = nextFields))
                                    }) {
                                        Text("Remove")
                                    }
                                }
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { nextValue ->
                                        val nextFields = editor.extraFields.toMutableMap()
                                        if (nextValue.isBlank()) nextFields.remove(key) else nextFields[key] = nextValue
                                        onChange(editor.copy(extraFields = nextFields))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(key) }
                                )
                            }
                        }
                }
            }
        }
        if (editor.sourceUrl.isNotBlank()) {
            item {
                OutlinedTextField(
                    value = editor.sourceUrl,
                    onValueChange = { onChange(editor.copy(sourceUrl = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Source URL") }
                )
            }
        }
        if (editor.assetPath.isNotBlank()) {
            item {
                OutlinedTextField(
                    value = editor.assetPath,
                    onValueChange = { onChange(editor.copy(assetPath = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Asset path") }
                )
            }
        }
        if (editor.mimeType.isNotBlank()) {
            item {
                OutlinedTextField(
                    value = editor.mimeType,
                    onValueChange = { onChange(editor.copy(mimeType = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("MIME type") }
                )
            }
        }
        item {
            OutlinedTextField(
                value = editor.summary,
                onValueChange = { onChange(editor.copy(summary = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Summary") }
            )
        }
        editor.intakeAnalysis?.let { analysis ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Intake analysis", fontWeight = FontWeight.SemiBold)
                        analysis.suggestedType?.takeIf { it.isNotBlank() && it != editor.type }?.let { suggestedType ->
                            ActionField("Suggested type", suggestedType) {
                                onChange(editor.copy(type = suggestedType))
                            }
                        }
                        analysis.suggestedSummary?.takeIf { it.isNotBlank() && it != editor.summary }?.let { suggestedSummary ->
                            ActionField("Suggested summary", suggestedSummary) {
                                onChange(editor.copy(summary = suggestedSummary))
                            }
                        }
                        if (analysis.mentionRelationships.isNotEmpty()) {
                            Text("${analysis.mentionRelationships.size} mention relationship candidate(s) were staged from the imported text.", color = Color(0xFFC6D4E6))
                        }
                        if (analysis.linkSuggestions.isNotEmpty()) {
                            Text("${analysis.linkSuggestions.size} link candidate(s) detected.", color = Color(0xFFC6D4E6))
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = editor.body,
                onValueChange = { onChange(editor.copy(body = it)) },
                modifier = Modifier.fillMaxWidth().height(320.dp),
                label = { Text("Notes / content") }
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDuplicate, enabled = editor.workspaceKey.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.ContentCopy, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Duplicate")
                }
                OutlinedButton(onClick = onDelete, enabled = editor.workspaceKey.isNotBlank() && editor.nodeId.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Delete, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
private fun NodeDetailPane(
    workspace: WorkspaceState?,
    node: MobileNode?,
    repository: SubstrateRepository,
    onBack: () -> Unit,
    onEdit: () -> Unit
) {
    val context = LocalContext.current
    if (workspace == null || node == null) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No node selected.")
            }
        }
        return
    }

    val protocolId = resolvedProtocolId(node, workspace)
    val assetFile = remember(workspace.summary.key, node.assetPath) {
        repository.resolveWorkspaceAssetFile(workspace.summary.key, node.assetPath)
    }
    val assetUri = remember(workspace.summary.key, node.assetPath) {
        repository.workspaceAssetUri(workspace.summary.key, node.assetPath)
    }
    val imageBitmap = remember(assetFile?.absolutePath, node.mimeType) {
        if (assetFile != null && node.mimeType?.startsWith("image/") == true) {
            BitmapFactory.decodeFile(assetFile.absolutePath)?.asImageBitmap()
        } else {
            null
        }
    }

    fun openUri(uri: Uri?, mimeType: String?) {
        if (uri == null) return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Open with").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0C131D))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text("Back to nodes") }
                    Button(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edit") }
                }
                Text(node.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(node.summary.ifBlank { "No summary yet." }, color = Color(0xFFC6D4E6))
                schemaSubtypeLabel(node)?.let {
                    Text("Schema subtype: $it", color = MaterialTheme.colorScheme.primary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AssistChip(onClick = {}, label = { Text(node.type.uppercase()) })
                    node.subtype?.takeIf { it.isNotBlank() }?.let {
                        AssistChip(onClick = {}, label = { Text(it) })
                    }
                    if (node.draftOnly) {
                        AssistChip(onClick = {}, label = { Text("DRAFT") })
                    }
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 120.dp)
        ) {
            item { MetadataField("Namespace", workspace.manifest.namespace) }
            item { MetadataField("Protocol ID", protocolId) }
            item { MetadataField("Local ID", node.id) }
            if (node.type == "schema" && node.subtype?.isNotBlank() == true) {
                item { MetadataField("Schema subtype", node.subtype) }
            }
            if (node.sourceUrl?.isNotBlank() == true) {
                item {
                    ActionField("Source URL", node.sourceUrl) {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(node.sourceUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                }
            }
            if (node.assetPath?.isNotBlank() == true) {
                item { MetadataField("Asset path", node.assetPath) }
                if (assetUri != null) {
                    item {
                        ActionField("Open asset", "Open this file in any compatible app on your phone.") {
                            openUri(assetUri, node.mimeType)
                        }
                    }
                }
            }
            if (node.mimeType?.isNotBlank() == true) {
                item { MetadataField("MIME type", node.mimeType) }
            }
            node.extraFields.toSortedMap().forEach { (key, value) ->
                item { MetadataField(key.replace('_', ' '), formatMobileFieldValue(value)) }
            }
            if (imageBitmap != null) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Image preview", fontWeight = FontWeight.SemiBold)
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = node.title,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(onClick = { openUri(assetUri, node.mimeType) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Open full image")
                            }
                        }
                    }
                }
            } else if (node.mimeType?.startsWith("video/") == true && assetUri != null) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Video", fontWeight = FontWeight.SemiBold)
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        val controller = MediaController(ctx)
                                        controller.setAnchorView(this)
                                        setMediaController(controller)
                                        setVideoURI(assetUri)
                                        setOnPreparedListener { mediaPlayer: MediaPlayer ->
                                            mediaPlayer.isLooping = false
                                        }
                                    }
                                },
                                update = { view ->
                                    view.setVideoURI(assetUri)
                                },
                                modifier = Modifier.fillMaxWidth().height(240.dp)
                            )
                            OutlinedButton(onClick = { openUri(assetUri, node.mimeType) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Open in video app")
                            }
                        }
                    }
                }
            } else if ((node.mimeType == "application/pdf" || node.assetPath?.lowercase()?.endsWith(".pdf") == true) && assetUri != null) {
                item {
                    ActionField("Document", "Open this PDF in your phone's document viewer.") {
                        openUri(assetUri, "application/pdf")
                    }
                }
            }
            if (node.body.isNotBlank()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Contents", fontWeight = FontWeight.SemiBold)
                            Text(node.body)
                        }
                    }
                }
            }
            node.intakeAnalysis?.let { analysis ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Intake analysis", fontWeight = FontWeight.SemiBold)
                            analysis.suggestedType?.takeIf { it.isNotBlank() }?.let {
                                MetadataField("Suggested type", it)
                            }
                            analysis.suggestedSummary?.takeIf { it.isNotBlank() }?.let {
                                MetadataField("Suggested summary", it)
                            }
                            if (analysis.mentionRelationships.isNotEmpty()) {
                                Text("${analysis.mentionRelationships.size} mention relationship candidate(s) were detected from the imported text.", color = Color(0xFFC6D4E6))
                            }
                            if (analysis.linkSuggestions.isNotEmpty()) {
                                Text("${analysis.linkSuggestions.size} link candidate(s) were detected.", color = Color(0xFFC6D4E6))
                            }
                        }
                    }
                }
            }
            if (node.relationships.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Relationships", fontWeight = FontWeight.SemiBold)
                            node.relationships.forEach { relationship ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${relationship.type} -> ${relationship.target}", fontWeight = FontWeight.SemiBold)
                                    relationship.summary?.takeIf { it.isNotBlank() }?.let {
                                        Text(it, color = Color(0xFFAFBDD2))
                                    }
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
private fun MetadataField(label: String, value: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFF95ABC6), style = MaterialTheme.typography.labelMedium)
            Text(value)
        }
    }
}

@Composable
private fun ActionField(label: String, value: String, onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101823))) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, color = Color(0xFF95ABC6), style = MaterialTheme.typography.labelMedium)
            Text(value)
            OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
                Text("Open")
            }
        }
    }
}

@Composable
private fun <T> RegistryChoiceField(
    label: String,
    value: String,
    supportingText: String? = null,
    options: List<T>,
    optionKey: (T) -> String,
    optionLabel: (T) -> String,
    optionDescription: (T) -> String?,
    onSelected: (T) -> Unit
) {
    var dialogOpen by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { dialogOpen = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFF95ABC6), style = MaterialTheme.typography.labelMedium)
            Text(value, color = Color.White)
            supportingText?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color(0xFFAFBDD2), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (dialogOpen) {
        AlertDialog(
            onDismissRequest = { dialogOpen = false },
            title = { Text("Choose $label") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(options, key = optionKey) { option ->
                        Card(
                            onClick = {
                                onSelected(option)
                                dialogOpen = false
                            },
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF111925)),
                            border = BorderStroke(1.dp, Color(0xFF223249))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(optionLabel(option), fontWeight = FontWeight.SemiBold)
                                optionDescription(option)?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = Color(0xFFAFBDD2), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { dialogOpen = false }) {
                    Text("Close")
                }
            }
        )
    }
}

private fun repositoryMediaKind(mimeType: String): String = when {
    mimeType.startsWith("image/") -> "image"
    mimeType == "application/pdf" -> "document"
    mimeType.startsWith("audio/") -> "audio"
    mimeType.startsWith("video/") -> "video"
    mimeType.startsWith("text/") -> "text"
    else -> "file"
}

private fun formatMobileFieldValue(value: Any?): String = when (value) {
    null -> ""
    is List<*> -> value.joinToString(", ") { it?.toString().orEmpty() }
    else -> value.toString()
}

private fun parseMobileExtraFields(
    fields: Map<String, String>,
    definitions: List<ProtocolEditableFieldDef> = emptyList()
): Map<String, Any?> {
    val byKey = definitions.associateBy { it.key }
    return fields.mapValues { (key, value) ->
        val definition = byKey[key]
        when (definition?.valueKind) {
            "boolean" -> value.equals("true", ignoreCase = true)
            "string_list", "list" -> value.split(",").mapNotNull { item ->
                item.trim().takeIf { it.isNotBlank() }
            }
            else -> {
                val trimmed = value.trim()
                if (definition == null && trimmed.contains(",")) {
                    trimmed.split(",").mapNotNull { item ->
                        item.trim().takeIf { it.isNotBlank() }
                    }
                } else {
                    value
                }
            }
        }
    }
}

@Composable
private fun xanaDarkColors() = darkColorScheme(
    primary = Color(0xFF59E1D5),
    secondary = Color(0xFF8BC34A),
    tertiary = Color(0xFFFFB74D),
    background = Color(0xFF070B10),
    surface = Color(0xFF0D121A),
    surfaceVariant = Color(0xFF151C27)
)
