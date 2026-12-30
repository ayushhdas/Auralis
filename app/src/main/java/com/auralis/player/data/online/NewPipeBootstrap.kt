package com.auralis.player.data.online

import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.http.HttpMethod
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class OkHttpNewPipeDownloader(private val client: OkHttpClient) : Downloader() {
    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val MAX_RESPONSE_BYTES = 12 * 1024 * 1024
    }

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: NpRequest): NpResponse {
        val method = request.httpMethod()
        val url = request.url()
        val bodyBytes = request.dataToSend()
        val contentType = request.headers().entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.firstOrNull()
            ?.toMediaTypeOrNull()

        val reqBody = when {
            bodyBytes != null -> bodyBytes.toRequestBody(contentType)
            HttpMethod.requiresRequestBody(method) ->
                ByteArray(0).toRequestBody(contentType ?: "application/json".toMediaTypeOrNull())
            else -> null
        }

        val builder = Request.Builder()
            .url(url)
            .method(method, reqBody)
            .header("User-Agent", USER_AGENT)

        request.headers().forEach { (key, values) ->
            if (values.size > 1) {
                builder.removeHeader(key)
                values.forEach { builder.addHeader(key, it) }
            } else if (values.size == 1) {
                builder.header(key, values[0])
            }
        }

        client.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 429) {
                throw ReCaptchaException("Rate limited by host", url)
            }
            val bodyString = resp.body?.let { body ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                body.byteStream().use { inp ->
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) throw IOException("Response exceeds 12 MB limit")
                        out.write(buf, 0, n)
                    }
                }
                out.toString(Charsets.UTF_8.name())
            }
            val headerMap = mutableMapOf<String, MutableList<String>>()
            for (i in 0 until resp.headers.size) {
                val name = resp.headers.name(i)
                val value = resp.headers.value(i)
                headerMap.getOrPut(name) { mutableListOf() }.add(value)
            }
            return NpResponse(
                resp.code,
                resp.message,
                headerMap,
                bodyString,
                resp.request.url.toString()
            )
        }
    }
}

object NewPipeBootstrap {
    private const val TAG = "NewPipeBootstrap"
    @Volatile private var initialized = false

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }

    /** Short-timeout derived client for low-latency lyrics/metadata racing. */
    val fastApiClient: OkHttpClient by lazy {
        sharedHttpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    @Synchronized
    fun ensureInitialized() {
        if (initialized) return
        runCatching {
            val locale = Locale.getDefault()
            val lang = locale.language.takeIf { it.length == 2 } ?: "en"
            val country = locale.country.takeIf { it.length == 2 } ?: "IN"
            NewPipe.init(
                OkHttpNewPipeDownloader(sharedHttpClient),
                Localization(lang, country),
                ContentCountry(country)
            )
            initialized = true
        }.onFailure {
            Log.e(TAG, "NewPipe initialization failed", it)
        }
    }
}
