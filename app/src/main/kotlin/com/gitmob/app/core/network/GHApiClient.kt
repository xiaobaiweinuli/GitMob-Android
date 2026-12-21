package com.gitmob.app.core.network

import com.gitmob.app.core.auth.AccessTokenProvider
import com.gitmob.app.core.auth.AccountEpoch
import com.gitmob.app.core.auth.AccountContext
import com.gitmob.app.core.error.HttpStatusException
import com.gitmob.app.core.error.UnauthorizedException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Call
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import okhttp3.CookieJar
import java.io.IOException
import kotlinx.coroutines.withContext
import java.net.URI
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@PublishedApi
internal const val REST_API_VERSION = "2026-03-10" // 最新版本（2026-03-10 发布），升级前先读 GitHub 变更日志
@PublishedApi
internal const val USER_AGENT = "GitMob-Android"     // REST 强制要求，缺失会被拒绝

// public inline 函数（get/post/patch/...）的默认参数用到了这个值，inline 函数的字节码
// 会被复制到调用方所在的位置，编译器要求它引用到的一切符号至少和它自己一样公开可见，
// private 不够格。@PublishedApi 是 Kotlin 官方为这种场景设计的注解：语义上仍然当作
// "不要在这个类外面直接用它"，但放行给 inline 函数用，不用把可见性放宽成完全 public。
@PublishedApi
internal const val DEFAULT_ACCEPT = "application/vnd.github+json"

/**
 * 纯 REST 客户端。GraphQL 已全部迁移到 Apollo Kotlin（见 NetworkModule.provideApolloClient），
 * 两套通道复用同一个 OkHttpClient 实例（超时/连接池一致），请求头各自拼接。
 * 详见技能 references/http-headers.md。
 *
 * 不使用 Retrofit——REST 端点数量不多，手写比维护 Retrofit interface 更直观。
 */
@Singleton
class GHApiClient @Inject constructor(
    // 下面三个原来是 private val——被 public inline 函数（get/post/patch 等）直接
    // 引用到，必须至少是 internal 才能通过编译，用 @PublishedApi 标记"仅供 inline 用，
    // 别当成正常的公开 API 调用"，道理同 DEFAULT_ACCEPT。
    @PublishedApi internal val okHttpClient: OkHttpClient,
    @PublishedApi internal val json: Json,
    @PublishedApi internal val tokenProvider: AccessTokenProvider,
    @Named("restBaseUrl") private val restBaseUrl: String,
) {
    // 生产环境的默认值由 NetworkModule 用 @Named 提供；单元测试里不走 Hilt，
    // 直接 new GHApiClient(..., restBaseUrl = mockServer.url("/").toString(), ...) 即可，
    // 见 references/testing.md。
    // ============ REST 系列 ============

    suspend inline fun <reified T> get(
        path: String,
        accept: String = DEFAULT_ACCEPT,
    ): T = executeRest("GET", path, body = null, accept = accept)

    suspend inline fun <reified T> getConditional(
        path: String,
        etag: String?,
        accept: String = DEFAULT_ACCEPT,
    ): ConditionalResponse<T> = when (val response = readConditional(path, etag, accept)) {
        is ConditionalResponse.Modified -> ConditionalResponse.Modified(json.decodeOnDefault<T>(response.body), response.etag)
        is ConditionalResponse.NotModified -> response
    }

    @PublishedApi
    internal suspend fun readConditional(path: String, etag: String?, accept: String): ConditionalResponse<ByteArray> {
        val request = restRequest("GET", path, body = null, accept = accept).newBuilder()
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        return readAccountResponse(okHttpClient.newCall(request)) { response ->
            if (response.code == 304 && etag != null) ConditionalResponse.NotModified(response.header("ETag"))
            else ConditionalResponse.Modified(readResponseBytes(response), response.header("ETag"))
        }
    }

    /** 固定公共资源读取，不携带用户凭证，也不依赖账号会话。 */
    suspend inline fun <reified T> getPublic(path: String): T =
        json.decodeOnDefault(readPublic(path))

    @PublishedApi
    internal suspend fun readPublic(path: String): String {
        val request = Request.Builder()
            .url("$restBaseUrl$path")
            .header("Accept", DEFAULT_ACCEPT)
            .header("X-GitHub-Api-Version", REST_API_VERSION)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return okHttpClient.newCall(request).readCancellable { response ->
            if (!response.isSuccessful) {
                val code = if (response.code == 403 &&
                    (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null)
                ) 429 else response.code
                throw HttpStatusException(code, response.message)
            }
            response.body.string()
        }
    }

    /**
     * 抓取 GitHub 网页（Trending 这类只有 HTML 页面的入口），不带 API 凭证也不带 JSON Accept。
     */
    suspend fun getWebPage(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return okHttpClient.newCall(request).readCancellable { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, response.message)
            response.body.string()
        }
    }

    suspend inline fun <reified T, reified B> post(
        path: String,
        body: B,
        accept: String = DEFAULT_ACCEPT,
    ): T = executeRest("POST", path, json.encodeOnDefault(body), accept = accept)

    suspend inline fun <reified T, reified B> patch(
        path: String,
        body: B,
        accept: String = DEFAULT_ACCEPT,
    ): T = executeRest("PATCH", path, json.encodeOnDefault(body), accept = accept)

    /** 不需要请求体的 PATCH（比如"标记单条通知已读"这种纯动作型接口） */
    suspend inline fun <reified T> patchNoBody(path: String, accept: String = DEFAULT_ACCEPT): T =
        executeRest("PATCH", path, body = null, accept = accept)

    suspend inline fun <reified T, reified B> put(
        path: String,
        body: B,
        accept: String = DEFAULT_ACCEPT,
    ): T = executeRest("PUT", path, json.encodeOnDefault(body), accept = accept)

    /** 不需要请求体的 PUT（比如"全部标记已读"这种纯动作型接口） */
    suspend inline fun <reified T> putNoBody(path: String, accept: String = DEFAULT_ACCEPT): T =
        executeRest("PUT", path, body = null, accept = accept)

    suspend inline fun <reified T> delete(path: String, accept: String = DEFAULT_ACCEPT): T =
        executeRest("DELETE", path, body = null, accept = accept)

    // 拿原始内容（diff/patch/raw 文件等），不经过 JSON 解码
    suspend fun getRaw(path: String, accept: String): String = executeRestRaw("GET", path, accept)

    /** 二进制文件和目录 ZIP 组装使用；不得先转 String，避免破坏任意字节内容。 */
    suspend fun getRawBytes(path: String, accept: String, maxBytes: Int? = null): ByteArray =
        readRest("GET", path, body = null, accept = accept, maxBytes = maxBytes)

    /** Public image fetches never receive API credentials or GitHub-specific headers. */
    internal suspend fun getPublicImageBytes(url: String, maxBytes: Int): ByteArray {
        val parsed = url.toHttpUrl()
        require(parsed.username.isEmpty() && parsed.password.isEmpty())
        return readUpload(Request.Builder().url(parsed).header("Accept", "image/*").get().build(), maxBytes)
    }

    /** Public media streams never receive API credentials, including after redirects. */
    internal fun mediaClient(epoch: AccountEpoch): OkHttpClient = okHttpClient.newBuilder()
        .dispatcher(okhttp3.Dispatcher(okHttpClient.dispatcher.executorService))
        .addNetworkInterceptor { chain ->
            try {
                epoch.ensureCurrent()
                val request = chain.request().newBuilder()
                    .removeHeader("Authorization")
                    .removeHeader("X-GitHub-Api-Version")
                    .removeHeader("Accept")
                    .build()
                val response = chain.proceed(request)
                try {
                    epoch.ensureCurrent()
                    response
                } catch (e: Exception) {
                    response.close()
                    throw e
                }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Media request failed", e)
            }
        }.build()

    /** Inspect a clicked attachment without buffering its body or attaching account credentials. */
    internal suspend fun inspectPublicMediaType(url: String): String? {
        val parsed = url.toHttpUrl()
        require(parsed.username.isEmpty() && parsed.password.isEmpty())
        val request = Request.Builder().url(parsed).header("Range", "bytes=0-0").get().build()
        return readAccountResponse(okHttpClient.newCall(request)) { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, "Resource request failed")
            response.header("Content-Type")?.substringBefore(';')?.trim()
        }
    }

    /**
     * Resolve a GitHub REST download endpoint without following its redirect.
     * The returned signed URL is deliberately unauthenticated so it can be opened
     * by an external browser without leaking the PAT.
     */
    suspend fun resolveRestDownloadUrl(path: String, accept: String = DEFAULT_ACCEPT): String? {
        val epoch = AccountContext.ensureCurrent()
        val token = tokenProvider.getToken() ?: throw UnauthorizedException()
        epoch.ensureCurrent()
        val request = Request.Builder()
            .url("$restBaseUrl$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", REST_API_VERSION)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        val noRedirectClient = okHttpClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        return readAccountResponse(noRedirectClient.newCall(request)) { response ->
            if (response.code !in setOf(301, 302, 303, 307, 308)) {
                if (!response.isSuccessful) {
                    val code = if (response.code == 403 &&
                        (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null)
                    ) 429 else response.code
                    throw HttpStatusException(code, "Download endpoint returned $code")
                }
                return@readAccountResponse null
            }
            val location = response.header("Location") ?: return@readAccountResponse null
            val resolved = runCatching { URI(request.url.toString()).resolve(location).normalize() }.getOrNull()
                ?: return@readAccountResponse null
            if (!resolved.isAbsolute || !resolved.scheme.equals("https", ignoreCase = true) || resolved.userInfo != null || resolved.host.isNullOrBlank()) {
                return@readAccountResponse null
            }
            resolved.toString()
        }.also { epoch.ensureCurrent() }
    }

    /** Bounded, cancellable plain text preview. Signed URLs and API credentials never enter UI state. */
    suspend fun getActionLogPreview(url: String, maxBytes: Int = 1024 * 1024, maxLines: Int = 10_000): ActionLogPreview {
        require(maxBytes > 0 && maxLines > 0)
        val parsed = url.toHttpUrl()
        require(parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty())
        val epoch = AccountContext.ensureCurrent()
        val context = currentCoroutineContext()
        val client = okHttpClient.newBuilder().cookieJar(CookieJar.NO_COOKIES)
            .authenticator(okhttp3.Authenticator.NONE).cache(null)
            .followRedirects(false).followSslRedirects(false).build()
        val request = Request.Builder().url(parsed).header("Accept", "text/plain").get().build()
        try {
            return client.newCall(request).readCancellable { response ->
                if (!response.isSuccessful) {
                    val code = if (response.code == 403 &&
                        (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null)
                    ) 429 else response.code
                    throw HttpStatusException(code, "Log request failed ($code)")
                }
                val source = response.body.source()
                val output = okio.Buffer()
                val chunk = okio.Buffer()
                var lines = 0
                var truncated = false
                while (output.size < maxBytes && lines < maxLines) {
                    context.ensureActive()
                    val count = source.read(chunk, minOf(8192L, maxBytes.toLong() - output.size))
                    if (count == -1L) break
                    val bytes = chunk.readByteArray()
                    var keep = bytes.size
                    for (index in bytes.indices) {
                        if (bytes[index] == 10.toByte() && ++lines == maxLines) {
                            keep = index + 1
                            break
                        }
                    }
                    output.write(bytes, 0, keep)
                    if (keep < bytes.size) { truncated = true; break }
                }
                if (!truncated && (output.size == maxBytes.toLong() || lines == maxLines)) truncated = !source.exhausted()
                val bytes = output.readByteArray()
                // Do not manufacture a replacement glyph when the byte limit cuts a UTF-8 code point.
                var end = bytes.size
                if (truncated && end > 0) {
                    var lead = end - 1
                    while (lead > 0 && bytes[lead].toInt() and 0xC0 == 0x80) lead--
                    val first = bytes[lead].toInt() and 0xFF
                    val expected = when { first >= 0xF0 -> 4; first >= 0xE0 -> 3; first >= 0xC0 -> 2; else -> 1 }
                    if (end - lead < expected) end = lead
                }
                ActionLogPreview(bytes.decodeToString(0, end), truncated)
            }.also { context.ensureActive(); epoch.ensureCurrent() }
        } catch (_: IOException) {
            // Transport exception messages can contain the temporary signed address.
            throw IOException("Action log transport failed")
        }
    }

    /** Release assets retain the same authentication, REST headers, and cancellable transport. */
    suspend inline fun <reified T> uploadFile(url: String, contentType: String, file: File, length: Long, noinline progress: (Long, Long) -> Unit): T =
        json.decodeOnDefault(readFileUpload(url, contentType, file, length, progress))

    @PublishedApi
    internal suspend fun readFileUpload(url: String, contentType: String, file: File, length: Long, progress: (Long, Long) -> Unit): ByteArray {
        val epoch = AccountContext.ensureCurrent()
        val context = currentCoroutineContext()
        val token = tokenProvider.getToken() ?: throw UnauthorizedException()
        epoch.ensureCurrent()
        val body = FileUploadRequestBody(file, contentType.toMediaType(), length, {
            if (!context.isActive || !epoch.isCurrent) throw java.io.InterruptedIOException("Upload cancelled")
        }, progress)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", DEFAULT_ACCEPT)
            .header("X-GitHub-Api-Version", REST_API_VERSION)
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        try {
            return readUpload(request)
        } finally {
            // Cancellation resumes the caller before OkHttp finishes unwinding its writer.
            // Wait off Main before the repository removes the private file (also required on Windows).
            withContext(NonCancellable + Dispatchers.IO) { body.awaitIdle() }
        }
    }

    suspend inline fun <reified T> executeRest(method: String, path: String, body: String?, accept: String): T {
        val bytes = readRest(method, path, body, accept)
        if (bytes.isEmpty() && T::class == Unit::class) {
            @Suppress("UNCHECKED_CAST")
            return Unit as T
        }
        return json.decodeOnDefault(bytes)
    }

    suspend fun executeRestRaw(method: String, path: String, accept: String): String {
        val bytes = readRest(method, path, body = null, accept = accept)
        return withContext(Dispatchers.Default) { bytes.decodeToString() }
    }

    // executeRest（public inline）直接调用这个函数，同样必须至少 internal 才能过编译，
    // 但它自己内部访问 restBaseUrl 这些私有成员没问题——它本身不是 inline，字节码不会被
    // 复制到别处，"泄漏"规则只约束 inline 函数体直接引用到的符号，不会顺着调用链传递。
    @PublishedApi
    internal suspend fun readRest(method: String, path: String, body: String?, accept: String, maxBytes: Int? = null): ByteArray =
        readUpload(restRequest(method, path, body, accept), maxBytes)

    private suspend fun restRequest(method: String, path: String, body: String?, accept: String): Request {
        val epoch = AccountContext.ensureCurrent()
        val token = tokenProvider.getToken() ?: throw UnauthorizedException()
        epoch.ensureCurrent()
        val requestBuilder = Request.Builder()
            .url("$restBaseUrl$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)                          // REST 专属：媒体类型协商，按调用方传入
            .header("X-GitHub-Api-Version", REST_API_VERSION)   // REST 专属：版本锁定，GraphQL 没有这个概念
            .header("User-Agent", USER_AGENT)

        return when (method) {
            "GET" -> requestBuilder.get()
            "POST" -> requestBuilder.post(body!!.toRequestBody("application/json".toMediaType()))
            "PATCH" -> if (body != null) {
                requestBuilder.patch(body.toRequestBody("application/json".toMediaType()))
            } else {
                requestBuilder.patch("".toRequestBody(null))
            }
            "PUT" -> if (body != null) {
                requestBuilder.put(body.toRequestBody("application/json".toMediaType()))
            } else {
                // 有些 REST 接口的 PUT 不需要请求体（比如"全部标记已读"），
                // OkHttp 的 put() 必须传 RequestBody，用空 body 占位
                requestBuilder.put("".toRequestBody(null))
            }
            "DELETE" -> requestBuilder.delete()
            else -> throw IllegalArgumentException("不支持的方法: $method")
        }.build()
    }

    @PublishedApi
    internal suspend fun readUpload(request: Request, maxBytes: Int? = null): ByteArray =
        readAccountResponse(okHttpClient.newCall(request)) { readResponseBytes(it, maxBytes) }

    private fun readResponseBytes(response: Response, maxBytes: Int? = null): ByteArray {
        if (maxBytes != null && !response.isSuccessful) throw HttpStatusException(response.code, "Image request failed")
        val bytes = if (maxBytes == null) response.body.bytes() else {
            require(maxBytes > 0)
            if (response.body.contentLength() > maxBytes) throw ResourceSizeLimitException()
            val buffer = okio.Buffer()
            val source = response.body.source()
            while (source.read(buffer, minOf(8192L, maxBytes.toLong() + 1 - buffer.size)) != -1L) {
                if (buffer.size > maxBytes) throw ResourceSizeLimitException()
            }
            buffer.readByteArray()
        }
        if (!response.isSuccessful) {
            val code = if (response.code == 403 &&
                (response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null)
            ) 429 else response.code
            throw HttpStatusException(code, bytes.decodeToString())
        }
        return bytes
    }

    private suspend fun <T> readAccountResponse(call: Call, read: (Response) -> T): T {
        val epoch = AccountContext.ensureCurrent()
        val authorization = call.request().header("Authorization")
        var rejectedToken: String? = null
        return try {
            call.readCancellable { response ->
                // 跨域重定向会移除 Authorization；匿名资源的 401 不代表账号失效。
                if (response.code == 401 && authorization != null &&
                    response.request.header("Authorization") == authorization
                ) {
                    rejectedToken = authorization.removePrefix("Bearer ")
                    throw HttpStatusException(401, "GitHub rejected the access token")
                }
                read(response)
            }.also { epoch.ensureCurrent() }
        } catch (e: HttpStatusException) {
            epoch.ensureCurrent()
            rejectedToken?.let { tokenProvider.onUnauthorized(it, epoch) }
            throw e
        }
    }
}

/** Network payload; repository maps it into the action log domain model. */
data class ActionLogPreview(val text: String, val truncated: Boolean)

sealed interface ConditionalResponse<out T> {
    data class Modified<T>(val body: T, val etag: String?) : ConditionalResponse<T>
    data class NotModified(val etag: String?) : ConditionalResponse<Nothing>
}
