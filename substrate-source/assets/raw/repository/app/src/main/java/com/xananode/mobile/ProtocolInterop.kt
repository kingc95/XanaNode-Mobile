package com.xananode.mobile

import java.security.MessageDigest
import java.text.Normalizer
import java.time.Instant
import java.time.format.DateTimeFormatter

data class MobileRelationship(
    val type: String,
    val target: String,
    val summary: String? = null
)

data class MobileIntakeLinkCandidate(
    val target: String,
    val phrase: String? = null,
    val confidence: Double? = null
)

data class MobileIntakeTransclusionCandidate(
    val targetFragment: String,
    val phrase: String? = null,
    val confidence: Double? = null
)

data class MobileIntakeAnalysis(
    val sourceKind: String,
    val suggestedType: String? = null,
    val suggestedSummary: String? = null,
    val mentionRelationships: List<MobileRelationship> = emptyList(),
    val linkSuggestions: List<MobileIntakeLinkCandidate> = emptyList(),
    val transclusionSuggestions: List<MobileIntakeTransclusionCandidate> = emptyList()
)

data class MobileNode(
    val id: String,
    val title: String,
    val type: String,
    val protocolId: String? = null,
    val subtype: String? = null,
    val additionalSubtypes: List<String> = emptyList(),
    val summary: String = "",
    val body: String = "",
    val sourceUrl: String? = null,
    val assetPath: String? = null,
    val assetRole: String? = null,
    val mediaType: String? = null,
    val mimeType: String? = null,
    val draftOnly: Boolean = true,
    val createdAt: String = isoNow(),
    val updatedAt: String = isoNow(),
    val createdBy: String = "xananode-mobile",
    val capturedVia: String = "xananode-mobile",
    val reviewStatus: String = "draft",
    val trailNodes: List<String> = emptyList(),
    val extraFields: Map<String, Any?> = emptyMap(),
    val relationships: List<MobileRelationship> = emptyList(),
    val sourceFile: String? = null,
    val intakeAnalysis: MobileIntakeAnalysis? = null
)

data class WorkspaceManifest(
    val id: String,
    val name: String,
    val version: String,
    val namespace: String,
    val schemaVersion: String,
    val repositoryUrl: String,
    val defaultBranch: String,
    val imports: List<String> = listOf("xananode:core")
)

data class WorkspaceSummary(
    val key: String,
    val name: String,
    val namespace: String,
    val pathLabel: String,
    val nodeCount: Int
)

data class WorkspaceState(
    val summary: WorkspaceSummary,
    val manifest: WorkspaceManifest,
    val nodes: List<MobileNode>
)

data class HealthSnapshot(
    val issues: List<String>,
    val facts: List<String>
)

fun isoNow(): String = DateTimeFormatter.ISO_INSTANT.format(Instant.now())

fun slugify(value: String?, fallback: String = "item"): String {
    val normalized = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKD)
        .replace(Regex("[\\p{InCombiningDiacriticalMarks}]"), "")
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .replace(Regex("(^-+|-+$)"), "")
        .replace(Regex("-{2,}"), "-")
    return normalized.ifBlank { fallback }
}

fun protocolIdFor(localId: String, type: String, namespace: String): String =
    "${namespace}:${slugify(type, "node")}/${slugify(localId, "node")}"

fun contentIdFor(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    return "sha256:${digest.joinToString("") { "%02x".format(it) }}"
}

fun deriveNodeId(currentId: String?, title: String, fallback: String = "node"): String =
    slugify(currentId?.takeIf { it.isNotBlank() } ?: title, fallback)

fun encodeFrontMatter(node: MobileNode, namespace: String): String {
    val frontMatter = linkedMapOf<String, Any>(
        "title" to node.title,
        "type" to node.type,
        "summary" to node.summary,
        "id" to node.id,
        "protocol_id" to (node.protocolId?.takeIf { it.isNotBlank() } ?: protocolIdFor(node.id, node.type, namespace)),
        "created_by" to node.createdBy,
        "created_at" to node.createdAt,
        "updated_at" to node.updatedAt,
        "captured_via" to node.capturedVia,
        "review_status" to node.reviewStatus,
        "draft" to node.draftOnly
    )
    node.subtype?.takeIf { it.isNotBlank() }?.let { frontMatter["subtype"] = it }
    node.sourceUrl?.takeIf { it.isNotBlank() }?.let { frontMatter["source_url"] = it }
    node.assetPath?.takeIf { it.isNotBlank() }?.let { frontMatter["asset_path"] = it }
    node.assetRole?.takeIf { it.isNotBlank() }?.let { frontMatter["asset_role"] = it }
    node.mediaType?.takeIf { it.isNotBlank() }?.let { frontMatter["media_type"] = it }
    node.mimeType?.takeIf { it.isNotBlank() }?.let { frontMatter["mime_type"] = it }
    if (node.additionalSubtypes.isNotEmpty()) frontMatter["subtypes"] = node.additionalSubtypes
    if (node.trailNodes.isNotEmpty()) frontMatter["nodes"] = node.trailNodes
    node.extraFields.forEach { (key, value) ->
        if (key.isNotBlank() && value != null) {
            frontMatter[key] = value
        }
    }
    if (node.relationships.isNotEmpty()) {
        frontMatter["relationships"] = node.relationships.map {
            linkedMapOf(
                "type" to it.type,
                "target" to it.target
            ).apply {
                if (!it.summary.isNullOrBlank()) put("summary", it.summary)
            }
        }
    }
    node.intakeAnalysis?.let { analysis ->
        frontMatter["intake_analysis"] = linkedMapOf<String, Any>(
            "source_kind" to analysis.sourceKind,
            "suggested_type" to (analysis.suggestedType ?: ""),
            "suggested_summary" to (analysis.suggestedSummary ?: ""),
            "mention_relationships" to analysis.mentionRelationships.map {
                linkedMapOf(
                    "type" to it.type,
                    "target" to it.target,
                    "summary" to (it.summary ?: "")
                )
            },
            "link_suggestions" to analysis.linkSuggestions.map {
                linkedMapOf(
                    "target" to it.target,
                    "phrase" to (it.phrase ?: ""),
                    "confidence" to (it.confidence ?: 0.0)
                )
            },
            "transclusion_suggestions" to analysis.transclusionSuggestions.map {
                linkedMapOf(
                    "target_fragment" to it.targetFragment,
                    "phrase" to (it.phrase ?: ""),
                    "confidence" to (it.confidence ?: 0.0)
                )
            }
        )
    }
    return buildString {
        append("---\n")
        append(yamlFromValue(frontMatter, 0))
        append("---\n")
        append(node.body)
        if (!node.body.endsWith("\n")) append("\n")
    }
}

private fun parseIntakeAnalysis(raw: Any?): MobileIntakeAnalysis? {
    val data = raw as? Map<*, *> ?: return null
    val mentionRelationships = (data["mention_relationships"] as? List<*>)?.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val target = map["target"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MobileRelationship(
            type = map["type"]?.toString()?.ifBlank { "mentions" } ?: "mentions",
            target = target,
            summary = map["summary"]?.toString()
        )
    }.orEmpty()
    val linkSuggestions = (data["link_suggestions"] as? List<*>)?.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val target = map["target"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MobileIntakeLinkCandidate(
            target = target,
            phrase = map["phrase"]?.toString(),
            confidence = map["confidence"]?.toString()?.toDoubleOrNull()
        )
    }.orEmpty()
    val transclusions = (data["transclusion_suggestions"] as? List<*>)?.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val target = map["target_fragment"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        MobileIntakeTransclusionCandidate(
            targetFragment = target,
            phrase = map["phrase"]?.toString(),
            confidence = map["confidence"]?.toString()?.toDoubleOrNull()
        )
    }.orEmpty()
    return MobileIntakeAnalysis(
        sourceKind = data["source_kind"]?.toString()?.ifBlank { "text" } ?: "text",
        suggestedType = data["suggested_type"]?.toString()?.takeIf { it.isNotBlank() },
        suggestedSummary = data["suggested_summary"]?.toString()?.takeIf { it.isNotBlank() },
        mentionRelationships = mentionRelationships,
        linkSuggestions = linkSuggestions,
        transclusionSuggestions = transclusions
    )
}

private fun yamlFromValue(value: Any?, indent: Int): String {
    val prefix = " ".repeat(indent)
    return when (value) {
        null -> "null\n"
        is String -> "${escapeYaml(value)}\n"
        is Boolean, is Number -> "$value\n"
        is List<*> -> {
            if (value.isEmpty()) "[]\n"
            else buildString {
                value.forEach { item ->
                    when (item) {
                        is Map<*, *> -> {
                            append("${prefix}- ")
                            val entries = item.entries.toList()
                            if (entries.isEmpty()) {
                                append("{}\n")
                            } else {
                                val first = entries.first()
                                append("${first.key}: ${inlineYaml(first.value)}\n")
                                entries.drop(1).forEach { entry ->
                                    append("${prefix}  ${entry.key}: ${inlineYaml(entry.value)}\n")
                                }
                            }
                        }
                        else -> append("${prefix}- ${inlineYaml(item)}\n")
                    }
                }
            }
        }
        is Map<*, *> -> buildString {
            value.forEach { (key, raw) ->
                when (raw) {
                    is Map<*, *>, is List<*> -> {
                        append("${prefix}${key}:\n")
                        append(yamlFromValue(raw, indent + 2))
                    }
                    else -> append("${prefix}${key}: ${inlineYaml(raw)}\n")
                }
            }
        }
        else -> "${escapeYaml(value.toString())}\n"
    }
}

private fun inlineYaml(value: Any?): String = when (value) {
    null -> "null"
    is Boolean, is Number -> value.toString()
    else -> escapeYaml(value.toString())
}

private fun escapeYaml(value: String): String {
    val trimmed = value.trim()
    val needsQuotes = trimmed.isEmpty() || trimmed.contains(": ") || trimmed.contains("#") || trimmed.contains("\n")
            || trimmed.startsWith("-") || trimmed == "true" || trimmed == "false"
    return if (needsQuotes) "\"${value.replace("\"", "\\\"")}\"" else value
}

data class ParsedFrontMatter(val data: Map<String, Any>, val body: String)

fun parseFrontMatter(raw: String): ParsedFrontMatter {
    if (!raw.startsWith("---\n")) return ParsedFrontMatter(emptyMap(), raw)
    val endIndex = raw.indexOf("\n---\n", startIndex = 4)
    if (endIndex == -1) return ParsedFrontMatter(emptyMap(), raw)
    val yamlText = raw.substring(4, endIndex)
    val body = raw.substring(endIndex + 5)
    return ParsedFrontMatter(parseYamlBlock(yamlText), body)
}

private fun parseYamlBlock(yamlText: String): Map<String, Any> {
    val lines = yamlText.lines()
    val result = linkedMapOf<String, Any>()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        if (line.isBlank()) {
            index++
            continue
        }
        if (!line.startsWith(" ")) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim()
                val rest = line.substring(colon + 1).trim()
                if (rest.isNotEmpty()) {
                    result[key] = parseScalar(rest)
                    index++
                    continue
                }
                val next = lines.getOrNull(index + 1).orEmpty()
                if (next.trimStart().startsWith("- ")) {
                    val list = mutableListOf<Any>()
                    index++
                    while (index < lines.size && lines[index].trimStart().startsWith("- ")) {
                        val itemLine = lines[index].trimStart().removePrefix("- ").trim()
                        if (itemLine.contains(":")) {
                            val map = linkedMapOf<String, Any>()
                            val firstColon = itemLine.indexOf(':')
                            map[itemLine.substring(0, firstColon).trim()] = parseScalar(itemLine.substring(firstColon + 1).trim())
                            index++
                            while (index < lines.size && lines[index].startsWith("  ")) {
                                val nested = lines[index].trim()
                                val nestedColon = nested.indexOf(':')
                                if (nestedColon > 0) {
                                    map[nested.substring(0, nestedColon).trim()] = parseScalar(nested.substring(nestedColon + 1).trim())
                                }
                                index++
                            }
                            list += map
                            continue
                        } else {
                            list += parseScalar(itemLine)
                            index++
                        }
                    }
                    result[key] = list
                    continue
                }
                result[key] = ""
            }
        }
        index++
    }
    return result
}

private fun parseScalar(value: String): Any {
    val trimmed = value.trim().removeSurrounding("\"")
    return when (trimmed) {
        "true" -> true
        "false" -> false
        "null" -> ""
        else -> trimmed
    }
}

fun nodeFromMarkdown(raw: String, relativePath: String, namespace: String): MobileNode {
    val parsed = parseFrontMatter(raw)
    val data = parsed.data
    val title = data["title"]?.toString().orEmpty().ifBlank { relativePath.substringAfterLast('/').substringBeforeLast('.') }
    val type = data["type"]?.toString().orEmpty().ifBlank { "concept" }
    val localId = deriveNodeId(data["id"]?.toString(), title, "node")
    val relationships = (data["relationships"] as? List<*>)?.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val target = map["target"]?.toString() ?: return@mapNotNull null
        MobileRelationship(
            type = map["type"]?.toString() ?: "related_to",
            target = target,
            summary = map["summary"]?.toString()
        )
    }.orEmpty()
    val extraFields = data.filterKeys { key ->
        key !in RESERVED_NODE_KEYS
    }
    return MobileNode(
        id = localId,
        title = title,
        type = type,
        protocolId = data["protocol_id"]?.toString()?.takeIf { it.isNotBlank() } ?: protocolIdFor(localId, type, namespace),
        subtype = data["subtype"]?.toString(),
        additionalSubtypes = (data["subtypes"] as? List<*>)?.map { it.toString() }.orEmpty(),
        summary = data["summary"]?.toString().orEmpty(),
        body = parsed.body.trim(),
        sourceUrl = data["source_url"]?.toString(),
        assetPath = data["asset_path"]?.toString(),
        assetRole = data["asset_role"]?.toString(),
        mediaType = data["media_type"]?.toString(),
        mimeType = data["mime_type"]?.toString(),
        draftOnly = data["draft"]?.toString()?.toBoolean() ?: true,
        createdAt = data["created_at"]?.toString() ?: isoNow(),
        updatedAt = data["updated_at"]?.toString() ?: isoNow(),
        createdBy = data["created_by"]?.toString() ?: "xananode-mobile",
        capturedVia = data["captured_via"]?.toString() ?: "xananode-mobile",
        reviewStatus = data["review_status"]?.toString() ?: "draft",
        trailNodes = (data["nodes"] as? List<*>)?.map { it.toString() }.orEmpty(),
        extraFields = extraFields,
        relationships = relationships,
        sourceFile = relativePath,
        intakeAnalysis = parseIntakeAnalysis(data["intake_analysis"])
    )
}

fun nodeFromProtocolJson(
    data: Map<String, Any?>,
    namespace: String,
    relationshipsOverride: List<MobileRelationship> = emptyList(),
    sourceFile: String? = null
): MobileNode {
    val protocolId = data["id"]?.toString().orEmpty()
    val title = data["title"]?.toString().orEmpty().ifBlank {
        protocolId.substringAfterLast('/').ifBlank { "Untitled Node" }
    }
    val type = data["type"]?.toString().orEmpty().ifBlank { "concept" }
    val localId = localIdFromProtocolId(protocolId, title, type)
    val inlineRelationships = (data["relationships"] as? List<*>)?.mapNotNull { entry ->
        val map = entry as? Map<*, *> ?: return@mapNotNull null
        val target = map["target"]?.toString() ?: return@mapNotNull null
        MobileRelationship(
            type = map["type"]?.toString() ?: "related_to",
            target = target,
            summary = map["summary"]?.toString()
        )
    }.orEmpty()
    val trailNodes = (data["trail_nodes"] as? List<*>)?.map { it.toString() }
        ?: (data["nodes"] as? List<*>)?.map { it.toString() }
        ?: emptyList()
    val additionalSubtypes = (data["subtypes"] as? List<*>)?.map { it.toString() }.orEmpty()
    val subtype = data["subtype"]?.toString()?.takeIf { it.isNotBlank() }
        ?: additionalSubtypes.firstOrNull()
    val extraFields = data.filterKeys { key ->
        key !in RESERVED_NODE_KEYS
    }

    return MobileNode(
        id = localId,
        title = title,
        type = type,
        protocolId = protocolId.ifBlank { protocolIdFor(localId, type, namespace) },
        subtype = subtype,
        additionalSubtypes = additionalSubtypes,
        summary = data["summary"]?.toString().orEmpty(),
        body = data["content"]?.toString()
            ?: data["body"]?.toString()
            ?: data["summary"]?.toString()
            ?: "",
        sourceUrl = data["source_url"]?.toString(),
        assetPath = data["asset_path"]?.toString(),
        assetRole = data["asset_role"]?.toString(),
        mediaType = data["media_type"]?.toString(),
        mimeType = data["mime_type"]?.toString(),
        draftOnly = false,
        createdAt = data["created_at"]?.toString() ?: isoNow(),
        updatedAt = data["updated_at"]?.toString() ?: data["created_at"]?.toString() ?: isoNow(),
        createdBy = data["created_by"]?.toString() ?: "xananode-import",
        capturedVia = data["captured_via"]?.toString() ?: "xananode-import",
        reviewStatus = data["review_status"]?.toString() ?: "ready",
        trailNodes = trailNodes,
        extraFields = extraFields,
        relationships = if (relationshipsOverride.isNotEmpty()) relationshipsOverride else inlineRelationships,
        sourceFile = sourceFile,
        intakeAnalysis = parseIntakeAnalysis(data["intake_analysis"])
    )
}

fun localIdFromProtocolId(protocolId: String, title: String, type: String): String {
    val tail = protocolId.substringAfterLast('/').substringBefore('@').ifBlank { title }
    return deriveNodeId(tail, title, type)
}

private val RESERVED_NODE_KEYS = setOf(
    "id",
    "protocol_id",
    "title",
    "type",
    "subtype",
    "subtypes",
    "summary",
    "body",
    "content",
    "source_url",
    "asset_path",
    "asset_role",
    "media_type",
    "mime_type",
    "draft",
    "created_at",
    "updated_at",
    "created_by",
    "captured_via",
    "review_status",
    "nodes",
    "trail_nodes",
    "relationships",
    "intake_analysis"
)
