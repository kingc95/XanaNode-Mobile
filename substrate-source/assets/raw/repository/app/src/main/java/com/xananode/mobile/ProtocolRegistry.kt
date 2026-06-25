package com.xananode.mobile

import android.content.Context
import org.json.JSONObject

data class MobileBootstrapAssets(
    val substrateTemplate: JSONObject,
    val workspaceTemplate: JSONObject,
    val authorsTemplate: JSONObject,
    val registeredNamespaces: Set<String>,
    val brandingIconAssetPath: String = "branding/xananode-icon.svg"
)

data class ProtocolNodeTypeDef(
    val type: String,
    val label: String,
    val purpose: String,
    val allowedSubtypes: List<String>
)

fun loadMobileBootstrapAssets(context: Context): MobileBootstrapAssets {
    val substrateTemplate = JSONObject(
        context.assets.open("bootstrap/substrate.json").bufferedReader().use { it.readText() }
    )
    val workspaceTemplate = JSONObject(
        context.assets.open("bootstrap/workspace.json").bufferedReader().use { it.readText() }
    )
    val authorsTemplate = JSONObject(
        context.assets.open("bootstrap/authors.json").bufferedReader().use { it.readText() }
    )
    val namespacesRoot = JSONObject(
        context.assets.open("protocol/namespaces.json").bufferedReader().use { it.readText() }
    )
    val namespaces = buildSet {
        val entries = namespacesRoot.optJSONArray("namespaces")
        if (entries != null) {
            for (index in 0 until entries.length()) {
                add(entries.getJSONObject(index).getString("id"))
            }
        }
    }
    return MobileBootstrapAssets(
        substrateTemplate = substrateTemplate,
        workspaceTemplate = workspaceTemplate,
        authorsTemplate = authorsTemplate,
        registeredNamespaces = namespaces
    )
}

fun loadCanonicalNodeTypes(context: Context): List<ProtocolNodeTypeDef> {
    return runCatching {
        val raw = context.assets.open("protocol/xananode-node-types.v0.3.0.json")
            .bufferedReader()
            .use { it.readText() }
        val root = JSONObject(raw)
        val nodeTypes = root.getJSONArray("node_types")
        buildList {
            for (index in 0 until nodeTypes.length()) {
                val entry = nodeTypes.getJSONObject(index)
                val subtypeArray = entry.optJSONArray("allowed_subtypes")
                val subtypes = buildList {
                    if (subtypeArray != null) {
                        for (subIndex in 0 until subtypeArray.length()) {
                            add(subtypeArray.getString(subIndex))
                        }
                    }
                }
                add(
                    ProtocolNodeTypeDef(
                        type = entry.getString("type"),
                        label = entry.optString("label", entry.getString("type")),
                        purpose = entry.optString("purpose", ""),
                        allowedSubtypes = subtypes
                    )
                )
            }
        }
    }.getOrElse {
        listOf(
            ProtocolNodeTypeDef("observation", "Observation", "A captured note or witnessed record.", emptyList()),
            ProtocolNodeTypeDef("media", "Media", "A captured file, image, document, audio clip, or video.", listOf("image", "document", "audio", "video", "file")),
            ProtocolNodeTypeDef("source", "Source", "A cited or captured source reference.", listOf("website", "book", "article", "paper", "external_reference")),
            ProtocolNodeTypeDef("concept", "Concept", "An idea or explanatory structure.", emptyList()),
            ProtocolNodeTypeDef("claim", "Claim", "An asserted proposition.", emptyList()),
            ProtocolNodeTypeDef("question", "Question", "An explicit inquiry.", emptyList()),
            ProtocolNodeTypeDef("response", "Response", "A reply or answer.", listOf("answer", "reply", "clarification")),
            ProtocolNodeTypeDef("trail", "Trail", "A curated path through nodes.", listOf("introductory", "historical", "teaching_path", "evidence_path")),
            ProtocolNodeTypeDef("schema", "Schema", "A vocabulary or structural protocol term.", listOf("node_type", "relationship_type", "field_definition", "governance_rule"))
        )
    }
}
