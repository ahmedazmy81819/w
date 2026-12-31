package com.codewidget.studio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class RenderSnapshot(
    val renderId: Int,
    val brand: String,
    val subtitle: String,
    val stamp: String,
)

/**
 * Builds the document-start script. The snapshot is serialized with
 * kotlinx.serialization and inserted as one escaped JSON literal. No raw value
 * is concatenated into the script.
 */
object InjectedScript {

    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    fun encodeSnapshot(snapshot: RenderSnapshot): String = json.encodeToString(snapshot)

    fun build(snapshot: RenderSnapshot): String {
        val literal = encodeSnapshot(snapshot)
        return buildString {
            append("window.__CWS_SNAPSHOT__ = ").append(literal).append(";\n")
            append("window.WidgetAPI = {\n")
            append("  ready: function () {\n")
            append("    if (window.CodeWidgetBridge) { window.CodeWidgetBridge.postMessage('ready'); }\n")
            append("  }\n")
            append("};\n")
        }
    }
}
