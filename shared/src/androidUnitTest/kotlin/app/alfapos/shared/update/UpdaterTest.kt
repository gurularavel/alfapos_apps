package app.alfapos.shared.update

import app.alfapos.shared.net.ApiClient
import app.alfapos.shared.net.ApiError
import app.alfapos.shared.net.J
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Yeniləmə: serverə hansı tətbiq soruşulur, təklif oxunur, yüklənən fayl sha256 ilə yoxlanır. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdaterTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val bodies = mutableListOf<J>()
    private val paths = mutableListOf<String>()
    private var reply = """{"update":null}"""

    private fun updater(app: String): Updater {
        val engine = MockEngine { request ->
            paths += request.url.encodedPath
            (request.body as? TextContent)?.let { bodies += J.parse(it.text) }
            respond(reply, HttpStatusCode.OK, json)
        }
        return Updater(RuntimeEnvironment.getApplication(), app, ApiClient("https://alfapos.app", engine)).apply { allowAnyScheme = true }
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun apk(content: String): File = File.createTempFile("alfapos", ".apk").apply { writeText(content); deleteOnExit() }

    private fun release(file: File, sha: String = sha256(file.readBytes())) =
        Release(version = "1.1.0", url = file.toURI().toString(), size = file.length(), sha256 = sha, notes = "Yeniliklər")

    @Test
    fun update_check_sends_app_name() = runBlocking {
        updater("waiter").check("1.0.0", "K1")
        assertEquals(listOf("/api/android/update"), paths)
        val body = bodies.single()
        assertEquals("waiter", body["app"].str)
        assertEquals("1.0.0", body["version"].str)
        assertEquals("K1", body["key"].str)
    }

    @Test
    fun update_check_for_owner_sends_owner_without_key() = runBlocking {
        updater("owner").check("1.0.0", null)
        val body = bodies.single()
        assertEquals("owner", body["app"].str)
        assertTrue(body["key"].isNull)
    }

    @Test
    fun no_update_gives_null() = runBlocking {
        assertNull(updater("waiter").check("1.0.0", null))
    }

    @Test
    fun update_offer_is_read() = runBlocking {
        reply = """{"update":{"version":"1.1.0","url":"https://alfapos.app/hub/release/5?signature=x","size":1234,"sha256":"abc","notes":"Yeni"}}"""
        val release = updater("owner").check("1.0.0", null)
        assertNotNull(release)
        assertEquals("1.1.0", release!!.version)
        assertEquals("https://alfapos.app/hub/release/5?signature=x", release.url)
        assertEquals(1234L, release.size)
        assertEquals("abc", release.sha256)
        assertEquals("Yeni", release.notes)
    }

    @Test
    fun download_checks_sha256_and_keeps_the_file() = runBlocking {
        val file = apk("apk-bytes")
        val updater = updater("waiter")
        val ready = updater.download(release(file))
        assertEquals("apk-bytes", ready.readText())
        assertTrue(updater.isDownloaded(release(file)))
    }

    @Test
    fun download_rejects_a_corrupted_file() {
        val file = apk("apk-bytes")
        val updater = updater("waiter")
        try {
            runBlocking { updater.download(release(file, sha = "0".repeat(64))) }
            fail("zədəli fayl qəbul olunmamalı idi")
        } catch (e: ApiError) {
            assertTrue(e.message.contains("zədəli"))
        }
        assertFalse(updater.isDownloaded(release(file, sha = "0".repeat(64))))
    }

    @Test
    fun download_refuses_non_https_urls() {
        val file = apk("apk-bytes")
        val updater = updater("waiter").apply { allowAnyScheme = false }
        try {
            runBlocking { updater.download(release(file)) }
            fail("https olmayan ünvan qəbul olunmamalı idi")
        } catch (e: ApiError) {
            assertTrue(e.message.contains("https"))
        }
    }

    @Test
    fun install_confirmation_opens_from_the_activity_when_there_is_one() {
        val app = RuntimeEnvironment.getApplication()
        val confirm = android.content.Intent("android.content.pm.action.CONFIRM_INSTALL")
        val opened = mutableListOf<android.content.Intent>()
        Updater.onConfirm = { opened += it }
        try {
            Updater.confirm(app, confirm)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals(listOf(confirm), opened)
            // Receiver-in kontekstindən açılmayıb (Xiaomi onu bloklayır)
            assertNull(org.robolectric.Shadows.shadowOf(app).nextStartedActivity)
        } finally {
            Updater.onConfirm = null
        }
        // Activity yoxdursa köhnə üsul: tətbiqin kontekstindən
        Updater.confirm(app, confirm)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals("android.content.pm.action.CONFIRM_INSTALL", org.robolectric.Shadows.shadowOf(app).nextStartedActivity.action)
    }

    @Test
    fun failed_install_offers_the_browser_link() {
        assertEquals("https://alfapos.app/release/s", Updater.publicLink("owner"))
        assertEquals("https://alfapos.app/release/o", Updater.publicLink("waiter"))
        val flow = UpdateFlow(updater("owner"), "1.1.1", kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        try {
            Updater.report("Quraşdırma ləğv edildi.")
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertEquals("Quraşdırma ləğv edildi.", flow.message)
            assertTrue(flow.offerBrowser)
            flow.openInBrowser()
            val opened = org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals("https://alfapos.app/release/s", opened.dataString)
            assertNull(flow.message)
            assertFalse(flow.offerBrowser)
        } finally {
            flow.close()
        }
    }

    @Test
    fun install_without_download_is_refused() {
        val file = apk("apk-bytes")
        try {
            updater("waiter").install(release(file))
            fail("yüklənməmiş fayl quraşdırılmamalı idi")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("yüklənməyib"))
        }
    }
}
