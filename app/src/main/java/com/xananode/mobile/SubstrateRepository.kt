package com.xananode.mobile

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class MobileWorkspaceCreateRequest(
    val name: String,
    val namespace: String,
    val authorName: String = "",
    val authorId: String = "",
    val authorEmail: String = "",
    val repositoryUrl: String = "local",
    val defaultBranch: String = "main",
    val includeStarterTrail: Boolean = false
)

class SubstrateRepository(private val context: Context) {
    private val workspacesRoot = (
        context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)?.let { File(it, "workspaces") }
            ?: File(context.filesDir, "workspaces")
        ).apply { mkdirs() }
    private val exportsRoot = (
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "exports") }
            ?: File(context.filesDir, "exports")
        ).apply { mkdirs() }

    fun workspaceStoragePath(): String = workspacesRoot.absolutePath

    fun exportStoragePath(): String = exportsRoot.absolutePath

    fun loadNodeTypeRegistry(): List<ProtocolNodeTypeDef> = loadCanonicalNodeTypes(context)

    fun loadBootstrapAssets(): MobileBootstrapAssets = loadMobileBootstrapAssets(context)

    fun createPendingCaptureUri(kind: String, extension: String): Uri {
        val baseDir = when (kind) {
            "video" -> context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            else -> context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        } ?: context.filesDir
        val captureDir = File(baseDir, "captures").apply { mkdirs() }
        val target = File(captureDir, "capture-${System.currentTimeMillis()}.$extension")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            target
        )
    }

    fun resolveWorkspaceAssetFile(workspaceKey: String, assetPath: String?): File? {
        val clean = assetPath?.trim().orEmpty()
        if (clean.isBlank()) return null
        val root = File(workspacesRoot, workspaceKey).canonicalFile
        val target = File(root, clean.replace('/', File.separatorChar)).canonicalFile
        if (!target.path.startsWith(root.path)) return null
        return target.takeIf { it.exists() && it.isFile }
    }

    fun workspaceAssetUri(workspaceKey: String, assetPath: String?): Uri? {
        val file = resolveWorkspaceAssetFile(workspaceKey, assetPath) ?: return null
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun listWorkspaces(): List<WorkspaceSummary> {
        return workspacesRoot.listFiles()
            ?.filter { File(it, "substrate.json").exists() }
            ?.sortedByDescending { it.lastModified() }
            ?.mapNotNull { dir ->
                runCatching { loadWorkspace(dir.name).summary }.getOrNull()
            }
            .orEmpty()
    }

    fun createWorkspace(request: MobileWorkspaceCreateRequest): WorkspaceState {
        val assets = loadBootstrapAssets()
        val name = request.name.trim().ifBlank { "New XanaNode Substrate" }
        val namespace = slugify(request.namespace.trim().ifBlank { request.name }, "substrate")
        require(namespace !in assets.registeredNamespaces) {
            "Namespace $namespace is already registered. Choose a namespace you control."
        }
        val key = uniqueDirName(namespace)
        val dir = File(workspacesRoot, key)
        initWorkspaceDir(dir, request.copy(name = name, namespace = namespace), assets)
        return loadWorkspace(key)
    }

    fun loadWorkspace(key: String): WorkspaceState {
        val dir = File(workspacesRoot, key)
        val manifestFile = File(dir, "substrate.json")
        val manifestJson = JSONObject(manifestFile.readText())
        val manifest = WorkspaceManifest(
            id = manifestJson.optString("id"),
            name = manifestJson.optString("name"),
            version = manifestJson.optString("version", "0.1.0"),
            namespace = manifestJson.optString("namespace"),
            schemaVersion = manifestJson.optString("schema_version", "xananode-core@0.5.0"),
            repositoryUrl = manifestJson.optJSONObject("repository")?.optString("url", "local") ?: "local",
            defaultBranch = manifestJson.optJSONObject("repository")?.optString("default_branch", "main") ?: "main",
            imports = manifestJson.optJSONArray("imports")?.toStringList().orEmpty().ifEmpty { listOf("xananode:core") }
        )
        val nodesDir = File(dir, "content/nodes")
        val markdownNodes = nodesDir.takeIf { it.exists() }
            ?.walkTopDown()
            ?.filter { it.isFile && it.extension.equals("md", true) }
            ?.sortedBy { it.name }
            ?.map { file -> nodeFromMarkdown(file.readText(), file.relativeTo(dir).path.replace(File.separatorChar, '/'), manifest.namespace) }
            ?.toList()
            .orEmpty()
        val protocolNodes = loadProtocolNodes(dir, manifest.namespace)
        val nodes = mergeWorkspaceNodes(markdownNodes, protocolNodes)
        val summary = WorkspaceSummary(
            key = key,
            name = manifest.name,
            namespace = manifest.namespace,
            pathLabel = dir.absolutePath,
            nodeCount = nodes.size
        )
        return WorkspaceState(summary, manifest, nodes)
    }

    fun saveNode(workspaceKey: String, node: MobileNode): WorkspaceState {
        val state = loadWorkspace(workspaceKey)
        val dir = File(workspacesRoot, workspaceKey)
        val existing = state.nodes.firstOrNull { it.id == node.id }
        val normalizedId = when {
            node.id.isBlank() -> deriveNodeId(null, node.title, node.type)
            node.id.startsWith("draft-") -> deriveNodeId(null, node.title, node.type)
            existing == null && node.id.startsWith("node-") -> deriveNodeId(null, node.title, node.type)
            else -> deriveNodeId(node.id, node.title, node.type)
        }
        val targetSourceFile = existing?.sourceFile
            ?: node.sourceFile
            ?: defaultSourceFileForNode(dir, state, node.copy(id = normalizedId))
        val normalized = node.copy(
            id = normalizedId,
            updatedAt = isoNow(),
            sourceFile = targetSourceFile
        )
        val targetFile = File(dir, normalized.sourceFile!!)
        targetFile.parentFile?.mkdirs()
        when {
            normalized.sourceFile.endsWith(".json", true) -> {
                writeProtocolNodeFile(
                    targetFile = targetFile,
                    existingFile = existing?.sourceFile?.let { File(dir, it) }?.takeIf { it.exists() },
                    node = normalized,
                    namespace = state.manifest.namespace
                )
            }
            else -> targetFile.writeText(encodeFrontMatter(normalized, state.manifest.namespace))
        }
        existing?.sourceFile
            ?.takeIf { it != normalized.sourceFile }
            ?.let { File(dir, it).delete() }
        return loadWorkspace(workspaceKey)
    }

    fun duplicateNodeTemplate(node: MobileNode): MobileNode {
        val nextId = "${node.id}-${UUID.randomUUID().toString().take(6)}"
        return node.copy(
            id = nextId,
            title = "${node.title} Copy",
            summary = "",
            body = "",
            sourceUrl = null,
            assetPath = null,
            assetRole = null,
            mediaType = null,
            mimeType = null,
            relationships = emptyList(),
            trailNodes = emptyList(),
            createdAt = isoNow(),
            updatedAt = isoNow(),
            sourceFile = null
        )
    }

    fun stageMediaDraft(workspaceKey: String, uri: Uri, notes: String = ""): MobileNode {
        val dir = File(workspacesRoot, workspaceKey)
        val workspace = loadWorkspace(workspaceKey)
        val fileName = readDisplayName(uri) ?: "capture-${System.currentTimeMillis()}"
        val fileSize = readSize(uri)
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]+"), "-")
        val mimeType = context.contentResolver.getType(uri) ?: guessMimeType(fileName)
        val mediaSubtype = mediaSubtypeFor(mimeType, fileName)
        val nodeType = nodeTypeForCapturedAsset(mimeType, fileName)
        val assetRelativePath = uniqueAssetPath(dir, if (nodeType == "source") "assets/sources/imported" else "assets/media/imported", safeName)
        val assetFile = File(dir, assetRelativePath)
        assetFile.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            assetFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Unable to read media")
        val title = fileName.substringBeforeLast('.').replace('-', ' ').replace('_', ' ').trim().ifBlank { "Captured Media" }
        val extractedText = readTextIntake(uri, mimeType, fileName)
        val analysis = extractedText
            ?.takeIf { it.isNotBlank() }
            ?.let { analyzeTextIntake(it, title, workspace.nodes) }
        val relationships = analysis?.mentionRelationships.orEmpty()
        val summary = analysis?.suggestedSummary ?: "Captured on mobile and staged as a substrate media draft for review."
        return MobileNode(
            id = deriveNodeId(null, title, nodeType),
            title = title,
            type = nodeType,
            subtype = mediaSubtype,
            summary = summary,
            body = buildString {
                append("# $title\n\n")
                append("Captured in XanaNode Mobile as a substrate draft.\n\n")
                append("- Original file: $fileName\n")
                append("- MIME type: ${mimeType ?: "unknown"}\n")
                append("- File size: ${formatBytes(fileSize)}\n")
                append("- Stored asset path: $assetRelativePath\n")
                if (!extractedText.isNullOrBlank()) {
                    append("\n## Extracted text excerpt\n\n")
                    append(extractedText.trim())
                    append('\n')
                }
                if (notes.isNotBlank()) {
                    append("\n## Notes\n\n")
                    append(notes.trim())
                    append('\n')
                }
            },
            assetPath = assetRelativePath,
            assetRole = "captured_media",
            mediaType = mediaKindFor(mimeType),
            mimeType = mimeType,
            draftOnly = true,
            reviewStatus = "draft",
            capturedVia = "xananode-mobile-media-import",
            relationships = relationships,
            intakeAnalysis = analysis
        )
    }

    fun importMediaAsNode(workspaceKey: String, uri: Uri, notes: String = ""): WorkspaceState {
        val node = stageMediaDraft(workspaceKey, uri, notes)
        saveNode(workspaceKey, node)
        return loadWorkspace(workspaceKey)
    }

    fun stageUrlDraft(rawUrl: String, notes: String = ""): MobileNode {
        val cleanUrl = rawUrl.trim()
        val uri = runCatching { URI(cleanUrl) }.getOrNull()
        val host = uri?.host?.removePrefix("www.") ?: "source"
        val title = host.replace('.', ' ').split(' ').joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }.ifBlank { cleanUrl }
        return MobileNode(
            id = deriveNodeId(null, title, "source"),
            title = title,
            type = "source",
            subtype = if ((uri?.scheme ?: "").startsWith("http")) "website" else "external_reference",
            summary = "Captured on mobile as a source draft for later review, linking, and federation.",
            body = buildString {
                append("# $title\n\n")
                append("Captured in XanaNode Mobile as a source draft.\n\n")
                append("- URL: $cleanUrl\n")
                append("- Host: ${uri?.host ?: "unknown"}\n")
                if (notes.isNotBlank()) {
                    append("\n## Notes\n\n")
                    append(notes.trim())
                    append('\n')
                }
            },
            sourceUrl = cleanUrl,
            draftOnly = true,
            reviewStatus = "draft",
            capturedVia = "xananode-mobile-url-capture"
        )
    }

    fun captureUrlAsNode(workspaceKey: String, rawUrl: String, notes: String = ""): WorkspaceState {
        val node = stageUrlDraft(rawUrl, notes)
        saveNode(workspaceKey, node)
        return loadWorkspace(workspaceKey)
    }

    fun deleteNode(workspaceKey: String, nodeId: String): WorkspaceState {
        val state = loadWorkspace(workspaceKey)
        val target = state.nodes.firstOrNull { it.id == nodeId } ?: return state
        val dir = File(workspacesRoot, workspaceKey)
        target.sourceFile?.let { File(dir, it).delete() }
        return loadWorkspace(workspaceKey)
    }

    fun exportWorkspace(workspaceKey: String): File {
        val dir = File(workspacesRoot, workspaceKey)
        val manifest = JSONObject(File(dir, "substrate.json").readText())
        val namespace = manifest.optString("namespace", workspaceKey)
        val state = loadWorkspace(workspaceKey)
        val archive = JSONObject()
        archive.put("kind", "xananode.substrate")
        archive.put("media_type", "application/vnd.xananode.substrate+json+gzip")
        archive.put("archive_version", "0.1.0")
        archive.put("created_at", isoNow())
        archive.put("source", JSONObject().put("repository", "mobile-local"))
        archive.put("manifest", manifest)
        val files = JSONArray()
        dir.walkTopDown()
            .filter { it.isFile && !it.path.replace(File.separatorChar, '/').contains("/public/") && !it.path.replace(File.separatorChar, '/').contains("/.hugo_cache/") }
            .forEach { file ->
                val relativePath = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                files.put(
                    JSONObject()
                        .put("path", relativePath)
                        .put("encoding", "base64")
                        .put("content", android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP))
                )
        }
        archive.put("files", files)
        val bundle = JSONObject()
            .put("format", "xananode.substrate-bundle@0.1.0")
            .put("generated_at", isoNow())
            .put("manifest", manifest)
            .put(
                "counts",
                JSONObject()
                    .put("nodes", state.nodes.size)
            )
            .put("nodes", JSONArray().apply {
                state.nodes.forEach { put(protocolJsonForNode(it, state.manifest.namespace)) }
            })
            .put("relationships", JSONObject(File(dir, "relationships.json").takeIf { it.exists() }?.readText() ?: "{\"relationships\":[]}").optJSONArray("relationships") ?: JSONArray())

        val archiveName = "$namespace-main-mobile.substrate"
        val target = File(exportsRoot, archiveName)
        GZIPOutputStream(target.outputStream()).bufferedWriter().use { writer ->
            writer.write(archive.toString())
        }
        File(exportsRoot, "$namespace-main-mobile.bundle.json").writeText(bundle.toString(2))
        val jsonlLines = buildList {
            add(
                JSONObject()
                    .put("record_type", "bundle_manifest")
                    .put("format", "xananode.substrate-bundle@0.1.0")
                    .put("generated_at", bundle.optString("generated_at"))
                    .put("manifest", manifest)
                    .put("counts", bundle.optJSONObject("counts") ?: JSONObject())
                    .toString()
            )
            val bundleNodes = bundle.optJSONArray("nodes") ?: JSONArray()
            for (index in 0 until bundleNodes.length()) {
                add(JSONObject().put("record_type", "node").put("node", bundleNodes.getJSONObject(index)).toString())
            }
            val bundleRelationships = bundle.optJSONArray("relationships") ?: JSONArray()
            for (index in 0 until bundleRelationships.length()) {
                add(JSONObject().put("record_type", "relationship").put("relationship", bundleRelationships.getJSONObject(index)).toString())
            }
        }
        File(exportsRoot, "$namespace-main-mobile.bundle.jsonl").writeText(jsonlLines.joinToString("\n", postfix = "\n"))
        return target
    }

    fun copyExportToUri(exportFile: File, uri: Uri) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            exportFile.inputStream().use { input -> input.copyTo(out) }
        }
    }

    fun importArchive(uri: Uri): WorkspaceState {
        val fileName = readDisplayName(uri).orEmpty().lowercase()
        val rawText = context.contentResolver.openInputStream(uri)?.use { input ->
            when {
                fileName.endsWith(".substrate") -> GZIPInputStream(input).bufferedReader().readText()
                else -> input.bufferedReader().readText()
            }
        } ?: error("Unable to read archive")
        val manifest: JSONObject
        val dir: File
        if (fileName.endsWith(".substrate")) {
            val archive = JSONObject(rawText)
            require(archive.optString("kind") == "xananode.substrate") { "Not a XanaNode substrate archive" }
            manifest = archive.optJSONObject("manifest") ?: JSONObject()
            val name = manifest.optString("name", "Imported Substrate")
            val namespace = manifest.optString("namespace", slugify(name, "substrate"))
            val key = uniqueDirName(namespace)
            dir = File(workspacesRoot, key)
            dir.mkdirs()
            val files = archive.optJSONArray("files") ?: JSONArray()
            for (index in 0 until files.length()) {
                val file = files.getJSONObject(index)
                val relativePath = file.optString("path")
                val target = File(dir, relativePath)
                target.parentFile?.mkdirs()
                val content = android.util.Base64.decode(file.optString("content"), android.util.Base64.DEFAULT)
                target.writeBytes(content)
            }
        } else if (fileName.endsWith(".jsonl")) {
            val previewManifest = readBundleJsonlManifest(rawText)
            val name = previewManifest.optString("name", "Imported Substrate")
            val namespace = previewManifest.optString("namespace", slugify(name, "substrate"))
            val key = uniqueDirName(namespace)
            dir = File(workspacesRoot, key)
            dir.mkdirs()
            manifest = importBundleJsonl(rawText, dir)
        } else {
            val value = parseJsonValue(rawText)
            val previewManifest = (value as? JSONObject)?.optJSONObject("manifest") ?: JSONObject()
            val name = previewManifest.optString("name", "Imported Substrate")
            val namespace = previewManifest.optString("namespace", slugify(name, "substrate"))
            val key = uniqueDirName(namespace)
            dir = File(workspacesRoot, key)
            dir.mkdirs()
            manifest = importBundleJson(value, dir)
        }
        val name = manifest.optString("name", "Imported Substrate")
        val namespace = manifest.optString("namespace", slugify(name, "substrate"))
        val key = dir.name
        if (!File(dir, "substrate.json").exists()) {
            initWorkspaceDir(
                dir = dir,
                request = MobileWorkspaceCreateRequest(
                    name = name,
                    namespace = namespace,
                    authorName = "Imported Substrate Author",
                    authorId = "imported-substrate-author",
                    repositoryUrl = manifest.optJSONObject("repository")?.optString("url", "local") ?: "local",
                    defaultBranch = manifest.optJSONObject("repository")?.optString("default_branch", "main") ?: "main"
                )
            )
        }
        return loadWorkspace(key)
    }

    fun health(workspaceKey: String): HealthSnapshot {
        val state = loadWorkspace(workspaceKey)
        val issues = mutableListOf<String>()
        val facts = mutableListOf<String>()
        if (state.nodes.isEmpty()) facts += "No nodes yet."
        if (state.nodes.any { it.title.isBlank() }) issues += "One or more nodes are missing titles."
        facts += "${state.nodes.size} local nodes"
        facts += "Namespace ${state.manifest.namespace}"
        facts += "${state.nodes.count { it.draftOnly }} draft nodes"
        state.nodes.firstOrNull { it.type == "trail" && it.id == "start-here" }?.let {
            facts += "Includes optional starter trail"
        }
        return HealthSnapshot(issues, facts)
    }

    private fun loadProtocolNodes(dir: File, namespace: String): List<MobileNode> {
        val relationshipsBySource = loadProtocolRelationshipsBySource(dir)
        val records = linkedMapOf<String, Pair<JSONObject, String?>>()

        fun collectNodeRecord(raw: Any?, sourceFile: String? = null) {
            when (raw) {
                is JSONObject -> {
                    val nestedNodes = raw.optJSONArray("nodes")
                    if (nestedNodes != null) {
                        for (index in 0 until nestedNodes.length()) collectNodeRecord(nestedNodes.opt(index), sourceFile)
                    } else if (raw.optString("id").isNotBlank()) {
                        records.putIfAbsent(raw.optString("id"), raw to sourceFile)
                    }
                }
                is JSONArray -> {
                    for (index in 0 until raw.length()) collectNodeRecord(raw.opt(index), sourceFile)
                }
            }
        }

        val perNodeDir = File(dir, "nodes")
        if (perNodeDir.exists()) {
            perNodeDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("json", true) }
                .sortedBy { it.relativeTo(dir).path }
                .forEach { file ->
                    runCatching { parseJsonValue(file.readText()) }.getOrNull()?.let { parsed ->
                        collectNodeRecord(parsed, file.relativeTo(dir).path.replace(File.separatorChar, '/'))
                    }
                }
        }

        if (records.isEmpty()) {
            val bundleFile = File(dir, "substrate-bundle.json")
            if (bundleFile.exists()) {
                collectNodeRecord(parseJsonValue(bundleFile.readText()), "substrate-bundle.json")
            }
        }

        if (records.isEmpty()) {
            val bundledNodes = File(dir, "nodes.json")
            if (bundledNodes.exists()) {
                collectNodeRecord(parseJsonValue(bundledNodes.readText()))
            }
        }

        if (records.isEmpty()) {
            val bundleJsonl = File(dir, "substrate-bundle.jsonl")
            if (bundleJsonl.exists()) {
                loadNodesFromBundleJsonl(bundleJsonl).forEach { (nodeJson, sourceFile) ->
                    records.putIfAbsent(nodeJson.optString("id"), nodeJson to sourceFile)
                }
            }
        }

        return records.values.map { (nodeJson, sourceFile) ->
            val protocolId = nodeJson.optString("id")
            val relationships = relationshipsBySource[protocolId].orEmpty()
            nodeFromProtocolJson(nodeJson.toMap(), namespace, relationships, sourceFile)
        }
    }

    private fun loadProtocolRelationshipsBySource(dir: File): Map<String, List<MobileRelationship>> {
        val file = File(dir, "relationships.json")
        val bundleFile = File(dir, "substrate-bundle.json")
        val bundleJsonl = File(dir, "substrate-bundle.jsonl")
        val raw = when {
            file.exists() -> runCatching { parseJsonValue(file.readText()) }.getOrNull()
            bundleFile.exists() -> runCatching { parseJsonValue(bundleFile.readText()) }.getOrNull()
            else -> null
        }
        if (raw == null && !bundleJsonl.exists()) return emptyMap()
        val relationships = when (raw) {
            is JSONObject -> raw.optJSONArray("relationships")
            is JSONArray -> raw
            else -> null
        }

        if (relationships == null && bundleJsonl.exists()) {
            return relationshipsFromBundleJsonl(bundleJsonl)
        }
        relationships ?: return emptyMap()

        val grouped = linkedMapOf<String, MutableList<MobileRelationship>>()
        for (index in 0 until relationships.length()) {
            val entry = relationships.optJSONObject(index) ?: continue
            val source = entry.optString("source")
            val target = entry.optString("target")
            if (source.isBlank() || target.isBlank()) continue
            grouped.getOrPut(source) { mutableListOf() }.add(
                MobileRelationship(
                    type = entry.optString("type", "related_to"),
                    target = target,
                    summary = entry.optString("summary").takeIf { it.isNotBlank() }
                )
            )
        }
        return grouped
    }

    private fun mergeWorkspaceNodes(markdownNodes: List<MobileNode>, protocolNodes: List<MobileNode>): List<MobileNode> {
        val merged = linkedMapOf<String, MobileNode>()
        for (node in protocolNodes) {
            val key = node.protocolId?.ifBlank { node.id } ?: node.id
            merged[key] = node
        }
        for (node in markdownNodes) {
            val key = node.protocolId?.ifBlank { node.id } ?: node.id
            merged[key] = node
        }
        return merged.values.sortedWith(compareBy<MobileNode>({ it.type }, { it.title.lowercase() }))
    }

    private fun initWorkspaceDir(
        dir: File,
        request: MobileWorkspaceCreateRequest,
        assets: MobileBootstrapAssets = loadBootstrapAssets()
    ) {
        listOf(
            "content/nodes",
            "nodes",
            "assets/media",
            "assets/sources",
            "assets/projection",
            "schemas",
            "reports",
            "packs",
            "imports",
            ".xananode"
        ).forEach { relative -> File(dir, relative).mkdirs() }

        val maintainers = JSONArray().apply {
            if (request.authorId.isNotBlank() || request.authorName.isNotBlank()) {
                put(
                    JSONObject()
                        .put("id", request.authorId.ifBlank { slugify(request.authorName, "author") })
                        .put("name", request.authorName.ifBlank { "Unassigned Author" })
                )
            }
        }

        val manifest = JSONObject(assets.substrateTemplate.toString())
            .put("id", request.namespace)
            .put("name", request.name)
            .put("namespace", request.namespace)
            .put(
                "repository",
                JSONObject()
                    .put("type", "git")
                    .put("url", request.repositoryUrl.ifBlank { "local" })
                    .put("default_branch", request.defaultBranch.ifBlank { "main" })
            )
            .put("maintainers", maintainers)
        File(dir, "substrate.json").writeText(manifest.toString(2))

        val workspaceSettings = JSONObject(assets.workspaceTemplate.toString())
            .put("created_at", isoNow())
            .put("updated_at", isoNow())
        File(dir, ".xananode/workspace.json").writeText(workspaceSettings.toString(2))

        val authorEntries = JSONArray().apply {
            if (request.authorId.isNotBlank() || request.authorName.isNotBlank()) {
                put(
                    JSONObject()
                        .put("id", request.authorId.ifBlank { slugify(request.authorName, "author") })
                        .put("name", request.authorName.ifBlank { "Unassigned Author" })
                        .put("email", request.authorEmail.ifBlank { JSONObject.NULL })
                        .put("website", JSONObject.NULL)
                        .put("github", JSONObject.NULL)
                        .put(
                            "branding",
                            JSONObject()
                                .put("brand_name", "XanaNode Mobile")
                                .put("tagline", "Relationships preserve knowledge")
                                .put("icon_media", "xananode.canonical:media/xananode-icon")
                                .put("reason", "Created through the official XanaNode Mobile authoring tool.")
                        )
                        .put("roles", JSONArray().put("maintainer").put("author"))
                        .put("created_at", isoNow())
                        .put("updated_at", isoNow())
                )
            }
        }

        val authors = JSONObject(assets.authorsTemplate.toString())
            .put(
                "default_author_id",
                request.authorId.ifBlank {
                    if (request.authorName.isNotBlank()) slugify(request.authorName, "author") else JSONObject.NULL
                }
            )
            .put("authors", authorEntries)
        File(dir, ".xananode/authors.json").writeText(authors.toString(2))

        if (request.includeStarterTrail) {
            val starter = MobileNode(
                id = "start-here",
                title = "Start Here",
                type = "trail",
                subtype = "introductory",
                summary = "An optional starter trail for this substrate.",
                body = "# Start Here\n\nThis trail is ready for your first path through the substrate.\n",
                draftOnly = false,
                reviewStatus = "ready",
                trailNodes = emptyList()
            )
            File(dir, "content/nodes/start-here.md").writeText(encodeFrontMatter(starter, request.namespace))
        }
        File(dir, "README.md").writeText(
            """
            # ${request.name}

            This substrate was created by XanaNode-Mobile.

            Namespace: `${request.namespace}`
            Default author: `${request.authorName}` (`${request.authorId}`)
            Repository: `${request.repositoryUrl.ifBlank { "local" }}` on branch `${request.defaultBranch.ifBlank { "main" }}`

            This workspace follows the same substrate and workspace scaffolding expected by XanaNode Core SDK and XanaNode Workspace so it can be validated, exported, and federated with the rest of the stack.
            """.trimIndent()
        )
    }

    private fun uniqueDirName(base: String): String {
        var candidate = base
        var index = 2
        while (File(workspacesRoot, candidate).exists()) {
            candidate = "$base-$index"
            index++
        }
        return candidate
    }

    private fun readDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                return cursor.getString(nameIndex)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun readSize(uri: Uri): Long {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && cursor.moveToFirst()) {
                return cursor.getLong(sizeIndex)
            }
        }
        return 0L
    }

    private fun uniqueAssetPath(dir: File, parent: String, fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var candidate = "$parent/$fileName"
        var index = 2
        while (File(dir, candidate).exists()) {
            candidate = "$parent/$stem-$index$ext"
            index++
        }
        return candidate.replace('\\', '/')
    }

    private fun guessMimeType(fileName: String): String? = when (fileName.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "txt", "md" -> "text/plain"
        "json" -> "application/json"
        else -> null
    }

    private fun nodeTypeForCapturedAsset(mimeType: String?, fileName: String): String = when {
        mimeType?.startsWith("image/") == true -> "media"
        mimeType?.startsWith("audio/") == true -> "media"
        mimeType?.startsWith("video/") == true -> "media"
        mimeType == "application/pdf" -> "source"
        mimeType?.startsWith("text/") == true -> "source"
        fileName.substringAfterLast('.', "").lowercase() in setOf("txt", "md", "markdown", "json", "jsonl", "csv", "xml", "yaml", "yml", "html", "htm", "doc", "docx", "rtf", "xlsx") -> "source"
        else -> "media"
    }

    private fun mediaSubtypeFor(mimeType: String?, fileName: String): String = when {
        mimeType?.startsWith("image/") == true -> "image"
        mimeType == "application/pdf" -> "document"
        mimeType?.startsWith("audio/") == true -> "audio"
        mimeType?.startsWith("video/") == true -> "video"
        fileName.substringAfterLast('.', "").equals("pdf", true) -> "document"
        else -> "file"
    }

    private fun mediaKindFor(mimeType: String?): String = when {
        mimeType?.startsWith("image/") == true -> "image"
        mimeType == "application/pdf" -> "document"
        mimeType?.startsWith("audio/") == true -> "audio"
        mimeType?.startsWith("video/") == true -> "video"
        mimeType?.startsWith("text/") == true -> "text"
        else -> "file"
    }

    private fun readTextIntake(uri: Uri, mimeType: String?, fileName: String, maxChars: Int = 16000): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val isTextLike = mimeType?.startsWith("text/") == true ||
            mimeType == "application/json" ||
            ext in setOf("txt", "md", "markdown", "csv", "json", "jsonl", "xml", "yaml", "yml", "html", "htm")
        if (!isTextLike) return null
        return context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            val buffer = CharArray(maxChars)
            val count = reader.read(buffer, 0, maxChars)
            if (count <= 0) "" else String(buffer, 0, count)
        }
    }

    private fun analyzeTextIntake(text: String, title: String, existingNodes: List<MobileNode>): MobileIntakeAnalysis {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        val suggestedSummary = firstMeaningfulSentence(cleaned)
        val suggestedType = when {
            cleaned.contains("?") -> "question"
            Regex("\\b(i observed|we observed|field note|observed that)\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) -> "observation"
            Regex("\\b(should|must|need to|requires|proves|shows that|argues that)\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) -> "claim"
            Regex("\\b(protocol|concept|means|is defined as|refers to)\\b", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) -> "concept"
            else -> "source"
        }
        val matches = existingNodes
            .filter { it.title.isNotBlank() && !it.title.equals(title, true) }
            .mapNotNull { node ->
                val phrase = node.title.trim()
                val found = Regex("(^|[^A-Za-z0-9_])${Regex.escape(phrase)}(?=$|[^A-Za-z0-9_])", RegexOption.IGNORE_CASE).find(cleaned)
                if (found != null) {
                    MobileIntakeLinkCandidate(
                        target = node.protocolId?.takeIf { it.isNotBlank() } ?: node.id,
                        phrase = phrase,
                        confidence = 0.72
                    )
                } else null
            }
            .distinctBy { it.target }
            .take(8)
        val mentionRelationships = matches.map {
            MobileRelationship(
                type = "mentions",
                target = it.target,
                summary = "This imported text mentions ${it.phrase ?: "an existing node"}."
            )
        }
        return MobileIntakeAnalysis(
            sourceKind = "text_file",
            suggestedType = suggestedType,
            suggestedSummary = suggestedSummary,
            mentionRelationships = mentionRelationships,
            linkSuggestions = matches,
            transclusionSuggestions = emptyList()
        )
    }

    private fun firstMeaningfulSentence(text: String): String {
        val match = Regex("(.{24,240}?[.!?])(\\s|$)").find(text)
        return match?.groupValues?.get(1)?.trim()
            ?: text.take(220).trim()
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "unknown"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format("%.1f %s", value, units[index])
    }

    private fun defaultSourceFileForNode(dir: File, state: WorkspaceState, node: MobileNode): String {
        val prefersJson = prefersJsonAuthoring(dir, state)
        return if (prefersJson) {
            val typeLabel = node.type.substringAfterLast(':').substringAfterLast('/').ifBlank { "node" }
            "nodes/${slugify(typeLabel, "node")}_${node.id}.json"
        } else {
            "content/nodes/${node.id}.md"
        }
    }

    private fun prefersJsonAuthoring(dir: File, state: WorkspaceState): Boolean {
        if (state.nodes.any { it.sourceFile?.endsWith(".json", true) == true } &&
            state.nodes.none { it.sourceFile?.endsWith(".md", true) == true }
        ) {
            return true
        }
        if (state.nodes.any { it.sourceFile?.endsWith(".md", true) == true } &&
            state.nodes.none { it.sourceFile?.endsWith(".json", true) == true }
        ) {
            return false
        }
        val perNodeJsonDir = File(dir, "nodes")
        if (perNodeJsonDir.exists() && perNodeJsonDir.walkTopDown().any { it.isFile && it.extension.equals("json", true) }) {
            return true
        }
        if (File(dir, "nodes.json").exists()) return true
        return false
    }

    private fun writeProtocolNodeFile(
        targetFile: File,
        existingFile: File?,
        node: MobileNode,
        namespace: String
    ) {
        val base = existingFile
            ?.takeIf { it.exists() }
            ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            ?: JSONObject()

        val protocolId = node.protocolId?.takeIf { it.isNotBlank() } ?: protocolIdFor(node.id, node.type, namespace)
        base.put("id", protocolId)
        base.put("title", node.title)
        base.put("type", node.type)
        putOptionalString(base, "subtype", node.subtype)
        putOptionalStringList(base, "subtypes", node.additionalSubtypes)
        base.put("summary", node.summary)
        base.put("content", node.body)
        putOptionalString(base, "source_url", node.sourceUrl)
        putOptionalString(base, "asset_path", node.assetPath)
        putOptionalString(base, "asset_role", node.assetRole)
        putOptionalString(base, "media_type", node.mediaType)
        putOptionalString(base, "mime_type", node.mimeType)
        putOptionalString(base, "created_by", node.createdBy)
        putOptionalString(base, "captured_via", node.capturedVia)
        putOptionalString(base, "review_status", node.reviewStatus)
        putOptionalString(base, "created_at", node.createdAt)
        putOptionalString(base, "updated_at", node.updatedAt)

        if (node.trailNodes.isNotEmpty()) {
            base.put("nodes", JSONArray(node.trailNodes))
            base.remove("trail_nodes")
        } else {
            base.remove("nodes")
            base.remove("trail_nodes")
        }

        if (node.relationships.isNotEmpty()) {
            val relationshipArray = JSONArray()
            node.relationships.forEach { relationship ->
                val entry = JSONObject()
                    .put("type", relationship.type)
                    .put("target", relationship.target)
                relationship.summary?.takeIf { it.isNotBlank() }?.let { entry.put("summary", it) }
                relationshipArray.put(entry)
            }
            base.put("relationships", relationshipArray)
        } else if (base.has("relationships")) {
            base.put("relationships", JSONArray())
        }

        targetFile.writeText(base.toString(2))
    }

    private fun protocolJsonForNode(node: MobileNode, namespace: String): JSONObject = JSONObject().apply {
        put("id", node.protocolId?.takeIf { it.isNotBlank() } ?: protocolIdFor(node.id, node.type, namespace))
        put("title", node.title)
        put("type", node.type)
        node.subtype?.takeIf { it.isNotBlank() }?.let { put("subtype", it) }
        if (node.additionalSubtypes.isNotEmpty()) put("subtypes", JSONArray(node.additionalSubtypes))
        put("summary", node.summary)
        put("content", node.body)
        node.sourceUrl?.takeIf { it.isNotBlank() }?.let { put("source_url", it) }
        node.assetPath?.takeIf { it.isNotBlank() }?.let { put("asset_path", it) }
        node.assetRole?.takeIf { it.isNotBlank() }?.let { put("asset_role", it) }
        node.mediaType?.takeIf { it.isNotBlank() }?.let { put("media_type", it) }
        node.mimeType?.takeIf { it.isNotBlank() }?.let { put("mime_type", it) }
        put("created_at", node.createdAt)
        put("updated_at", node.updatedAt)
        put("created_by", node.createdBy)
        put("captured_via", node.capturedVia)
        put("review_status", node.reviewStatus)
        if (node.trailNodes.isNotEmpty()) put("nodes", JSONArray(node.trailNodes))
        if (node.relationships.isNotEmpty()) {
            put("relationships", JSONArray().apply {
                node.relationships.forEach { relationship ->
                    put(JSONObject().put("type", relationship.type).put("target", relationship.target).apply {
                        relationship.summary?.takeIf { it.isNotBlank() }?.let { put("summary", it) }
                    })
                }
            })
        }
    }
}

private fun putOptionalString(target: JSONObject, key: String, value: String?) {
    if (value.isNullOrBlank()) {
        target.remove(key)
    } else {
        target.put(key, value)
    }
}

private fun putOptionalStringList(target: JSONObject, key: String, values: List<String>) {
    if (values.isEmpty()) {
        target.remove(key)
    } else {
        target.put(key, JSONArray(values))
    }
}

private fun JSONArray.toStringList(): List<String> = buildList {
    for (index in 0 until length()) add(optString(index))
}

private fun JSONObject.toMap(): Map<String, Any?> {
    val result = linkedMapOf<String, Any?>()
    val keys = keys()
    while (keys.hasNext()) {
        val key = keys.next()
        result[key] = get(key).jsonToKotlin()
    }
    return result
}

private fun JSONArray.toList(): List<Any?> = buildList {
    for (index in 0 until length()) {
        add(opt(index).jsonToKotlin())
    }
}

private fun Any?.jsonToKotlin(): Any? = when (this) {
    JSONObject.NULL -> null
    is JSONObject -> this.toMap()
    is JSONArray -> this.toList()
    else -> this
}

private fun parseJsonValue(text: String): Any = JSONTokener(text).nextValue()

private fun loadNodesFromBundleJsonl(file: File): List<Pair<JSONObject, String>> {
    val result = mutableListOf<Pair<JSONObject, String>>()
    file.readLines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .forEach { line ->
            val value = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
            if (value.optString("record_type") == "node") {
                val node = value.optJSONObject("node") ?: return@forEach
                result += node to file.name
            }
        }
    return result
}

private fun relationshipsFromBundleJsonl(file: File): Map<String, List<MobileRelationship>> {
    val grouped = linkedMapOf<String, MutableList<MobileRelationship>>()
    file.readLines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .forEach { line ->
            val value = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
            if (value.optString("record_type") != "relationship") return@forEach
            val entry = value.optJSONObject("relationship") ?: return@forEach
            val source = entry.optString("source")
            val target = entry.optString("target")
            if (source.isBlank() || target.isBlank()) return@forEach
            grouped.getOrPut(source) { mutableListOf() }.add(
                MobileRelationship(
                    type = entry.optString("type", "related_to"),
                    target = target,
                    summary = entry.optString("summary").takeIf { it.isNotBlank() }
                )
            )
        }
    return grouped
}

private fun importBundleJson(value: Any, dir: File): JSONObject {
    val bundle = value as? JSONObject ?: error("Not a XanaNode substrate bundle JSON file")
    if (bundle.optString("format") != "xananode.substrate-bundle@0.1.0") {
        error("Unsupported substrate bundle JSON format")
    }
    val manifest = bundle.optJSONObject("manifest") ?: JSONObject()
    File(dir, "substrate.json").writeText(manifest.toString(2))
    val nodes = bundle.optJSONArray("nodes") ?: JSONArray()
    File(dir, "nodes.json").writeText(JSONObject().put("nodes", nodes).toString(2))
    val relationships = bundle.optJSONArray("relationships") ?: JSONArray()
    File(dir, "relationships.json").writeText(JSONObject().put("relationships", relationships).toString(2))
    File(dir, "substrate-bundle.json").writeText(bundle.toString(2))
    return manifest
}

private fun importBundleJsonl(text: String, dir: File): JSONObject {
    var manifest = JSONObject()
    val nodes = JSONArray()
    val relationships = JSONArray()
    text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .forEach { line ->
            val value = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
            when (value.optString("record_type")) {
                "bundle_manifest" -> manifest = value.optJSONObject("manifest") ?: JSONObject()
                "node" -> value.optJSONObject("node")?.let { nodes.put(it) }
                "relationship" -> value.optJSONObject("relationship")?.let { relationships.put(it) }
            }
        }
    File(dir, "substrate.json").writeText(manifest.toString(2))
    File(dir, "nodes.json").writeText(JSONObject().put("nodes", nodes).toString(2))
    File(dir, "relationships.json").writeText(JSONObject().put("relationships", relationships).toString(2))
    File(dir, "substrate-bundle.jsonl").writeText(text.trimEnd() + "\n")
    return manifest
}

private fun readBundleJsonlManifest(text: String): JSONObject {
    text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .forEach { line ->
            val value = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
            if (value.optString("record_type") == "bundle_manifest") {
                return value.optJSONObject("manifest") ?: JSONObject()
            }
        }
    return JSONObject()
}
