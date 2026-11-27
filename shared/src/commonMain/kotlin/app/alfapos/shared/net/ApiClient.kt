package app.alfapos.shared.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.CookieEncoding
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.isSuccess
import io.ktor.util.date.GMTDate
import app.alfapos.shared.nowMillis
import app.alfapos.shared.store.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serverin rədd cavabı (4xx/5xx). `fields` — sahə xətaları (422), `message` onların birincisidir. */
class ApiError(val status: Int, override val message: String, val fields: Map<String, String> = emptyMap()) : Exception(message) {
    /** ApprovalService::REQUIRED — menecer PIN-i soruşulub sorğu təkrarlanır. */
    val needsApproval: Boolean get() = fields.containsKey("approver_pin")

    /** EnsureSubscriptionActive: abunəlik ödənilməyib. */
    val isBlocked: Boolean get() = status == 402
}

/** Sessiya bitib (401, 419 və ya giriş səhifəsinə yönləndirmə) — PIN ilə yenidən daxil olmaq lazımdır. */
class SessionExpired(message: String = "Sessiya bitib. Yenidən PIN ilə daxil olun.") : Exception(message)

/** Serverə çatmaq olmadı (bağlantı yoxdur / vaxt bitdi). */
class Offline(message: String = "Serverə qoşulmaq olmadı.") : Exception(message)

expect fun defaultEngine(): HttpClientEngine

/**
 * Hər klient üçün ayrıca yaddaş cookie qabı (kassadakı CookieJar kimi, ada görə) + CSRF tokeni.
 * Bütün giriş qısa kritik hissədir və Mutex.tryLock ilə (suspend olmadan) qorunur, ona görə
 * clearSession() adi funksiya ola bilir.
 * [persist] verilibsə (sahib tətbiqi: şifrələnmiş saxlayıcı) qab hər dəyişiklikdə ora yazılır və başlanğıcda oradan
 * oxunur — tətbiq yenidən açılanda sessiya qalır. Vaxtı keçmiş cookie-lər oxunmur.
 */
private class MemoryCookies(private val persist: KeyValueStore?) : CookiesStorage {
    private val mutex = Mutex()
    private val jar = mutableMapOf<String, Cookie>()
    private var csrfToken: String? = null

    init {
        persist?.get(SESSION_KEY)?.let { restore(it) }
    }

    private fun restore(text: String) {
        val saved = try { J.parse(text) } catch (e: Exception) { return }
        val now = nowMillis()
        saved["cookies"].items.forEach { c ->
            val name = c["name"].str ?: return@forEach
            val expires = c["expires"].longOrNull
            if (expires != null && expires <= now) return@forEach
            jar[name] = Cookie(
                name = name,
                value = c["value"].str.orEmpty(),
                encoding = runCatching { CookieEncoding.valueOf(c["encoding"].str.orEmpty()) }.getOrDefault(CookieEncoding.RAW),
                expires = expires?.let { GMTDate(it) },
                domain = c["domain"].str,
                path = c["path"].str,
                secure = c["secure"].bool,
                httpOnly = c["http_only"].bool,
            )
        }
        csrfToken = saved["csrf"].str
    }

    /** Kilid altında çağırılır. */
    private fun save() {
        val store = persist ?: return
        if (jar.isEmpty() && csrfToken == null) {
            store.set(SESSION_KEY, null)
            return
        }
        store.set(
            SESSION_KEY,
            J.stringify(
                mapOf(
                    "cookies" to jar.values.map { c ->
                        mapOf(
                            "name" to c.name, "value" to c.value, "encoding" to c.encoding.name, "expires" to c.expires?.timestamp,
                            "domain" to c.domain, "path" to c.path, "secure" to c.secure, "http_only" to c.httpOnly,
                        )
                    },
                    "csrf" to csrfToken,
                ),
            ),
        )
    }

    val isEmpty: Boolean get() = locked { jar.isEmpty() }

    private inline fun <T> locked(block: () -> T): T {
        while (!mutex.tryLock()) { /* kritik hissə qısadır */ }
        try {
            return block()
        } finally {
            mutex.unlock()
        }
    }

    override suspend fun get(requestUrl: Url): List<Cookie> = locked { jar.values.toList() }

    override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
        if (cookie.name.isBlank()) return
        locked {
            val expired = cookie.maxAge == 0 || (cookie.value.isEmpty() && cookie.expires != null)
            // Max-Age saniyədir: saxlanan cookie üçün mütləq vaxta çevrilir
            val kept = if (cookie.expires == null && (cookie.maxAge ?: 0) > 0) cookie.copy(expires = GMTDate(nowMillis() + cookie.maxAge!! * 1000L)) else cookie
            if (expired) jar.remove(cookie.name) else jar[cookie.name] = kept
            save()
        }
    }

    fun clear() = locked {
        jar.clear()
        csrfToken = null
        save()
    }

    fun xsrf(): String? = locked { jar["XSRF-TOKEN"]?.value }

    var csrf: String?
        get() = locked { csrfToken }
        set(value) = locked {
            if (csrfToken != value) {
                csrfToken = value
                save()
            }
        }

    override fun close() {}

    companion object {
        const val SESSION_KEY = "session_cookies"
    }
}

/**
 * Kassanın Api.kt protokolu: sessiya cookie-si (yaddaşda), Laravel-in XSRF-TOKEN cookie-si URL-decode olunub
 * X-XSRF-TOKEN başlığı kimi qayıdır, yönləndirmə izlənmir, timeout-lar 8s/45s.
 */
class ApiClient(
    baseUrl: String,
    engine: HttpClientEngine = defaultEngine(),
    /** false: X-AlfaPOS-Net başlığı heç göndərilmir (sahib tətbiqi: həmişə bulud, şəbəkəyə etibar yoxdur). */
    private val sendsNetwork: Boolean = true,
    /** Sessiya cookie-lərinin saxlandığı yer (sahib tətbiqi: şifrələnmiş); null — yalnız yaddaşda. */
    val sessionStore: KeyValueStore? = null,
) {
    val baseUrl: String = baseUrl.trimEnd('/')

    private val cookies = MemoryCookies(sessionStore)

    /** Saxlanmış (və ya bu prosesdə alınmış) sessiya cookie-si varmı. */
    val hasSession: Boolean get() = !cookies.isEmpty

    private val http = HttpClient(engine) {
        followRedirects = false
        expectSuccess = false
        install(HttpCookies) { storage = cookies }
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000
            requestTimeoutMillis = 45_000
            socketTimeoutMillis = 45_000
        }
    }

    /** Server şəkilləri nisbi ünvanla verir (/storage/...). */
    fun absolute(url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("/") && !url.startsWith("//") -> baseUrl + url
        url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost") ->
            baseUrl + url.substringAfter("://").substringAfter('/', "").let { "/$it" }
        else -> url
    }

    fun clearSession() = cookies.clear()

    suspend fun get(path: String): J = send(HttpMethod.Get, path, null)

    suspend fun post(path: String, body: Map<String, Any?> = emptyMap()): J = send(HttpMethod.Post, path, body)

    suspend fun put(path: String, body: Map<String, Any?> = emptyMap()): J = send(HttpMethod.Put, path, body)

    suspend fun delete(path: String): J = send(HttpMethod.Delete, path, null)

    /** İdarəetmə səhifəsinin məlumatı (NativeResponses: {view, data}). */
    suspend fun page(path: String): J {
        val page = get(path)
        if (!page.has("data")) throw ApiError(0, "Səhifə açılmadı ($path).")
        return page["data"]
    }

    private fun decode(value: String): String =
        if (value.contains('%')) runCatching { value.decodeURLQueryComponent(plusIsSpace = false) }.getOrDefault(value) else value

    private suspend fun send(method: HttpMethod, path: String, body: Map<String, Any?>?): J {
        val response: HttpResponse = try {
            val xsrfToken = cookies.xsrf()?.let { decode(it) }
            http.request {
                url("$baseUrl/${path.trimStart('/')}")
                this.method = method
                header(HttpHeaders.Accept, "application/json")
                header("X-Requested-With", "XMLHttpRequest")
                // Saytın idarəetmə səhifələri bu başlıqla JSON qaytarır (App\Http\Middleware\NativeResponses)
                header("X-AlfaPOS-Native", "1")
                if (sendsNetwork) network?.let { header("X-AlfaPOS-Net", it) }
                xsrfToken?.let { header("X-XSRF-TOKEN", it) }
                cookies.csrf?.let { header("X-CSRF-TOKEN", it) }
                val payload = when {
                    body != null -> J.stringify(body)
                    method != HttpMethod.Get -> "{}"
                    else -> null
                }
                if (payload != null) setBody(TextContent(payload, ContentType.Application.Json))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val timeout = e::class.simpleName?.contains("Timeout") == true
            throw Offline(if (timeout) "Server cavab vermədi (vaxt bitdi)." else "Serverə qoşulmaq olmadı: ${e.message ?: "şəbəkə yoxdur"}")
        }

        val status = response.status.value
        val ok = response.status.isSuccess()
        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (ok) throw Offline("Server cavabı yarımçıq kəsildi.")
            ""
        }
        return when {
            response.status.isSuccess() -> {
                val json = try { J.parse(text) } catch (e: Exception) { throw ApiError(status, "Serverin cavabı oxunmadı.") }
                json["csrf"].str?.let { cookies.csrf = it }
                json
            }
            status in 300..399 -> {
                if (response.headers[HttpHeaders.Location]?.contains("/login") == true) throw SessionExpired()
                throw ApiError(status, "Gözlənilməz yönləndirmə.")
            }
            status == 401 || status == 419 -> throw SessionExpired()
            else -> throw failure(status, text)
        }
    }

    private fun failure(status: Int, text: String): ApiError {
        val json = try { J.parse(text) } catch (e: Exception) { J.EMPTY }
        val errors = json["errors"].keys.associateWith { key -> json["errors"][key][0].str ?: json["errors"][key].str ?: "" }
        val message = errors.values.firstOrNull { it.isNotBlank() }
            ?: json["message"].str?.takeIf { it.isNotBlank() }
            ?: when (status) {
                403 -> "Bu əməliyyata icazəniz yoxdur."
                404 -> "Tapılmadı."
                423 -> "Terminal kilidlidir."
                else -> "Server xətası ($status)."
            }
        return ApiError(status, message, errors)
    }

    companion object {
        /** "wifi" və ya "ethernet"; mobil internet / VPN / metered Wi-Fi-da null (X-AlfaPOS-Net). */
        var network: String? = null
    }
}
