package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlertsHistoryStoreTest {

    @Test
    fun extractUrls_normalizesDeduplicatesAndStripsTrailingPunctuation() {
        val text = "Check https://example.com/release?v=1.6.1, or www.sbflabs.dev/docs). Also http://example.org/test!"
        val urls = AlertsHistoryStore.extractUrls(text)
        assertEquals(
            listOf(
                "https://example.com/release?v=1.6.1",
                "https://www.sbflabs.dev/docs",
                "http://example.org/test"
            ),
            urls
        )
    }

    @Test
    fun formatCombinedText_preservesMultilineFullTextAndExtractsLinks() {
        val extracted = AlertsHistoryStore.formatCombinedText(
            title = "Build Pipeline",
            body = "Release ready at https://github.com/SBFlabs/Lightspeed/releases.",
            lines = listOf("SHA-256 verified", "Zero detections")
        )
        assertNotNull(extracted)
        val res = extracted!!
        assertTrue(res.fullText.contains("Build Pipeline"))
        assertTrue(res.fullText.contains("SHA-256 verified\nZero detections"))
        assertTrue(!res.summary.contains("\n"))
        assertEquals(listOf("https://github.com/SBFlabs/Lightspeed/releases"), res.links)
    }

    @Test
    fun squashAlerts_preservesMultipleDistinctNotificationsAndMergesDuplicates() {
        val now = System.currentTimeMillis()
        val entries = listOf(
            LightspeedNotificationListener.RecentAlertEntry("NOTIF", "com.app.a", "Msg 1", now - 3000, now - 3000, 1, "Msg 1 full"),
            LightspeedNotificationListener.RecentAlertEntry("NOTIF", "com.app.a", "Msg 2", now - 2000, now - 2000, 1, "Msg 2 full"),
            LightspeedNotificationListener.RecentAlertEntry("NOTIF", "com.app.b", "Msg 3", now - 1000, now - 1000, 1, "Msg 3 full"),
            LightspeedNotificationListener.RecentAlertEntry("NOTIF", "com.app.a", "Msg 1", now, now, 1, "Msg 1 full expanded https://example.com")
        )
        val squashed = AlertsHistoryStore.squashAlerts(entries)
        assertEquals(3, squashed.size)
        val merged = squashed.first { it.summary == "Msg 1" }
        assertEquals(2, merged.count)
        assertEquals(now - 3000, merged.firstTimestampMs)
        assertEquals(now, merged.timestampMs)
        assertEquals("Msg 1 full expanded https://example.com", merged.fullText)
    }

    @Test
    fun writeTextAtomically_replacesTargetCleanlyWithoutLeavingTempFile() {
        val tmpDir = kotlin.io.path.createTempDirectory("alerts_history_test").toFile()
        try {
            val first = AlertsHistoryStore.writeTextAtomically(
                tmpDir,
                "alerts_history.json",
                "alerts_history.json.tmp",
                """[{"kind":"NOTIF","msg":"First"}]"""
            )
            assertTrue(first.exists())
            assertEquals("""[{"kind":"NOTIF","msg":"First"}]""", first.readText())
            assertTrue(!File(tmpDir, "alerts_history.json.tmp").exists())

            val second = AlertsHistoryStore.writeTextAtomically(
                tmpDir,
                "alerts_history.json",
                "alerts_history.json.tmp",
                """[{"kind":"NOTIF","msg":"First"},{"kind":"TOAST","msg":"Second"}]"""
            )
            assertEquals(
                """[{"kind":"NOTIF","msg":"First"},{"kind":"TOAST","msg":"Second"}]""",
                second.readText()
            )
            assertTrue(!File(tmpDir, "alerts_history.json.tmp").exists())
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
