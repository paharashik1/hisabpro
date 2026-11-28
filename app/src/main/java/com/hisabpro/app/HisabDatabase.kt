package com.hisabpro.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Product(val id: Long, val name: String, val sku: String, val cost: Double, val price: Double, val stock: Double, val lowStock: Double)
data class Party(val id: Long, val name: String, val phone: String, val kind: String)
data class LedgerEntry(val id: Long, val type: String, val party: String, val amount: Double, val paid: Double, val date: String, val note: String)

class HisabDatabase(context: Context) : SQLiteOpenHelper(context, "hisabpro.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, sku TEXT NOT NULL DEFAULT '', cost REAL NOT NULL, price REAL NOT NULL, stock REAL NOT NULL, low_stock REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE parties(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, phone TEXT NOT NULL DEFAULT '', kind TEXT NOT NULL)")
        db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, party TEXT NOT NULL DEFAULT '', amount REAL NOT NULL, paid REAL NOT NULL, date TEXT NOT NULL, note TEXT NOT NULL DEFAULT '')")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun now() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

    fun getProducts(): List<Product> {
        val list = mutableListOf<Product>()
        readableDatabase.rawQuery("SELECT id,name,sku,cost,price,stock,low_stock FROM products ORDER BY name", null).use { c ->
            while (c.moveToNext()) list.add(Product(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6)))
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
        readableDatabase.rawQuery("SELECT id,type,party,amount,paid,date,note FROM entries ORDER BY id DESC LIMIT 100", null).use { c ->
            while (c.moveToNext()) list.add(LedgerEntry(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getString(5), c.getString(6)))
        }
        return list
    }

    fun addProduct(name: String, sku: String, cost: Double, price: Double, stock: Double, lowStock: Double) {
        require(name.isNotBlank() && cost >= 0 && price >= 0 && stock >= 0 && lowStock >= 0)
        val values = ContentValues().apply {
            put("name", name.trim()); put("sku", sku.trim()); put("cost", cost)
            put("price", price); put("stock", stock); put("low_stock", lowStock)
        }
        writableDatabase.insertOrThrow("products", null, values)
    }

    fun addParty(name: String, phone: String, kind: String) {
        require(name.isNotBlank())
        val values = ContentValues().apply { put("name", name.trim()); put("phone", phone.trim()); put("kind", kind) }
        writableDatabase.insertOrThrow("parties", null, values)
    }

    fun saveTransaction(type: String, party: String, productId: Long?, productName: String, quantity: Double, rate: Double, paid: Double, note: String) {
        require(type in listOf("SALE", "PURCHASE", "SALE_RETURN", "PURCHASE_RETURN", "PAYMENT_IN", "PAYMENT_OUT"))
        require(quantity >= 0 && rate >= 0 && paid >= 0)
        val amount = quantity * rate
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
                put("date", now()); put("note", note.trim())
            }
            db.insertOrThrow("entries", null, values)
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
                put("date", now()); put("note", note)
            }
            db.insertOrThrow("entries", null, values)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun dashboard(): Map<String, Double> {
        val result = mutableMapOf("sales" to 0.0, "purchases" to 0.0, "receivable" to 0.0, "payable" to 0.0)
        readableDatabase.rawQuery("SELECT type, SUM(amount), SUM(paid) FROM entries GROUP BY type", null).use { c ->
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
        return result
    }

    fun exportCsv(): String {
        val output = StringBuilder("Date,Type,Party,Amount,Paid,Note\n")
        readableDatabase.rawQuery("SELECT date,type,party,amount,paid,note FROM entries ORDER BY id", null).use { c ->
            while (c.moveToNext()) {
                val fields = (0..5).map { index -> c.getString(index) ?: "" }
                output.append(fields.joinToString(",") { field ->
                    "\"" + field.replace("\"", "\"\"") + "\""
                }).append("\n")
            }
        }
        return output.toString()
    }
}
