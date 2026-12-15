package com.antoinedt.dinners.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdaterTest {
    private fun release(tag: String, asset: String = "app-release.apk", draft: Boolean = false) =
        """{"tag_name":"$tag","draft":$draft,"assets":[{"name":"$asset","browser_download_url":"https://example.com/$tag/$asset","size":10}]}"""

    @Test
    fun picksHighestBuildAndIgnoresOtherApps() {
        val json = "[" + listOf(
            release("suivi-cnd-latest", "SuiviCND.apk"),
            release("build-5"),
            release("build-12"),
            release("build-13", draft = true),
            release("build-14", "other.apk"),
        ).joinToString(",") + "]"
        assertEquals(12, AppUpdater.newestBuild(json))
    }

    @Test
    fun noBuildRelease() {
        assertNull(AppUpdater.newestBuild("[" + release("suivi-cnd-latest", "SuiviCND.apk") + "]"))
    }
}
