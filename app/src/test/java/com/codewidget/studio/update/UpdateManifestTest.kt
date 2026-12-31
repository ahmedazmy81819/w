package com.codewidget.studio.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesManifest() {
        val manifest = json.decodeFromString<UpdateManifest>(
            """{"versionCode":4,"versionName":"0.1.0-phase0.3","apkUrl":"https://example.com/app.apk","sha256":"abc"}""",
        )
        assertEquals(4, manifest.versionCode)
        assertEquals("0.1.0-phase0.3", manifest.versionName)
        assertEquals("https://example.com/app.apk", manifest.apkUrl)
        assertEquals("abc", manifest.sha256)
    }

    @Test
    fun newerVersionIsDetected() {
        val manifest = UpdateManifest(4, "v4", "https://example.com/app.apk")
        assertTrue(manifest.isNewerThan(3))
        assertFalse(manifest.isNewerThan(4))
        assertFalse(manifest.isNewerThan(5))
    }
}
