package com.uoai.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static privacy & configuration verification test (BRD §6.2, §22 / System Design §3.5).
 */
class AppPrivacyConfigTest {

    @Test
    fun `manifest declares provider visibility, forbids global cleartext, and avoids broad storage permissions`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("com.uoai.provider"))
        assertTrue(manifest.contains("<queries>"))
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
        assertFalse("Global usesCleartextTraffic must never be enabled", manifest.contains("usesCleartextTraffic=\"true\""))
        assertFalse("Must not request MANAGE_EXTERNAL_STORAGE", manifest.contains("MANAGE_EXTERNAL_STORAGE"))
        assertFalse("Must not request READ_EXTERNAL_STORAGE", manifest.contains("READ_EXTERNAL_STORAGE"))
        assertFalse("Must not request WRITE_EXTERNAL_STORAGE", manifest.contains("WRITE_EXTERNAL_STORAGE"))
    }

    @Test
    fun `network security config allows cleartext strictly on 127_0_0_1 and localhost`() {
        val nsc = File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(nsc.contains("cleartextTrafficPermitted=\"false\""))
        val domains = Regex("<domain[^>]*>([^<]+)</domain>")
            .findAll(nsc)
            .map { it.groupValues[1].trim() }
            .toSet()
        assertEquals(setOf("127.0.0.1", "localhost"), domains)
    }

    @Test
    fun `foreground service handles Android 14 dataSync compatibility and Android 15 mediaProcessing timeouts`() {
        val serviceSource = File("src/main/java/com/uoai/captions/service/CaptionJobForegroundService.kt").readText()
        assertTrue(serviceSource.contains("FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING"))
        assertTrue(serviceSource.contains("FOREGROUND_SERVICE_TYPE_DATA_SYNC"))
        assertTrue(serviceSource.contains("override fun onTimeout(startId: Int, fgsType: Int)"))
        assertTrue(serviceSource.contains("stopSelf(startId)"))
    }
}
