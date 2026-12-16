package com.trevisolli.agendawidget.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Cliente HTTP compartilhado (OkHttp: HTTP/2 + reuso de conexões TLS entre chamadas à IA, Todoist e clima). */
internal object Http {
    /** Tempo máximo de espera da resposta só para esta thread (pedidos interativos são mais curtos). */
    val readTimeoutOverride = ThreadLocal<Int?>()

    private const val USER_AGENT = "Consigliere/1.0 (app pessoal)"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val sharedClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun client(): OkHttpClient {
        val overrideMs = readTimeoutOverride.get() ?: return sharedClient
        return sharedClient.newBuilder()
            .readTimeout(overrideMs.toLong(), TimeUnit.MILLISECONDS)
            .build()
    }

    fun getJson(url: String, bearer: String): JSONObject =
        request("GET", url, mapOf("Authorization" to "Bearer $bearer"), null)

    fun get(url: String, headers: Map<String, String>): JSONObject = request("GET", url, headers, null)

    fun postJson(url: String, headers: Map<String, String>, body: JSONObject): JSONObject =
        request("POST", url, headers, body)

    /** Envia um arquivo + campos de texto (multipart/form-data). */
    fun postMultipart(
        url: String, headers: Map<String, String>, fields: Map<String, String>,
        fileField: String, fileName: String, mime: String, bytes: ByteArray,
    ): JSONObject {
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            fields.forEach { (k, v) -> addFormDataPart(k, v) }
            addFormDataPart(fileField, fileName, bytes.toRequestBody(mime.toMediaType()))
        }.build()
        val req = Request.Builder().url(url).post(multipart).apply {
            header("Accept", "application/json")
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client().newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("HTTP ${res.code} ${text.take(3000)}")
            return parseJsonOrIo(text)
        }
    }

    fun delete(url: String, headers: Map<String, String>): JSONObject = request("DELETE", url, headers, null)

    /** GET JSON sem autenticação (APIs públicas). */
    fun getPublic(url: String): JSONObject = request("GET", url, mapOf("User-Agent" to USER_AGENT), null)

    fun getBytes(url: String): ByteArray {
        val req = Request.Builder().url(url).get().header("User-Agent", USER_AGENT).build()
        val quick = sharedClient.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        quick.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            return res.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun request(method: String, url: String, headers: Map<String, String>, body: JSONObject?): JSONObject {
        val reqBody = when {
            body != null -> body.toString().toRequestBody(JSON_MEDIA)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val req = Request.Builder().url(url).method(method, reqBody).apply {
            header("Accept", "application/json")
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        client().newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw IOException("HTTP ${res.code} ${text.take(3000)}")
            return parseJsonOrIo(text)
        }
    }

    private fun parseJsonOrIo(text: String): JSONObject {
        if (text.isBlank()) return JSONObject()
        return try {
            JSONObject(text)
        } catch (e: org.json.JSONException) {
            // Portal cativo de Wi-Fi / proxy devolve HTML com HTTP 200: trata como erro de rede (não apaga áudio da fila).
            throw IOException("Resposta inválida do servidor", e)
        }
    }
}
