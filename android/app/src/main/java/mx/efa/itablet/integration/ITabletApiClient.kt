package mx.efa.itablet.integration

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** Read-only client for the local ITablet SQL API. */
class ITabletApiClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val http: OkHttpClient = OkHttpClient()
) {
    private fun get(path: String): JSONArray {
        require(baseUrl.startsWith("https://")) { "La API ITablet debe usar HTTPS" }
        val url = baseUrl.trimEnd('/') + path
        val request = Request.Builder().url(url).header("X-ITablet-Api-Key", apiKey).get().build()
        http.newCall(request).execute().use { response ->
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
