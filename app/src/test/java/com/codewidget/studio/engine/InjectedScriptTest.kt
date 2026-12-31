package com.codewidget.studio.engine

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InjectedScriptTest {

    private fun extractLiteral(script: String): String {
        val prefix = "window.__CWS_SNAPSHOT__ = "
        val start = script.indexOf(prefix)
        assertTrue("snapshot prefix missing", start >= 0)
        val from = start + prefix.length
        val end = script.indexOf(";\nwindow.WidgetAPI", from)
        assertTrue("snapshot terminator missing", end > from)
        return script.substring(from, end)
    }

    @Test
    fun snapshotRoundTripsSpecialCharacters() {
        val original = RenderSnapshot(
            renderId = 42,
            brand = "Code\"Widget\" </script>\nLine 2 عربي",
            subtitle = "تبويب\t\"مقتبس\" \\ backslash",
            stamp = "line1\nline2\r\nline3",
        )
        val script = InjectedScript.build(original)
        val literal = extractLiteral(script)
        val decoded = Json.decodeFromString<RenderSnapshot>(literal)
        assertEquals(original, decoded)
    }

    @Test
    fun embeddedLiteralHasNoRawNewlines() {
        val original = RenderSnapshot(
            renderId = 1,
            brand = "a\nb",
            subtitle = "c\r\nd",
            stamp = "e",
        )
        val literal = extractLiteral(InjectedScript.build(original))
        assertFalse(literal.contains('\n'))
        assertFalse(literal.contains('\r'))
    }

    @Test
    fun closingScriptTagStaysInsideJsonString() {
        val original = RenderSnapshot(
            renderId = 7,
            brand = "</script><script>alert(1)</script>",
            subtitle = "ok",
            stamp = "7",
        )
        val literal = extractLiteral(InjectedScript.build(original))
        val decoded = Json.decodeFromString<RenderSnapshot>(literal)
        assertEquals("</script><script>alert(1)</script>", decoded.brand)
    }

    @Test
    fun scriptDefinesWidgetApiReady() {
        val script = InjectedScript.build(RenderSnapshot(3, "b", "s", "t"))
        assertTrue(script.contains("window.WidgetAPI"))
        assertTrue(script.contains("ready"))
        assertTrue(script.contains("CodeWidgetBridge"))
    }
}
