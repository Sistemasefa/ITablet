package mx.efa.itablet.integration

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom

/** Read-only client for the local ITablet SQL API. */
class ITabletApiClient(
    private val baseUrl: String,
    private val apiKey: String,
    allowPinnedDebugCertificate: Boolean = false,
    private val http: OkHttpClient = OkHttpClient()
) {
    private val client = if (allowPinnedDebugCertificate) pinnedClient() else http
    private fun pinnedClient(): OkHttpClient {
        require(baseUrl == "https://192.168.1.99:5080")
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val actual = MessageDigest.getInstance("SHA-256").digest(chain.first().encoded)
                    .joinToString("") { "%02x".format(it) }
                check(actual.equals(API_CERT_SHA256, ignoreCase = true)) { "Certificado API no autorizado" }
            }
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        return http.newBuilder().sslSocketFactory(ssl.socketFactory, trust)
            // Solo debug y solo con el certificado fijado arriba; el certificado local dice CN=localhost.
            .hostnameVerifier { hostname, _ -> hostname == "192.168.1.99" }
            .build()
    }
    companion object { private const val API_CERT_SHA256 = "587ef8ceddb1d5e5b32b9a126dd2eb7eb5acc2c0f42b337f75a6a8b66b9dd705" }
    private fun get(path: String): JSONArray {
        require(baseUrl.startsWith("https://")) { "La API ITablet debe usar HTTPS" }
        val url = baseUrl.trimEnd('/') + path
        val request = Request.Builder().url(url).header("X-ITablet-Api-Key", apiKey).get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("API ITablet HTTP ${response.code}: ${body.take(180)}")
            return JSONArray(body)
        }
    }

    fun bases(): JSONArray = get("/api/bases")

    fun warehouses(database: String): JSONArray =
        get("/api/almacenes?baseDatos=${java.net.URLEncoder.encode(database, "UTF-8")}")

    fun stock(database: String, warehouse: String): JSONArray =
        get("/api/lotes?baseDatos=${java.net.URLEncoder.encode(database, "UTF-8")}" +
            "&almacen=${java.net.URLEncoder.encode(warehouse, "UTF-8")}")
}
