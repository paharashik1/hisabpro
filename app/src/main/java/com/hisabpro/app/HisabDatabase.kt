package com.hisabpro.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Product(val id: Long, val name: String, val sku: String, val cost: Double, val price: Double, val stock: Double, val lowStock: Double, val category: String = "", val mrp: Double = 0.0)
data class ProductMovement(val date: String, val type: String, val party: String, val quantity: Double, val rate: Double)
data class Party(val id: Long, val name: String, val phone: String, val kind: String)
data class LedgerEntry(val id: Long, val type: String, val party: String, val amount: Double, val paid: Double, val date: String, val note: String, val product: String = "", val quantity: Double = 0.0, val rate: Double = 0.0, val itemsSummary: String = "")
data class InvoiceLine(val productId: Long, val productName: String, val quantity: Double, val rate: Double)

class HisabDatabase(context: Context) : SQLiteOpenHelper(context, "hisabpro.db", null, 6) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, sku TEXT NOT NULL DEFAULT '', cost REAL NOT NULL, price REAL NOT NULL, stock REAL NOT NULL, low_stock REAL NOT NULL DEFAULT 0, category TEXT NOT NULL DEFAULT '', mrp REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE parties(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, phone TEXT NOT NULL DEFAULT '', kind TEXT NOT NULL)")
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, party TEXT NOT NULL DEFAULT '', amount REAL NOT NULL, paid REAL NOT NULL, date TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', product TEXT NOT NULL DEFAULT '', quantity REAL NOT NULL DEFAULT 0, rate REAL NOT NULL DEFAULT 0, product_id INTEGER, is_deleted INTEGER NOT NULL DEFAULT 0, deleted_at TEXT)")
        db.execSQL("CREATE TABLE entry_items(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, product_id INTEGER, product_name TEXT NOT NULL, quantity REAL NOT NULL, rate REAL NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN product TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE entries ADD COLUMN quantity REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE entries ADD COLUMN rate REAL NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE entries ADD COLUMN product_id INTEGER")
        }
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE entry_items(id INTEGER PRIMARY KEY AUTOINCREMENT, entry_id INTEGER NOT NULL, product_id INTEGER, product_name TEXT NOT NULL, quantity REAL NOT NULL, rate REAL NOT NULL)")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE products ADD COLUMN category TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE products ADD COLUMN mrp REAL NOT NULL DEFAULT 0")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE entries ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE entries ADD COLUMN deleted_at TEXT")
        }
    }

    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

    fun getProducts(): List<Product> {
        val list = mutableListOf<Product>()
        readableDatabase.rawQuery("SELECT id,name,sku,cost,price,stock,low_stock,category,mrp FROM products ORDER BY name", null).use { c ->
            while (c.moveToNext()) list.add(Product(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), c.getString(7), c.getDouble(8)))
        }
        return list
    }

    fun getParties(): List<Party> {
        val list = mutableListOf<Party>()
        readableDatabase.rawQuery("SELECT id,name,phone,kind FROM parties ORDER BY name", null).use { c ->
            while (c.moveToNext()) list.add(Party(c.getLong(0), c.getString(1), c.getString(2), c.getString(3)))
        }
        return list
    }

    fun getEntries(): List<LedgerEntry> {
        val list = mutableListOf<LedgerEntry>()
        readableDatabase.rawQuery("SELECT id,type,party,amount,paid,date,note,product,quantity,rate,COALESCE((SELECT GROUP_CONCAT(product_name || ' x' || quantity || ' @ ' || rate, ' | ') FROM entry_items WHERE entry_id=entries.id), '') FROM entries WHERE is_deleted=0 ORDER BY id DESC LIMIT 500", null).use { c ->
            while (c.moveToNext()) list.add(LedgerEntry(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getString(5), c.getString(6), c.getString(7), c.getDouble(8), c.getDouble(9), c.getString(10)))
        }
        return list
    }

    fun addProduct(name: String, sku: String, category: String, cost: Double, price: Double, mrp: Double, stock: Double, lowStock: Double) {
        require(name.isNotBlank() && cost >= 0 && price >= 0 && mrp >= 0 && stock >= 0 && lowStock >= 0)
        val values = ContentValues().apply {
            put("name", name.trim()); put("sku", sku.trim()); put("category", category.trim())
            put("cost", cost); put("price", price); put("mrp", mrp); put("stock", stock); put("low_stock", lowStock)
        }
        writableDatabase.insertOrThrow("products", null, values)
    }

    fun updateProduct(productId: Long, name: String, sku: String, category: String, cost: Double, price: Double, mrp: Double, lowStock: Double) {
        require(name.isNotBlank() && cost >= 0 && price >= 0 && mrp >= 0 && lowStock >= 0)
        val values = ContentValues().apply {
            put("name", name.trim()); put("sku", sku.trim()); put("category", category.trim())
            put("cost", cost); put("price", price); put("mrp", mrp); put("low_stock", lowStock)
        }
        require(writableDatabase.update("products", values, "id=?", arrayOf(productId.toString())) == 1) { "Product nahi mila." }
    }

    fun productMovements(productId: Long, partyQuery: String = ""): List<ProductMovement> {
        val result = mutableListOf<ProductMovement>()
        val pattern = "%${partyQuery.trim()}%"
        readableDatabase.rawQuery(
            """SELECT date,type,party,quantity,rate FROM (
                 SELECT e.date AS date,e.type AS type,e.party AS party,ii.quantity AS quantity,ii.rate AS rate,e.id AS sort_id
                 FROM entry_items ii JOIN entries e ON e.id=ii.entry_id
                 WHERE ii.product_id=? AND e.is_deleted=0 AND e.type IN ('SALE','PURCHASE','SALE_RETURN','PURCHASE_RETURN')
                 UNION ALL
                 SELECT e.date,e.type,e.party,e.quantity,e.rate,e.id
                 FROM entries e WHERE e.product_id=? AND e.is_deleted=0 AND e.type IN ('SALE','PURCHASE','SALE_RETURN','PURCHASE_RETURN')
               ) WHERE party LIKE ? ORDER BY sort_id DESC LIMIT 100""",
            arrayOf(productId.toString(), productId.toString(), pattern)
        ).use { c ->
            while (c.moveToNext()) result.add(ProductMovement(c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4)))
        }
        return result
    }

    fun addParty(name: String, phone: String, kind: String) {
        require(name.isNotBlank())
        val values = ContentValues().apply { put("name", name.trim()); put("phone", phone.trim()); put("kind", kind) }
        writableDatabase.insertOrThrow("parties", null, values)
    }

    fun saveTransaction(type: String, party: String, productId: Long?, productName: String, quantity: Double, rate: Double, paid: Double, note: String) {
        require(type in listOf("SALE", "PURCHASE", "SALE_RETURN", "PURCHASE_RETURN", "PAYMENT_IN", "PAYMENT_OUT"))
        require(quantity > 0 && rate >= 0 && paid >= 0)
        val amount = quantity * rate
        require(paid <= amount) { "Paid amount cannot be greater than the transaction total." }
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (productId != null && quantity > 0) {
                val delta = when (type) {
                    "SALE", "PURCHASE_RETURN" -> -quantity
                    "PURCHASE", "SALE_RETURN" -> quantity
                    else -> 0.0
                }
                if (delta < 0) {
                    db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(productId.toString())).use { c ->
                        if (!c.moveToFirst() || c.getDouble(0) + delta < 0) throw IllegalArgumentException("Stock is not enough for this transaction.")
                    }
                }
                if (delta != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, productId))
            }
            val values = ContentValues().apply {
                put("type", type); put("party", party.trim()); put("amount", amount); put("paid", paid)
                put("date", now()); put("note", note.trim()); put("product", productName); put("quantity", quantity); put("rate", rate)
                if (productId != null) put("product_id", productId)
            }
            db.insertOrThrow("entries", null, values)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun saveMultiTransaction(type: String, party: String, lines: List<InvoiceLine>, paid: Double, note: String) {
        require(type in listOf("SALE", "PURCHASE", "SALE_RETURN", "PURCHASE_RETURN"))
        require(lines.isNotEmpty()) { "Invoice mein kam se kam ek item add karein." }
        require(lines.all { it.quantity > 0 && it.rate >= 0 })
        val amount = lines.sumOf { it.quantity * it.rate }
        require(paid >= 0 && paid <= amount) { "Paid amount total se zyada nahi ho sakta." }
        val db = writableDatabase
        db.beginTransaction()
        try {
            lines.groupBy { it.productId }.forEach { (productId, productLines) ->
                val totalQuantity = productLines.sumOf { it.quantity }
                val delta = when (type) {
                    "SALE", "PURCHASE_RETURN" -> -totalQuantity
                    "PURCHASE", "SALE_RETURN" -> totalQuantity
                    else -> 0.0
                }
                if (delta < 0) {
                    db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(productId.toString())).use { c ->
                        if (!c.moveToFirst() || c.getDouble(0) + delta < 0) throw IllegalArgumentException("Stock is not enough for " + productLines.first().productName + ".")
                    }
                }
            }
            val values = ContentValues().apply {
                put("type", type); put("party", party.trim()); put("amount", amount); put("paid", paid)
                put("date", now()); put("note", note.trim()); put("product", ""); put("quantity", 0); put("rate", 0)
            }
            val entryId = db.insertOrThrow("entries", null, values)
            lines.forEach { line ->
                val delta = when (type) {
                    "SALE", "PURCHASE_RETURN" -> -line.quantity
                    "PURCHASE", "SALE_RETURN" -> line.quantity
                    else -> 0.0
                }
                if (delta != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, line.productId))
                val itemValues = ContentValues().apply {
                    put("entry_id", entryId); put("product_id", line.productId); put("product_name", line.productName)
                    put("quantity", line.quantity); put("rate", line.rate)
                }
                db.insertOrThrow("entry_items", null, itemValues)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun addPayment(type: String, party: String, amount: Double, note: String) {
        require(type == "PAYMENT_IN" || type == "PAYMENT_OUT")
        require(amount > 0)
        val values = ContentValues().apply {
            put("type", type); put("party", party.trim()); put("amount", amount); put("paid", amount)
            put("date", now()); put("note", note.trim())
        }
        writableDatabase.insertOrThrow("entries", null, values)
    }

    private fun getProductName(db: SQLiteDatabase, productId: Long): String {
        db.rawQuery("SELECT name FROM products WHERE id=?", arrayOf(productId.toString())).use { c ->
            return if (c.moveToFirst()) c.getString(0) else ""
        }
    }

    fun adjustStock(productId: Long, delta: Double, note: String) {
        require(delta != 0.0)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(productId.toString())).use { c ->
                if (!c.moveToFirst() || c.getDouble(0) + delta < 0) throw IllegalArgumentException("Stock cannot be negative.")
            }
            db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, productId))
            val values = ContentValues().apply {
                put("type", "ADJUSTMENT"); put("party", ""); put("amount", 0); put("paid", 0)
                put("date", now()); put("note", note); put("product", getProductName(db, productId))
                put("quantity", delta); put("rate", 0); put("product_id", productId)
            }
            db.insertOrThrow("entries", null, values)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun dashboard(): Map<String, Double> {
        val result = mutableMapOf("sales" to 0.0, "purchases" to 0.0, "receivable" to 0.0, "payable" to 0.0)
        readableDatabase.rawQuery("SELECT type, SUM(amount), SUM(paid) FROM entries WHERE is_deleted=0 GROUP BY type", null).use { c ->
            while (c.moveToNext()) {
                val type = c.getString(0); val amount = c.getDouble(1); val paid = c.getDouble(2)
                when (type) {
                    "SALE" -> { result["sales"] = (result["sales"] ?: 0.0) + amount; result["receivable"] = (result["receivable"] ?: 0.0) + amount - paid }
                    "SALE_RETURN" -> result["receivable"] = (result["receivable"] ?: 0.0) - amount
                    "PAYMENT_IN" -> result["receivable"] = (result["receivable"] ?: 0.0) - amount
                    "PURCHASE" -> { result["purchases"] = (result["purchases"] ?: 0.0) + amount; result["payable"] = (result["payable"] ?: 0.0) + amount - paid }
                    "PURCHASE_RETURN" -> result["payable"] = (result["payable"] ?: 0.0) - amount
                    "PAYMENT_OUT" -> result["payable"] = (result["payable"] ?: 0.0) - amount
                }
            }
        }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        readableDatabase.rawQuery("SELECT type,COALESCE(SUM(amount),0) FROM entries WHERE is_deleted=0 AND substr(date,1,10)=? GROUP BY type", arrayOf(today)).use { c ->
            while (c.moveToNext()) when (c.getString(0)) {
                "SALE" -> result["todaySales"] = c.getDouble(1)
                "PURCHASE" -> result["todayPurchases"] = c.getDouble(1)
            }
        }
        return result
    }

    fun exportCsv(): String {
        val output = StringBuilder("Date,Type,Party,Amount,Paid,Note,Product,Quantity,Rate\n")
        readableDatabase.rawQuery("SELECT date,type,party,amount,paid,note,COALESCE((SELECT GROUP_CONCAT(product_name || ' x' || quantity || ' @ ' || rate, ' | ') FROM entry_items WHERE entry_id=entries.id), product),quantity,rate FROM entries ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                val fields = (0..8).map { index -> c.getString(index) ?: "" }
                output.append(fields.joinToString(",") { field ->
                    "\"" + field.replace("\"", "\"\"") + "\""
                }).append("\n")
            }
        }
        return output.toString()
    }

    fun backupJson(): String {
        val root = org.json.JSONObject()
        val productArray = org.json.JSONArray()
        readableDatabase.rawQuery("SELECT name,sku,cost,price,stock,low_stock,category,mrp FROM products ORDER BY id", null).use { c ->
            while (c.moveToNext()) productArray.put(org.json.JSONObject()
                .put("name", c.getString(0)).put("sku", c.getString(1))
                .put("cost", c.getDouble(2)).put("price", c.getDouble(3))
                .put("stock", c.getDouble(4)).put("lowStock", c.getDouble(5))
                .put("category", c.getString(6)).put("mrp", c.getDouble(7)))
        }
        val partyArray = org.json.JSONArray()
        readableDatabase.rawQuery("SELECT name,phone,kind FROM parties ORDER BY id", null).use { c ->
            while (c.moveToNext()) partyArray.put(org.json.JSONObject()
                .put("name", c.getString(0)).put("phone", c.getString(1)).put("kind", c.getString(2)))
        }
        val entryArray = org.json.JSONArray()
        readableDatabase.rawQuery("SELECT id,type,party,amount,paid,date,note,product,quantity,rate FROM entries ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                val entryId = c.getLong(0)
                val itemArray = org.json.JSONArray()
                readableDatabase.rawQuery("SELECT product_id,product_name,quantity,rate FROM entry_items WHERE entry_id=?", arrayOf(entryId.toString())).use { items ->
                    while (items.moveToNext()) itemArray.put(org.json.JSONObject()
                        .put("productId", if (items.isNull(0)) org.json.JSONObject.NULL else items.getLong(0))
                        .put("productName", items.getString(1)).put("quantity", items.getDouble(2)).put("rate", items.getDouble(3)))
                }
                entryArray.put(org.json.JSONObject()
                    .put("type", c.getString(1)).put("party", c.getString(2))
                    .put("amount", c.getDouble(3)).put("paid", c.getDouble(4))
                    .put("date", c.getString(5)).put("note", c.getString(6)).put("product", c.getString(7))
                    .put("quantity", c.getDouble(8)).put("rate", c.getDouble(9)).put("items", itemArray))
            }
        }
        root.put("format", "HisabProBackup").put("version", 1)
            .put("products", productArray).put("parties", partyArray).put("entries", entryArray)
        return root.toString(2)
    }

    fun restoreJson(json: String) {
        val root = org.json.JSONObject(json)
        require(root.getString("format") == "HisabProBackup") { "This is not a HisabPro backup file." }
        require(root.getInt("version") == 1) { "This backup version is not supported." }
        val products = root.getJSONArray("products")
        val parties = root.getJSONArray("parties")
        val entries = root.getJSONArray("entries")
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entry_items", null, null)
            db.delete("entries", null, null)
            db.delete("parties", null, null)
            db.delete("products", null, null)
            val restoredProductIds = mutableMapOf<String, Long>()
            for (i in 0 until products.length()) {
                val item = products.getJSONObject(i)
                val values = ContentValues().apply {
                    put("name", item.getString("name")); put("sku", item.optString("sku"))
                    put("cost", item.getDouble("cost")); put("price", item.getDouble("price"))
                    put("stock", item.getDouble("stock")); put("low_stock", item.optDouble("lowStock", 0.0))
                    put("category", item.optString("category")); put("mrp", item.optDouble("mrp", 0.0))
                }
                val restoredId = db.insertOrThrow("products", null, values)
                restoredProductIds[item.getString("name")] = restoredId
            }
            for (i in 0 until parties.length()) {
                val item = parties.getJSONObject(i)
                val values = ContentValues().apply {
                    put("name", item.getString("name")); put("phone", item.optString("phone"))
                    put("kind", item.getString("kind"))
                }
                db.insertOrThrow("parties", null, values)
            }
            for (i in 0 until entries.length()) {
                val item = entries.getJSONObject(i)
                val values = ContentValues().apply {
                    put("type", item.getString("type")); put("party", item.optString("party"))
                    put("amount", item.optDouble("amount")); put("paid", item.optDouble("paid"))
                    put("date", item.getString("date")); put("note", item.optString("note")); put("product", item.optString("product")); put("quantity", item.optDouble("quantity")); put("rate", item.optDouble("rate"))
                }
                val entryId = db.insertOrThrow("entries", null, values)
                val itemArray = item.optJSONArray("items")
                if (itemArray != null) for (j in 0 until itemArray.length()) {
                    val line = itemArray.getJSONObject(j)
                    val itemValues = ContentValues().apply {
                        put("entry_id", entryId)
                        val productName = line.getString("productName")
                        restoredProductIds[productName]?.let { put("product_id", it) }
                        put("product_name", productName)
                        put("quantity", line.getDouble("quantity")); put("rate", line.getDouble("rate"))
                    }
                    db.insertOrThrow("entry_items", null, itemValues)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getInvoiceLines(entryId: Long): List<InvoiceLine> {
        val lines = mutableListOf<InvoiceLine>()
        readableDatabase.rawQuery("SELECT product_id,product_name,quantity,rate FROM entry_items WHERE entry_id=? ORDER BY id", arrayOf(entryId.toString())).use { c ->
            while (c.moveToNext()) lines.add(InvoiceLine(if (c.isNull(0)) 0L else c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3)))
        }
        return lines
    }

    fun entriesForParty(partyName: String): List<LedgerEntry> {
        val list = mutableListOf<LedgerEntry>()
        readableDatabase.rawQuery(
            "SELECT id,type,party,amount,paid,date,note,product,quantity,rate FROM entries WHERE party=? AND is_deleted=0 ORDER BY id DESC",
            arrayOf(partyName)
        ).use { c ->
            while (c.moveToNext()) list.add(LedgerEntry(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getString(5), c.getString(6), c.getString(7), c.getDouble(8), c.getDouble(9)))
        }
        return list
    }

    fun updateMultiTransaction(entryId: Long, lines: List<InvoiceLine>, paid: Double, note: String) {
        require(lines.isNotEmpty()) { "Invoice mein kam se kam ek item hona chahiye." }
        require(lines.all { it.productId > 0 && it.quantity > 0 && it.rate >= 0 }) { "Product, quantity aur rate check karein." }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val type = db.rawQuery("SELECT type FROM entries WHERE id=?", arrayOf(entryId.toString())).use { c ->
                require(c.moveToFirst()) { "Transaction nahi mila." }; c.getString(0)
            }
            require(type in listOf("SALE", "PURCHASE", "SALE_RETURN", "PURCHASE_RETURN")) { "Ye invoice type edit nahi ho sakta." }
            val oldLines = mutableListOf<InvoiceLine>()
            db.rawQuery("SELECT product_id,product_name,quantity,rate FROM entry_items WHERE entry_id=?", arrayOf(entryId.toString())).use { c ->
                while (c.moveToNext()) oldLines.add(InvoiceLine(if (c.isNull(0)) 0L else c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3)))
            }
            val effect = when (type) { "SALE", "PURCHASE_RETURN" -> -1.0; else -> 1.0 }
            val stockDeltas = mutableMapOf<Long, Double>()
            oldLines.forEach { stockDeltas[it.productId] = (stockDeltas[it.productId] ?: 0.0) - effect * it.quantity }
            lines.forEach { stockDeltas[it.productId] = (stockDeltas[it.productId] ?: 0.0) + effect * it.quantity }
            stockDeltas.forEach { (productId, delta) ->
                val stock = db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(productId.toString())).use { c ->
                    require(c.moveToFirst()) { "Invoice ka ek product ab available nahi hai." }; c.getDouble(0)
                }
                require(stock + delta >= 0) { "Is edit ke liye stock enough nahi hai." }
            }
            stockDeltas.forEach { (productId, delta) ->
                if (delta != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, productId))
            }
            db.delete("entry_items", "entry_id=?", arrayOf(entryId.toString()))
            lines.forEach { line ->
                val values = ContentValues().apply {
                    put("entry_id", entryId); put("product_id", line.productId); put("product_name", line.productName)
                    put("quantity", line.quantity); put("rate", line.rate)
                }
                db.insertOrThrow("entry_items", null, values)
            }
            val total = lines.sumOf { it.quantity * it.rate }
            require(paid >= 0 && paid <= total) { "Paid amount invoice total se zyada nahi ho sakta." }
            val values = ContentValues().apply { put("amount", total); put("paid", paid); put("note", note.trim()) }
            db.update("entries", values, "id=?", arrayOf(entryId.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun updateEntryDetails(entryId: Long, amount: Double, paid: Double, note: String) {
        require(amount > 0 && paid >= 0 && paid <= amount) { "Amount aur paid value sahi enter karein." }
        val db = writableDatabase
        val type = db.rawQuery("SELECT type FROM entries WHERE id=?", arrayOf(entryId.toString())).use { c ->
            require(c.moveToFirst()) { "Transaction nahi mila." }; c.getString(0)
        }
        val finalPaid = if (type == "PAYMENT_IN" || type == "PAYMENT_OUT") amount else paid
        val values = ContentValues().apply {
            put("amount", amount); put("paid", finalPaid); put("note", note.trim())
        }
        db.update("entries", values, "id=?", arrayOf(entryId.toString()))
    }

    fun getDeletedEntries(): List<LedgerEntry> {
        val list = mutableListOf<LedgerEntry>()
        readableDatabase.rawQuery("SELECT id,type,party,amount,paid,date,note,product,quantity,rate,COALESCE((SELECT GROUP_CONCAT(product_name || ' x' || quantity || ' @ ' || rate, ' | ') FROM entry_items WHERE entry_id=entries.id), '') FROM entries WHERE is_deleted=1 ORDER BY deleted_at DESC", null).use { c ->
            while (c.moveToNext()) list.add(LedgerEntry(c.getLong(0),c.getString(1),c.getString(2),c.getDouble(3),c.getDouble(4),c.getString(5),c.getString(6),c.getString(7),c.getDouble(8),c.getDouble(9),c.getString(10)))
        }
        return list
    }

    fun restoreDeletedEntry(entryId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val type = db.rawQuery("SELECT type,product,quantity,product_id FROM entries WHERE id=? AND is_deleted=1", arrayOf(entryId.toString())).use { c ->
                require(c.moveToFirst()) { "Recycle bin entry nahi mila." }
                arrayOf(c.getString(0), c.getString(1), c.getDouble(2).toString(), if (c.isNull(3)) "" else c.getLong(3).toString())
            }
            val movement = when (type[0]) { "SALE", "PURCHASE_RETURN" -> -1.0; "PURCHASE", "SALE_RETURN" -> 1.0; "ADJUSTMENT" -> 1.0; else -> 0.0 }
            val items = mutableListOf<Pair<Long,Double>>()
            db.rawQuery("SELECT product_id,quantity FROM entry_items WHERE entry_id=?", arrayOf(entryId.toString())).use { c ->
                while (c.moveToNext()) if (!c.isNull(0)) items.add(c.getLong(0) to c.getDouble(1))
            }
            if (items.isNotEmpty()) {
                items.forEach { (pid, qty) ->
                    if (movement < 0) db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(pid.toString())).use { c ->
                        require(c.moveToFirst() && c.getDouble(0) >= qty) { "Restore ke liye stock enough nahi hai." }
                    }
                }
                items.forEach { (pid, qty) -> if (movement != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(movement * qty, pid)) }
            } else if (type[3].isNotBlank()) {
                val pid = type[3].toLong()
                val qty = type[2].toDouble()
                val delta = when (type[0]) { "SALE", "PURCHASE_RETURN" -> -qty; "PURCHASE", "SALE_RETURN" -> qty; "ADJUSTMENT" -> qty; else -> 0.0 }
                if (delta < 0) db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(pid.toString())).use { c -> require(c.moveToFirst() && c.getDouble(0) >= -delta) { "Restore ke liye stock enough nahi hai." } }
                if (delta != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, pid))
            }
            val values = ContentValues().apply { put("is_deleted", 0); putNull("deleted_at") }
            require(db.update("entries", values, "id=? AND is_deleted=1", arrayOf(entryId.toString())) == 1)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun purgeExpiredDeletedEntries() {
        val cutoff = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000))
        val db = writableDatabase
        val ids = mutableListOf<Long>()
        db.rawQuery("SELECT id FROM entries WHERE is_deleted=1 AND deleted_at<=?", arrayOf(cutoff)).use { c -> while (c.moveToNext()) ids.add(c.getLong(0)) }
        db.beginTransaction()
        try { ids.forEach { id -> db.delete("entry_items", "entry_id=?", arrayOf(id.toString())); db.delete("entries", "id=?", arrayOf(id.toString())) }; db.setTransactionSuccessful() }
        finally { db.endTransaction() }
    }

    fun deleteEntry(entryId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val type = db.rawQuery("SELECT type,product,quantity,product_id FROM entries WHERE id=? AND is_deleted=0", arrayOf(entryId.toString())).use { c ->
                require(c.moveToFirst()) { "Transaction nahi mila." }
                arrayOf(c.getString(0), c.getString(1), c.getDouble(2).toString(), if (c.isNull(3)) "" else c.getLong(3).toString())
            }
            val movement = when (type[0]) { "SALE", "PURCHASE_RETURN" -> 1.0; "PURCHASE", "SALE_RETURN" -> -1.0; "ADJUSTMENT" -> -1.0; else -> 0.0 }
            val items = mutableListOf<Pair<Long,Double>>()
            db.rawQuery("SELECT product_id,quantity FROM entry_items WHERE entry_id=?", arrayOf(entryId.toString())).use { c -> while (c.moveToNext()) if (!c.isNull(0)) items.add(c.getLong(0) to c.getDouble(1)) }
            if (items.isNotEmpty()) {
                items.forEach { (pid, qty) ->
                    if (movement < 0) db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(pid.toString())).use { c ->
                        require(c.moveToFirst() && c.getDouble(0) >= qty) { "Is invoice ko delete karne se stock negative ho jayega." }
                    }
                }
                items.forEach { (pid, qty) -> if (movement != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(movement * qty, pid)) }
            } else if (type[3].isNotBlank()) {
                val pid = type[3].toLong()
                val qty = type[2].toDouble()
                val delta = when (type[0]) { "SALE", "PURCHASE_RETURN" -> qty; "PURCHASE", "SALE_RETURN" -> -qty; "ADJUSTMENT" -> -qty; else -> 0.0 }
                if (delta < 0) db.rawQuery("SELECT stock FROM products WHERE id=?", arrayOf(pid.toString())).use { c -> require(c.moveToFirst() && c.getDouble(0) >= -delta) { "Is invoice ko delete karne se stock negative ho jayega." } }
                if (delta != 0.0) db.execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(delta, pid))
            }
            val values = ContentValues().apply { put("is_deleted", 1); put("deleted_at", now()) }
            require(db.update("entries", values, "id=? AND is_deleted=0", arrayOf(entryId.toString())) == 1)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }}
