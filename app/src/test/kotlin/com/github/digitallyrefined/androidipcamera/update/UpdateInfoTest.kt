package com.github.digitallyrefined.androidipcamera.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateInfoTest {
    private val sha = "ab".repeat(32)

    private fun json(
        code: String = "241",
        apk: String = "https://app.lumenwork.dev/ip-camera/ip-camera-v0.24.1.apk",
        hash: String = sha,
        size: String = "19000000",
        notes: String = """{"zh":["快照更快"],"en":["Faster snapshots"]}""",
    ) = """{"versionCode":$code,"version":"0.24.1","apk":"$apk","sha256":"$hash","size":$size,"notes":$notes}"""

    @Test
    fun `reads version, file and notes`() {
        val info = UpdateInfo.parse(json(hash = sha.uppercase()))!!
        assertEquals("0.24.1", info.versionName)
        assertEquals(sha, info.sha256)
        assertEquals(listOf("快照更快"), info.notes(chinese = true))
        assertEquals(listOf("Faster snapshots"), info.notes(chinese = false))
    }

    @Test
    fun `only a higher version code is an update`() {
        val info = UpdateInfo.parse(json())!!
        assertTrue(info.isNewerThan(240))
        assertFalse(info.isNewerThan(241))
        assertFalse(info.isNewerThan(250))
    }

    @Test
    fun `notes fall back to the other language`() {
        assertEquals(listOf("x"), UpdateInfo.parse(json(notes = """{"en":["x"]}"""))!!.notes(chinese = true))
        assertTrue(UpdateInfo.parse(json(notes = "{}"))!!.notes(chinese = false).isEmpty())
    }

    @Test
    fun `malformed or incomplete descriptions are rejected`() {
        assertNull(UpdateInfo.parse("<html>404</html>"))
        assertNull(UpdateInfo.parse("{}"))
        assertNull(UpdateInfo.parse(json(hash = "abc")))
        assertNull(UpdateInfo.parse(json(size = "0")))
        assertNull(UpdateInfo.parse(json(code = "0")))
    }

    @Test
    fun `the apk must come from the download site over https`() {
        assertNotNull(UpdateInfo.parse(json()))
        for (url in listOf(
            "http://app.lumenwork.dev/ip-camera/a.apk",
            "https://example.com/a.apk",
            "https://app.lumenwork.dev.example.com/a.apk",
            "https://app.lumenwork.dev@example.com/a.apk",
            "https://app.lumenwork.dev:8443/a.apk",
        )) assertNull(url, UpdateInfo.parse(json(apk = url)))
    }

    @Test
    fun `automatic check runs once a day`() {
        val day = UpdateInfo.CHECK_INTERVAL_MS
        assertTrue(UpdateInfo.isCheckDue(0, day * 20_000))
        assertFalse(UpdateInfo.isCheckDue(day * 5, day * 5 + 1000))
        assertTrue(UpdateInfo.isCheckDue(day * 5, day * 6))
        assertTrue(UpdateInfo.isCheckDue(day * 5, day * 4))
    }
}
