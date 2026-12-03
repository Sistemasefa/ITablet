package mx.efa.itablet

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.microsoft.identity.client.*
import com.microsoft.identity.client.exception.MsalException
import mx.efa.itablet.data.*
import mx.efa.itablet.integration.*
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SapWarehouse(val code: String, val description: String)

fun inventoryColor(sap: Double, counted: Double?, manual: Boolean = false): Color? {
    if (manual) return Color(0xFFFFF59D)
    if (counted == null || sap <= 0.0) return null
    val ratio = counted / sap
    return when {
        ratio < 0.99 -> Color(0xFFFFCDD2)
        ratio > 1.01 -> Color(0xFFBBDEFB)
        else -> Color(0xFFC8E6C9)
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var store: InventoryStore
    private lateinit var credentials: DeviceCredentials
    private var sapConfigured by mutableStateOf(false)
    private var apiConfigured by mutableStateOf(false)
    private var microsoftConfigured by mutableStateOf(false)
    private var active by mutableStateOf<InventoryHeader?>(null)
    private var screen by mutableStateOf("home")
    private var msalApp: IMultipleAccountPublicClientApplication? = null
    private var msalStatus by mutableStateOf("Inicializando Microsoft 365...")
    private var sapStatus by mutableStateOf("SAP sin conectar")
    private var busy by mutableStateOf(false)
    @Volatile private var cancelDownload = false
    private var warehouses by mutableStateOf<List<SapWarehouse>>(emptyList())
    private var sapClient: SapServiceLayerClient? = null
    private var apiClient: ITabletApiClient? = null
    private var rows by mutableStateOf<List<JSONObject>>(emptyList())
    private var history by mutableStateOf<List<InventoryHeader>>(emptyList())
    private var selectedHistory by mutableStateOf<InventoryHeader?>(null)
    private var status by mutableStateOf("")
    private fun refresh() {
        active = store.active()
        rows = active?.let { store.rows(it.id) } ?: emptyList()
        history = store.history()
    }
    private fun date(value: Long?): String = value?.let {
        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(it))
    } ?: "—"
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = InventoryStore(this)
        credentials = DeviceCredentials(this)
        sapConfigured = credentials.sap() != null
        apiConfigured = credentials.api() != null
        microsoftConfigured = credentials.microsoftConfigured
        refresh()
        screen = if (active != null) "inventory" else if (sapConfigured && microsoftConfigured) "home" else "setup"
        PublicClientApplication.createMultipleAccountPublicClientApplication(
            applicationContext, R.raw.msal_config,
            object : IPublicClientApplication.IMultipleAccountApplicationCreatedListener {
                override fun onCreated(application: IMultipleAccountPublicClientApplication) {
                    msalApp = application
                    msalStatus = "Microsoft 365 listo"
                }
                override fun onError(exception: MsalException) {
                    msalStatus = "Microsoft 365: ${exception.errorCode}"
                }
            })
        setContent {
            MaterialTheme {
                var responsible by remember { mutableStateOf("") }
                var photoPath by remember { mutableStateOf("") }
                var sapUser by remember { mutableStateOf("") }
                var sapPassword by remember { mutableStateOf("") }
                var sapDatabase by remember { mutableStateOf("AlimentosEFA") }
                var apiUrl by remember { mutableStateOf("https://192.168.1.99:5080") }
                var apiKey by remember { mutableStateOf("") }
                var trustCertificate by remember { mutableStateOf(false) }
                var warehouse by remember { mutableStateOf("") }
                var selectedRow by remember { mutableStateOf<JSONObject?>(null) }
                var selectedArticleCode by remember { mutableStateOf<String?>(null) }
                var addingLot by remember { mutableStateOf(false) }
                var newBatch by remember { mutableStateOf("") }
                var showArticleSearch by remember { mutableStateOf(false) }
                var articleSearch by remember { mutableStateOf("") }
                var confirmIncompleteFinish by remember { mutableStateOf(false) }
                var qty by remember { mutableStateOf("") }
                var pieces by remember { mutableStateOf("") }
                var recountHistory by remember { mutableStateOf<List<RecountEntry>>(emptyList()) }
                var confirmDeleteRecount by remember { mutableStateOf<RecountEntry?>(null) }
                var addingAdditional by remember { mutableStateOf(false) }
                val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap: Bitmap? ->
                    if (bitmap != null) {
                        val file = File(filesDir, "responsible_${System.currentTimeMillis()}.jpg")
                        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                        photoPath = file.absolutePath
                    }
                }
                Column(Modifier.fillMaxSize().padding(16.dp)
                    .then(if (screen == "setup") Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ITablet · AlimentosEFA", style = MaterialTheme.typography.headlineSmall)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (status.isNotBlank()) Text(status)
                    when (screen) {
                        "home" -> {
                            if (active != null) {
                                Text("Inventario pendiente", style = MaterialTheme.typography.titleLarge)
                                Text("Responsable: ${active!!.responsible}")
                                Text("Almacén: ${active!!.warehouse}")
                                Text("Inicio: ${date(active!!.startedAt)}")
                                Button(onClick = { refresh(); screen = "inventory" }) { Text("Continuar inventario") }
                            } else {
                                Text("¿Quién realizará el inventario?", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(responsible, { responsible = it }, label = { Text("Nombre completo") })
                                Button(onClick = { camera.launch(null) }) { Text("Tomar fotografía obligatoria") }
                                Text(if (photoPath.isNotBlank()) "Fotografía capturada" else "Fotografía pendiente")
                                Button(enabled = responsible.isNotBlank() && photoPath.isNotBlank(), onClick = { loadWarehouses() }) {
                                    Text("Continuar")
                                }
                            }
                            OutlinedButton(onClick = { refresh(); screen = "history" }) { Text("Consulta de inventarios anteriores") }
                        }
                        "setup" -> {
                            Text("Configuración inicial de la tablet", style = MaterialTheme.typography.titleLarge)
                            Text("Primero SAP y Microsoft 365; después, cada inventario solo pide nombre y fotografía.")
                            Text("SAP: ${if (sapConfigured) "Configurado" else "Pendiente"} · Microsoft 365: ${if (microsoftConfigured) "Configurado" else "Pendiente"}")
                            Text("API ITablet: ${if (apiConfigured) "Configurada" else "Pendiente"}")
                            Text(msalStatus)
                            Button(enabled = msalApp != null, onClick = { signInMicrosoft() }) { Text("Iniciar sesión Microsoft 365") }
                            OutlinedTextField(sapDatabase, { sapDatabase = it }, label = { Text("Base de datos SAP") })
                            OutlinedTextField(sapUser, { sapUser = it }, label = { Text("Usuario SAP") })
                            OutlinedTextField(sapPassword, { sapPassword = it }, label = { Text("Contraseña SAP") }, visualTransformation = PasswordVisualTransformation())
                            OutlinedTextField(apiUrl, { apiUrl = it }, label = { Text("URL API ITablet") })
                            OutlinedTextField(apiKey, { apiKey = it }, label = { Text("Clave API ITablet") }, visualTransformation = PasswordVisualTransformation())
                            Button(enabled = !busy && apiUrl.startsWith("https://") && apiKey.isNotBlank(), onClick = {
                                credentials.saveApi(apiUrl, apiKey); apiConfigured = true; apiKey = ""
                            }) { Text("Guardar configuración API") }
                            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                                Row { Checkbox(trustCertificate, { trustCertificate = it }); Text("Aceptar certificado SAP vencido (solo pruebas)") }
                            }
                            Button(enabled = !busy && sapDatabase.isNotBlank() && sapUser.isNotBlank() && sapPassword.isNotBlank(),
                                onClick = { loginSap(sapDatabase, sapUser, sapPassword, trustCertificate) { credentials.saveSap(sapDatabase, sapUser, sapPassword, trustCertificate); sapConfigured = true; sapPassword = ""; if (microsoftConfigured) screen = if (active != null) "inventory" else "home" } }) {
                                Text("Conectar y consultar almacenes")
                            }
                            Text(sapStatus)
                            Button(enabled = sapConfigured && microsoftConfigured, onClick = { screen = if (active != null) "inventory" else "home" }) { Text("Terminar configuración") }
                        }
                        "warehouse" -> {
                            Text("Seleccionar almacén", style = MaterialTheme.typography.titleLarge)
                            LazyColumn(Modifier.weight(1f)) {
                                items(warehouses, key = { it.code }) { w ->
                                    Row(Modifier.fillMaxWidth().clickable { warehouse = w.code }.padding(8.dp)) {
                                        RadioButton(warehouse == w.code, onClick = { warehouse = w.code })
                                        Text("${w.code} · ${w.description}")
                                    }
                                }
                            }
                            OutlinedButton(enabled = !busy, onClick = { warehouse = ""; screen = "home"; status = "" }) { Text("Retroceder") }
                            Button(enabled = warehouse.isNotBlank() && !busy, onClick = {
                                try {
                                    val w = warehouses.first { it.code == warehouse }
                                    store.start(responsible, photoPath, w.code, w.description)
                                    refresh(); screen = "inventory"
                                    download(warehouse)
                                } catch (e: Exception) { status = "No se pudo iniciar: ${e.message}" }
                            }) { Text("Iniciar y descargar inventario actual") }
                        }
                        "inventory" -> {
                            val inv = active
                            if (inv != null) {
                                Text("Responsable: ${inv.responsible} · Almacén: ${inv.warehouse}")
                                Text("Inicio: ${date(inv.startedAt)}")
                                Text("Consulta SAP: ${date(inv.queryStartedAt)} — ${date(inv.queryFinishedAt)}")
                                Text("Artículos: ${rows.size} · Contados: ${rows.count { it.has("CountedQty") }} · Pendientes: ${rows.count { !it.has("CountedQty") }}")
                                if (busy && rows.isEmpty()) {
                                    OutlinedButton(onClick = {
                                        cancelDownload = true
                                        sapClient?.cancelRequests()
                                        screen = "home"
                                        status = "Descarga cancelada. El inventario permanece pendiente."
                                    }) { Text("Cancelar descarga y regresar") }
                                }
                                if (rows.isEmpty()) {
                                    Text("Aún no hay existencias guardadas.")
                                    Button(enabled = !busy, onClick = { loadWarehouses() }) { Text("Conectar SAP") }
                                }
                                if (selectedRow == null && selectedArticleCode == null) {
                                    OutlinedButton(onClick = {
                                        showArticleSearch = !showArticleSearch
                                        if (!showArticleSearch) articleSearch = ""
                                    }) { Text(if (showArticleSearch) "Cerrar búsqueda" else "Buscar artículo") }
                                    if (showArticleSearch) {
                                        OutlinedTextField(
                                            value = articleSearch,
                                            onValueChange = { articleSearch = it },
                                            label = { Text("Clave o parte de la clave (ej. M001)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    val filteredRows = if (articleSearch.isBlank()) rows else rows.filter {
                                        it.optString("ItemCode").contains(articleSearch.trim(), ignoreCase = true)
                                    }
                                    if (articleSearch.isNotBlank()) {
                                        Text("Coincidencias: ${filteredRows.size}")
                                        if (filteredRows.isEmpty()) Text("No se encontraron artículos con esa clave.")
                                    }
                                    val groupedRows = filteredRows.groupBy { it.optString("ItemCode") }.values.toList()
                                    LazyColumn(Modifier.weight(1f)) {
                                        items(groupedRows, key = { it.first().getString("ItemCode") }) { group ->
                                            val row = group.first()
                                            val sapTotal = group.sumOf { it.optDouble("InStock", 0.0) }
                                            val countedRows = group.filter { it.has("CountedQty") }
                                            val countedTotal = countedRows.sumOf { it.optDouble("CountedQty", 0.0) }
                                            Column(Modifier.fillMaxWidth().background(inventoryColor(sapTotal, countedTotal.takeIf { countedRows.size == group.size }) ?: Color.Transparent).clickable {
                                                selectedArticleCode = row.optString("ItemCode")
                                            }.padding(8.dp)) {
                                                Text("${row.optString("ItemCode")} · ${row.optString("ItemName")}")
                                                Text("SAP total: $sapTotal kg")
                                                Text(if (countedRows.size == group.size) "Contado total: $countedTotal kg" else "Pendiente de reconteo (${countedRows.size}/${group.size} lotes)")
                                                HorizontalDivider()
                                            }
                                        }
                                    }
                                    Button(enabled = rows.isNotEmpty() && !busy,
                                        onClick = {
                                            val pending = rows.count { !it.has("CountedQty") }
                                            if (pending > 0) {
                                                confirmIncompleteFinish = true
                                            } else {
                                                try {
                                                    store.finish(inv.id)
                                                    refresh(); screen = "home"; responsible = ""; photoPath = ""
                                                    status = "Inventario finalizado y guardado en historial. Envío de correo pendiente."
                                                } catch (e: Exception) { status = "No se pudo finalizar: ${e.message}" }
                                            }
                                        }) { Text("Finalizar inventario") }
                                    if (confirmIncompleteFinish) {
                                        val pending = rows.count { !it.has("CountedQty") }
                                        AlertDialog(
                                            onDismissRequest = { confirmIncompleteFinish = false },
                                            title = { Text("Inventario incompleto") },
                                            text = { Text("Aún faltan $pending artículos por contar. ¿Deseas finalizar el inventario de todas formas? Los artículos pendientes quedarán sin conteo y no podrás modificarlos después.") },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    try {
                                                        store.finish(inv.id, allowIncomplete = true)
                                                        confirmIncompleteFinish = false
                                                        refresh(); screen = "home"; responsible = ""; photoPath = ""
                                                        status = "Inventario incompleto finalizado y guardado en historial. Envío de correo pendiente."
                                                    } catch (e: Exception) {
                                                        confirmIncompleteFinish = false
                                                        status = "No se pudo finalizar: ${e.message}"
                                                    }
                                                }) { Text("Sí, finalizar") }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { confirmIncompleteFinish = false }) { Text("No, seguir contando") }
                                            }
                                        )
                                    }
                                    OutlinedButton(onClick = { screen = "home" }) { Text("Guardar y salir") }
                                } else if (selectedArticleCode != null && selectedRow == null) {
                                    val articleRows = rows.filter { it.optString("ItemCode") == selectedArticleCode }
                                    Text("Lotes de $selectedArticleCode", style = MaterialTheme.typography.titleLarge)
                                    LazyColumn(Modifier.weight(1f)) {
                                        items(articleRows, key = { it.getString("BatchNumber") }) { lot ->
                                        Column(Modifier.fillMaxWidth().background(inventoryColor(lot.optDouble("InStock"), lot.optDouble("CountedQty").takeIf { lot.has("CountedQty") }, lot.optDouble("InStock") == 0.0) ?: Color.Transparent).clickable {
                                            selectedRow = lot
                                            qty = if (lot.has("CountedQty")) lot.getDouble("CountedQty").toString() else ""
                                            pieces = if (lot.has("Pieces")) lot.getDouble("Pieces").toString() else ""
                                            recountHistory = store.recountHistory(inv.id, lot.getString("ItemCode"), lot.getString("BatchNumber"))
                                        }.padding(8.dp)) {
                                            Text("Lote: ${lot.optString("BatchNumber").ifBlank { "Sin lote" }}")
                                            Text("SAP: ${lot.optDouble("InStock")} kg")
                                            Text(if (lot.has("CountedQty")) "Contado: ${lot.optDouble("CountedQty")} kg · Piezas: ${lot.optDouble("Pieces")}" else "Recontar lote")
                                            HorizontalDivider()
                                        }
                                        }
                                    }
                                    Button(onClick = { addingLot = true }) { Text("Agregar lote encontrado") }
                                    if (addingLot) {
                                        AlertDialog(
                                            onDismissRequest = { addingLot = false },
                                            title = { Text("Agregar lote encontrado") },
                                            text = {
                                                Column {
                                                    OutlinedTextField(newBatch, { newBatch = it }, label = { Text("Número de lote") })
                                                    OutlinedTextField(qty, { qty = it }, label = { Text("Kilos contados") })
                                                    OutlinedTextField(pieces, { pieces = it }, label = { Text("Piezas contadas") })
                                                }
                                            },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    val q = qty.replace(",", ".").toDoubleOrNull()
                                                    val p = pieces.toDoubleOrNull()
                                                    if (newBatch.isNotBlank() && q != null && p != null && q >= 0 && p >= 0) {
                                                        val source = articleRows.first()
                                                        store.addManualLot(inv.id, source.getString("ItemCode"), source.optString("ItemName"), newBatch, q, p)
                                                        refresh(); newBatch = ""; qty = ""; pieces = ""; addingLot = false
                                                    }
                                                }) { Text("Guardar") }
                                            },
                                            dismissButton = { TextButton(onClick = { addingLot = false }) { Text("Cancelar") } }
                                        )
                                    }
                                    OutlinedButton(onClick = { selectedArticleCode = null }) { Text("Volver a artículos") }
                                } else {
                                    val row = selectedRow!!
                                    val alreadyCounted = row.has("CountedQty")
                                    Text("Recontar ${row.optString("ItemCode")}")
                                    if (alreadyCounted) {
                                        OutlinedTextField(qty, {}, label = { Text("Total acumulado (kg)") }, readOnly = true, enabled = false, singleLine = true)
                                        OutlinedTextField(pieces, {}, label = { Text("Piezas acumuladas") }, readOnly = true, enabled = false, singleLine = true)
                                        Text("Historial de conteos", style = MaterialTheme.typography.titleMedium)
                                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                                            items(recountHistory, key = { it.id }) { entry ->
                                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                    Text("${entry.quantity} kg - ${entry.pieces} PZ", Modifier.weight(1f))
                                                    Button(onClick = { confirmDeleteRecount = entry }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text("X") }
                                                }
                                                HorizontalDivider()
                                            }
                                        }
                                        Button(onClick = { qty = ""; pieces = ""; addingAdditional = true }) { Text("+") }
                                    } else {
                                        OutlinedTextField(qty, { if (it.isEmpty() || it.matches(Regex("""[0-9]*(?:[.,][0-9]*)?"""))) qty = it }, label = { Text("Cantidad (kg)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                                        OutlinedTextField(pieces, { if (it.isEmpty() || it.all(Char::isDigit)) pieces = it }, label = { Text("Piezas") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                                        Button(enabled = qty.replace(",", ".").toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true && pieces.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true,
                                            onClick = {
                                                try {
                                                    store.count(inv.id, row.getString("ItemCode"), row.getString("BatchNumber"), qty.replace(",", ".").toDouble(), pieces.toDouble())
                                                    selectedRow = null; refresh()
                                                } catch (e: Exception) { status = "Error al guardar: ${e.message}" }
                                            }) { Text("Contado") }
                                    }
                                    if (addingAdditional) {
                                        AlertDialog(onDismissRequest = { addingAdditional = false }, title = { Text("Sumar conteo") }, text = {
                                            Column { OutlinedTextField(qty, { if (it.isEmpty() || it.matches(Regex("""[0-9]*(?:[.,][0-9]*)?"""))) qty = it }, label = { Text("Kilos adicionales") }); OutlinedTextField(pieces, { if (it.isEmpty() || it.all(Char::isDigit)) pieces = it }, label = { Text("Piezas adicionales") }) }
                                        }, confirmButton = { TextButton(onClick = {
                                            val q = qty.replace(",", ".").toDoubleOrNull(); val p = pieces.toDoubleOrNull()
                                            if (q != null && p != null && q >= 0 && p >= 0) { store.addCount(inv.id, row.getString("ItemCode"), row.getString("BatchNumber"), q, p); addingAdditional = false; selectedRow = null; qty = ""; pieces = ""; refresh() }
                                        }) { Text("Guardar") } }, dismissButton = { TextButton(onClick = { addingAdditional = false }) { Text("Cancelar") } })
                                    }
                                    if (confirmDeleteRecount != null) {
                                        val entry = confirmDeleteRecount!!
                                        AlertDialog(onDismissRequest = { confirmDeleteRecount = null }, title = { Text("Eliminar conteo") }, text = { Text("¿Está seguro de eliminar ${entry.quantity} kg - ${entry.pieces} PZ?") }, confirmButton = { TextButton(onClick = { store.deleteRecount(inv.id, row.getString("ItemCode"), row.getString("BatchNumber"), entry.id); confirmDeleteRecount = null; selectedRow = null; refresh() }) { Text("Sí, eliminar") } }, dismissButton = { TextButton(onClick = { confirmDeleteRecount = null }) { Text("Cancelar") } })
                                    }
                                    OutlinedButton(onClick = { selectedRow = null }) { Text("Cancelar") }
                                }
                            }
                        }
                        "history" -> {
                            Text("Inventarios anteriores · Solo consulta", style = MaterialTheme.typography.titleLarge)
                            LazyColumn(Modifier.weight(1f)) {
                                items(history, key = { it.id }) { inv ->
                                    Column(Modifier.fillMaxWidth().clickable { selectedHistory = inv; screen = "detail" }.padding(10.dp)) {
                                        Text("${date(inv.finishedAt)} · ${inv.responsible}")
                                        Text("${inv.warehouse} · ${inv.warehouseName}")
                                        Button(enabled = !busy && msalApp != null, onClick = { sendHistoricalInventory(inv) }) {
                                            Text("Enviar correo a Francisco")
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                            OutlinedButton(onClick = { screen = "home" }) { Text("Volver") }
                        }
                        "detail" -> {
                            selectedHistory?.let { inv ->
                                Text("Resumen · Solo lectura", style = MaterialTheme.typography.titleLarge)
                                Text("Responsable: ${inv.responsible}")
                                val photo = remember(inv.photoPath) { if (File(inv.photoPath).exists()) BitmapFactory.decodeFile(inv.photoPath)?.asImageBitmap() else null }
                                if (photo != null) Image(bitmap = photo, contentDescription = "Fotografía del responsable", modifier = Modifier.size(120.dp))
                                else Text("Fotografía no disponible")
                                Text("Almacén: ${inv.warehouse} · ${inv.warehouseName}")
                                Text("Inicio: ${date(inv.startedAt)}")
                                Text("Fin: ${date(inv.finishedAt)}")
                                val saved = remember(inv.id) { store.rows(inv.id) }
                                Text("Artículos: ${saved.size} · Diferencias: ${saved.count { it.has("CountedQty") && it.optDouble("CountedQty") != it.optDouble("InStock") }}")
                                LazyColumn(Modifier.weight(1f)) {
                                    items(saved) { row ->
                                        Text("${row.optString("ItemCode")} · SAP ${row.optDouble("InStock")} · Conteo ${if (row.has("CountedQty")) row.optDouble("CountedQty").toString() else "Sin contar"}")
                                        HorizontalDivider()
                                    }
                                }
                            }
                            OutlinedButton(onClick = { screen = "history" }) { Text("Volver al historial") }
                        }
                    }
                    if (screen == "home") {
                        Spacer(Modifier.weight(1f, fill = false))
                        Text("Versión 0.4", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    private fun htmlEscape(value: String): String = value.replace("&", "&amp;")
        .replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun inventoryEmailHtml(inv: InventoryHeader, saved: List<JSONObject>): String {
        val counted = saved.count { it.has("CountedQty") }
        val pending = saved.size - counted
        val differences = saved.count {
            it.has("CountedQty") && it.optDouble("CountedQty") != it.optDouble("InStock")
        }
        val photo = if (File(inv.photoPath).isFile)
            "<p><img src=\"cid:responsable-itablet\" alt=\"Fotografía del responsable\" width=\"180\" /></p>"
            else "<p>Fotografía no disponible</p>"
        return """
            <html><body style="font-family:Arial,sans-serif;color:#222">
            <h2>ITablet · AlimentosEFA</h2>
            <h3>Resumen de inventario · Solo lectura</h3>
            <p><strong>Responsable:</strong> ${htmlEscape(inv.responsible)}</p>
            $photo
            <p><strong>Almacén:</strong> ${htmlEscape(inv.warehouse)} · ${htmlEscape(inv.warehouseName)}</p>
            <p><strong>Inicio:</strong> ${date(inv.startedAt)}</p>
            <p><strong>Consulta SAP:</strong> ${date(inv.queryStartedAt)} — ${date(inv.queryFinishedAt)}</p>
            <p><strong>Finalización:</strong> ${date(inv.finishedAt)}</p>
            <p><strong>Artículos:</strong> ${saved.size} · <strong>Contados:</strong> $counted ·
            <strong>Sin contar:</strong> $pending · <strong>Diferencias:</strong> $differences</p>
            <p>Se adjunta el detalle de artículos y cantidades en formato Excel.</p>
            </body></html>
        """.trimIndent()
    }

    private fun sendHistoricalInventory(inv: InventoryHeader) {
        if (busy) return
        val app = msalApp ?: run { status = "Microsoft 365 aún no está listo"; return }
        busy = true
        status = "Autenticando Microsoft 365 para enviar inventario ${inv.id}..."
        app.acquireToken(this, arrayOf(EntraConfig.MAIL_SEND_SCOPE, "User.Read"),
            object : AuthenticationCallback {
                override fun onSuccess(result: IAuthenticationResult) {
                    status = "Preparando Excel y enviando correo..."
                    Thread {
                        try {
                            val saved = store.rows(inv.id)
                            val xlsx = InventoryExcel.generate(inv, saved)
                            GraphMailSender().sendXlsx(
                                result.accessToken,
                                "francisco.alvirde@alimentosefa.com.mx",
                                "ITablet · Inventario ${inv.warehouse} · ${date(inv.finishedAt)}",
                                "ITablet_Inventario_${inv.id}.xlsx",
                                xlsx,
                                inventoryEmailHtml(inv, saved),
                                File(inv.photoPath).takeIf { it.isFile }?.readBytes()
                            )
                            runOnUiThread { status = "Microsoft Graph aceptó el envío del inventario ${inv.id} a francisco.alvirde@alimentosefa.com.mx." }
                        } catch (e: Exception) {
                            runOnUiThread { status = "No se pudo enviar el inventario: ${e.message?.take(180)}" }
                        } finally { runOnUiThread { busy = false } }
                    }.start()
                }
                override fun onError(exception: MsalException) {
                    busy = false
                    status = "Error de autenticación Microsoft 365: ${exception.errorCode}"
                }
                override fun onCancel() {
                    busy = false
                    status = "Envío de correo cancelado"
                }
            })
    }

    private fun loadWarehouses() {
        if (busy) return
        val saved = credentials.sap()
        if (saved == null) { screen = "setup"; status = "Configura el acceso SAP"; return }
        val apiSaved = credentials.api()
        busy = true
        status = if (apiSaved != null) "Consultando almacenes ITablet..." else "Consultando almacenes SAP..."
        Thread {
            try {
                val client = if (apiSaved == null) SapServiceLayerClient(context = applicationContext,
                    allowPinnedExpiredCertificate = saved.pinnedDebugCertificate) else null
                val array = if (apiSaved != null) {
                    val api = ITabletApiClient(
                        apiSaved.baseUrl,
                        apiSaved.apiKey,
                        allowPinnedDebugCertificate = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                    )
                    apiClient = api
                    api.warehouses(saved.database)
                } else {
                    client!!.login(saved.database, saved.user, saved.password)
                    JSONObject(client.getWarehouses()).getJSONArray("value")
                }
                val loaded = (0 until array.length()).map {
                    val w = array.getJSONObject(it)
                    SapWarehouse(w.optString("WarehouseCode", w.optString("code")), w.optString("WarehouseName", w.optString("name")))
                }
                sapClient = client
                runOnUiThread {
                    warehouses = loaded
                    screen = if (active != null) "inventory" else "warehouse"
                    status = "Almacenes disponibles: ${loaded.size}"
                    if (active != null && rows.isEmpty()) download(active!!.warehouse)
                }
            } catch (e: Exception) {
                runOnUiThread { status = "Error SAP: ${e.message?.take(160)}" }
            } finally { runOnUiThread { busy = false } }
        }.start()
    }

    private fun signInMicrosoft() {
        val app = msalApp ?: return
        app.acquireToken(this, arrayOf(EntraConfig.MAIL_SEND_SCOPE, "User.Read"),
            object : AuthenticationCallback {
                override fun onSuccess(result: IAuthenticationResult) { msalStatus = "Microsoft 365: ${result.account.username}"; credentials.microsoftConfigured = true; microsoftConfigured = true }
                override fun onError(exception: MsalException) { msalStatus = "Microsoft 365: ${exception.errorCode}" }
                override fun onCancel() { msalStatus = "Autenticación cancelada" }
            })
    }
    private fun loginSap(database: String, user: String, password: String, pinned: Boolean, onSuccess: () -> Unit) {
        if (busy) return
        busy = true
        Thread {
            try {
                val client = SapServiceLayerClient(context = applicationContext, allowPinnedExpiredCertificate = pinned)
                client.login(database, user, password)
                val array = JSONObject(client.getWarehouses()).getJSONArray("value")
                val loaded = (0 until array.length()).map {
                    val w = array.getJSONObject(it)
                    SapWarehouse(w.getString("WarehouseCode"), w.optString("WarehouseName"))
                }
                sapClient = client
                runOnUiThread {
                    warehouses = loaded
                    sapStatus = "Conectado: ${loaded.size} almacenes"
                    onSuccess()
                }
            } catch (e: Exception) {
                runOnUiThread { sapStatus = "Error SAP: ${e.message?.take(160)}" }
            } finally { runOnUiThread { busy = false } }
        }.start()
    }
    private fun download(warehouse: String) {
        val saved = credentials.sap() ?: run { status = "Configura la base SAP"; return }
        val api = apiClient
        val client = sapClient
        if (api == null && client == null) { status = "Conecta la API o SAP para descargar"; return }
        val id = active?.id ?: return
        busy = true
        cancelDownload = false
        val started = System.currentTimeMillis()
        status = if (api != null) "Consultando existencias actuales en API..." else "Consultando existencias actuales SAP..."
        Thread {
            try {
                val items = if (api != null) {
                    val values = api.stock(saved.database, warehouse)
                    (0 until values.length()).map { i ->
                        val row = values.getJSONObject(i)
                        JSONObject().put("ItemCode", row.optString("itemCode"))
                            .put("ItemName", row.optString("itemName"))
                            .put("WarehouseCode", row.optString("warehouseCode"))
                            .put("BatchNumber", row.optString("batchNumber"))
                            .put("InStock", row.optDouble("inStock", 0.0))
                    }
                } else {
                    client!!.downloadWarehouseStock(warehouse) { n ->
                        runOnUiThread { status = "Artículos PT con existencia: $n" }
                    }.map { JSONObject(it.toString()).put("BatchNumber", "") }
                }
                if (cancelDownload) throw InterruptedException("Descarga cancelada")
                store.saveSnapshot(id, items, started, System.currentTimeMillis())
                runOnUiThread { refresh(); if (!cancelDownload) status = "Existencias y lotes guardados localmente: ${items.size} registros" }
            } catch (e: Exception) {
                runOnUiThread { status = if (cancelDownload) "Descarga cancelada; inventario pendiente." else "Error de consulta: ${e.message?.take(160)}. Inventario pendiente; reintentar conexión." }
            } finally {
                try { client?.logout() } catch (_: Exception) {}
                sapClient = null
                runOnUiThread { busy = false }
            }
        }.start()
    }
}
