package com.metrolist.shared.utils

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppLogStoreTest {
    @BeforeTest
    fun reset() {
        AppLogStore.clear()
        AppLogStore.enabled = true
        AppLogStore.verboseDebug = false
    }

    @Test
    fun recordsInfoWarnErrorAndFiltersByLevelAndQuery() {
        AppLogStore.record(AppLogLevel.DEBUG, "NoiseTag", "should be skipped when verbose is off")
        AppLogStore.record(AppLogLevel.DEBUG, "SmartDownloadWorker", "important debug log")
        AppLogStore.record(AppLogLevel.INFO, "YouTubeSync", "Synced 42 tracks")
        AppLogStore.record(AppLogLevel.WARN, "Player", "Retrying stream")
        AppLogStore.record(AppLogLevel.ERROR, "Download", "HTTP 403", IllegalStateException("forbidden"))

        val entries = AppLogStore.entries.value
        assertEquals(4, entries.size)
        assertTrue(entries.none { it.tag == "NoiseTag" })

        val errorExport = AppLogStore.exportText(levelFilter = AppLogLevel.ERROR)
        assertTrue(errorExport.contains("HTTP 403"))
        assertTrue(errorExport.contains("IllegalStateException"))
        assertTrue(!errorExport.contains("Synced 42 tracks"))

        val queryExport = AppLogStore.exportText(query = "YouTubeSync")
        assertTrue(queryExport.contains("Synced 42 tracks"))
        assertTrue(!queryExport.contains("Retrying stream"))
    }

    @Test
    fun verboseDebugCapturesAllDebugTags() {
        AppLogStore.verboseDebug = true
        AppLogStore.record(AppLogLevel.DEBUG, "AnyCustomTag", "verbose message")
        assertEquals(1, AppLogStore.entries.value.size)
        assertEquals("verbose message", AppLogStore.entries.value.first().message)
    }
}
