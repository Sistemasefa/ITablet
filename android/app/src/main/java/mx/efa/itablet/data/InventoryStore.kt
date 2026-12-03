package mx.efa.itablet.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

data class InventoryHeader(
    val id: Long, val responsible: String, val photoPath: String,
    val warehouse: String, val warehouseName: String,
    val startedAt: Long, val updatedAt: Long, val finishedAt: Long?,
    val status: String, val queryStartedAt: Long?, val queryFinishedAt: Long?
)

data class RecountEntry(val id: Long, val quantity: Double, val pieces: Double, val createdAt: Long)

class InventoryStore(context: Context) : SQLiteOpenHelper(context, "itablet_inventory.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE inventories(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            responsible TEXT NOT NULL, photo_path TEXT NOT NULL,
            warehouse TEXT NOT NULL, warehouse_name TEXT NOT NULL,
            started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
            finished_at INTEGER, status TEXT NOT NULL,
            query_started_at INTEGER, query_finished_at INTEGER)""")
        db.execSQL("""CREATE TABLE stock(
            inventory_id INTEGER NOT NULL, item_code TEXT NOT NULL,
            item_name TEXT NOT NULL, batch TEXT NOT NULL, sap_qty REAL NOT NULL,
            counted_qty REAL, pieces REAL, counted_at INTEGER,
            PRIMARY KEY(inventory_id,item_code,batch),
            FOREIGN KEY(inventory_id) REFERENCES inventories(id))""")
        db.execSQL("""CREATE TABLE recount_history(
            id INTEGER PRIMARY KEY AUTOINCREMENT, inventory_id INTEGER NOT NULL,
            item_code TEXT NOT NULL, batch TEXT NOT NULL, quantity REAL NOT NULL,
            pieces REAL NOT NULL, created_at INTEGER NOT NULL,
            FOREIGN KEY(inventory_id) REFERENCES inventories(id))""")
        db.execSQL("CREATE UNIQUE INDEX one_active_inventory ON inventories(status) WHERE status='ACTIVE'")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("""CREATE TABLE IF NOT EXISTS recount_history(
            id INTEGER PRIMARY KEY AUTOINCREMENT, inventory_id INTEGER NOT NULL,
            item_code TEXT NOT NULL, batch TEXT NOT NULL, quantity REAL NOT NULL,
            pieces REAL NOT NULL, created_at INTEGER NOT NULL)""")
    }
    private fun header(c: android.database.Cursor): InventoryHeader = InventoryHeader(
        c.getLong(c.getColumnIndexOrThrow("id")),
        c.getString(c.getColumnIndexOrThrow("responsible")),
        c.getString(c.getColumnIndexOrThrow("photo_path")),
        c.getString(c.getColumnIndexOrThrow("warehouse")),
        c.getString(c.getColumnIndexOrThrow("warehouse_name")),
        c.getLong(c.getColumnIndexOrThrow("started_at")),
        c.getLong(c.getColumnIndexOrThrow("updated_at")),
        if (c.isNull(c.getColumnIndexOrThrow("finished_at"))) null else c.getLong(c.getColumnIndexOrThrow("finished_at")),
        c.getString(c.getColumnIndexOrThrow("status")),
        if (c.isNull(c.getColumnIndexOrThrow("query_started_at"))) null else c.getLong(c.getColumnIndexOrThrow("query_started_at")),
        if (c.isNull(c.getColumnIndexOrThrow("query_finished_at"))) null else c.getLong(c.getColumnIndexOrThrow("query_finished_at"))
    )
    fun active(): InventoryHeader? = readableDatabase.rawQuery(
        "SELECT * FROM inventories WHERE status='ACTIVE' LIMIT 1", null
    ).use { if (it.moveToFirst()) header(it) else null }

    fun history(): List<InventoryHeader> = readableDatabase.rawQuery(
        "SELECT * FROM inventories WHERE status='FINISHED' ORDER BY finished_at DESC", null
    ).use { c -> buildList { while (c.moveToNext()) add(header(c)) } }

    fun start(responsible: String, photoPath: String, warehouse: String, warehouseName: String): Long {
        require(responsible.isNotBlank() && photoPath.isNotBlank() && warehouse.isNotBlank())
        val db = writableDatabase
        db.beginTransaction()
        try {
            check(active() == null) { "Ya existe un inventario activo" }
            val now = System.currentTimeMillis()
            val values = android.content.ContentValues().apply {
                put("responsible", responsible.trim()); put("photo_path", photoPath)
                put("warehouse", warehouse); put("warehouse_name", warehouseName)
                put("started_at", now); put("updated_at", now); put("status", "ACTIVE")
            }
            val id = db.insertOrThrow("inventories", null, values)
            db.setTransactionSuccessful()
            return id
        } finally { db.endTransaction() }
    }
    fun saveSnapshot(id: Long, rows: List<JSONObject>, startedAt: Long, finishedAt: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            check(active()?.id == id) { "Inventario no activo" }
            db.delete("stock", "inventory_id=? AND counted_at IS NULL", arrayOf(id.toString()))
            rows.forEach { row ->
                val values = android.content.ContentValues().apply {
                    put("inventory_id", id); put("item_code", row.getString("ItemCode"))
                    put("item_name", row.optString("ItemName"))
                    put("batch", row.getString("BatchNumber"))
                    put("sap_qty", row.getDouble("InStock"))
                }
                db.insertWithOnConflict("stock", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.execSQL("UPDATE inventories SET query_started_at=?,query_finished_at=?,updated_at=? WHERE id=?",
                arrayOf(startedAt, finishedAt, finishedAt, id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun count(id: Long, itemCode: String, batch: String, quantity: Double, pieces: Double) {
        require(quantity.isFinite() && pieces.isFinite() && quantity >= 0 && pieces >= 0)
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            check(active()?.id == id) { "Inventario no activo" }
            val existing = db.rawQuery("SELECT counted_qty FROM stock WHERE inventory_id=? AND item_code=? AND batch=?", arrayOf(id.toString(), itemCode, batch)).use { c ->
                c.moveToFirst() && !c.isNull(0)
            }
            check(!existing) { "Este lote ya tiene un reconteo; use una suma adicional" }
            val values = android.content.ContentValues().apply {
                put("counted_qty", quantity); put("pieces", pieces); put("counted_at", now)
            }
            check(db.update("stock", values, "inventory_id=? AND item_code=? AND batch=?",
                arrayOf(id.toString(), itemCode, batch)) == 1) { "Lote no encontrado" }
            db.execSQL("INSERT INTO recount_history(inventory_id,item_code,batch,quantity,pieces,created_at) VALUES(?,?,?,?,?,?)",
                arrayOf(id, itemCode, batch, quantity, pieces, now))
            db.execSQL("UPDATE inventories SET updated_at=? WHERE id=?", arrayOf(now,id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun recountHistory(id: Long, itemCode: String, batch: String): List<RecountEntry> = readableDatabase.rawQuery(
        "SELECT id,quantity,pieces,created_at FROM recount_history WHERE inventory_id=? AND item_code=? AND batch=? ORDER BY id",
        arrayOf(id.toString(), itemCode, batch)
    ).use { c -> buildList { while (c.moveToNext()) add(RecountEntry(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getLong(3))) } }

    fun addCount(id: Long, itemCode: String, batch: String, quantity: Double, pieces: Double) {
        require(quantity.isFinite() && pieces.isFinite() && quantity >= 0 && pieces >= 0)
        val now = System.currentTimeMillis(); val db = writableDatabase
        db.beginTransaction()
        try {
            check(active()?.id == id) { "Inventario no activo" }
            db.execSQL("UPDATE stock SET counted_qty=COALESCE(counted_qty,0)+?, pieces=COALESCE(pieces,0)+?, counted_at=? WHERE inventory_id=? AND item_code=? AND batch=?",
                arrayOf(quantity, pieces, now, id, itemCode, batch))
            db.execSQL("INSERT INTO recount_history(inventory_id,item_code,batch,quantity,pieces,created_at) VALUES(?,?,?,?,?,?)", arrayOf(id,itemCode,batch,quantity,pieces,now))
            db.execSQL("UPDATE inventories SET updated_at=? WHERE id=?", arrayOf(now,id)); db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun deleteRecount(id: Long, itemCode: String, batch: String, recountId: Long) {
        val db = writableDatabase; db.beginTransaction()
        try {
            val values = db.rawQuery("SELECT quantity,pieces FROM recount_history WHERE id=? AND inventory_id=? AND item_code=? AND batch=?", arrayOf(recountId.toString(),id.toString(),itemCode,batch)).use { c ->
                check(c.moveToFirst()) { "Conteo no encontrado" }; c.getDouble(0) to c.getDouble(1)
            }
            db.delete("recount_history", "id=?", arrayOf(recountId.toString()))
            val remaining = db.rawQuery("SELECT COUNT(*) FROM recount_history WHERE inventory_id=? AND item_code=? AND batch=?", arrayOf(id.toString(),itemCode,batch)).use { c -> c.moveToFirst(); c.getInt(0) }
            if (remaining == 0) {
                db.execSQL("UPDATE stock SET counted_qty=NULL, pieces=NULL, counted_at=NULL WHERE inventory_id=? AND item_code=? AND batch=?", arrayOf(id,itemCode,batch))
            } else {
                db.execSQL("UPDATE stock SET counted_qty=COALESCE(counted_qty,0)-?, pieces=COALESCE(pieces,0)-?, counted_at=? WHERE inventory_id=? AND item_code=? AND batch=?", arrayOf(values.first,values.second,System.currentTimeMillis(),id,itemCode,batch))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun addManualLot(id: Long, itemCode: String, itemName: String, batch: String, quantity: Double, pieces: Double) {
        require(batch.isNotBlank() && quantity >= 0 && pieces >= 0)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = android.content.ContentValues().apply {
                put("inventory_id", id); put("item_code", itemCode); put("item_name", itemName)
                put("batch", batch.trim()); put("sap_qty", 0.0); put("counted_qty", quantity)
                put("pieces", pieces); put("counted_at", System.currentTimeMillis())
            }
            db.insertOrThrow("stock", null, values)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun rows(id: Long): List<JSONObject> = readableDatabase.rawQuery(
        "SELECT * FROM stock WHERE inventory_id=? ORDER BY item_code,batch", arrayOf(id.toString())
    ).use { c -> buildList {
        while (c.moveToNext()) add(JSONObject().apply {
            put("ItemCode", c.getString(c.getColumnIndexOrThrow("item_code")))
            put("ItemName", c.getString(c.getColumnIndexOrThrow("item_name")))
            put("BatchNumber", c.getString(c.getColumnIndexOrThrow("batch")))
            put("InStock", c.getDouble(c.getColumnIndexOrThrow("sap_qty")))
            val q = c.getColumnIndexOrThrow("counted_qty")
            val p = c.getColumnIndexOrThrow("pieces")
            if (!c.isNull(q)) put("CountedQty", c.getDouble(q))
            if (!c.isNull(p)) put("Pieces", c.getDouble(p))
        })
    } }
    fun finish(id: Long, allowIncomplete: Boolean = false) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            check(active()?.id == id) { "Inventario no activo" }
            check(rows(id).isNotEmpty()) { "No hay existencias descargadas" }
            val pending = db.rawQuery("SELECT COUNT(*) FROM stock WHERE inventory_id=? AND counted_at IS NULL", arrayOf(id.toString()))
                .use { it.moveToFirst(); it.getInt(0) }
            check(allowIncomplete || pending == 0) { "Faltan $pending artículos por contar" }
            val now = System.currentTimeMillis()
            db.execSQL("UPDATE inventories SET status='FINISHED',finished_at=?,updated_at=? WHERE id=?",
                arrayOf(now,now,id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
