package com.github.digitallyrefined.androidipcamera.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** release.json is published with the APK; it must describe the version being built. */
class ReleaseNotesTest {
    @Test
    fun `release notes match the version in build gradle`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "release.json").isFile }
        val release = JSONObject(File(root, "release.json").readText())
        val code = Regex("""versionCode = (\d+)""").find(File(root, "app/build.gradle").readText())!!.groupValues[1]
        assertEquals(code.toInt(), release.getInt("versionCode"))
        for (language in listOf("zh", "en")) {
            assertTrue(release.getJSONObject("notes").getJSONArray(language).length() > 0)
        }
    }
}
