package com.dvaosem.phone28

import org.fossify.phone.helpers.AppUpdate
import org.fossify.phone.helpers.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdaterTest {
    private val sha = "a".repeat(64)
    private fun release(tag: String, url: String, digest: String = "sha256:$sha") =
        """{"tag_name":"$tag","assets":[{"name":"phone28.apk","size":100,"digest":"$digest","browser_download_url":"$url"}]}"""

    private val good = "https://github.com/dvaosem/phone28/releases/download/build-9/phone28.apk"

    @Test fun readsRelease() = assertEquals(AppUpdate(9, good, 100, sha), Updater.parse(release("build-9", good)))

    @Test fun refusesForeignOrUncheckedFiles() {
        assertNull(Updater.parse(release("build-9", "https://example.com/phone28.apk")))
        assertNull(Updater.parse(release("build-9", good, digest = "")))
        assertNull(Updater.parse(release("v1", good)))
    }
}
