package com.francorolhaiser.digipomodoro

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.francorolhaiser.digi.core.SnapshotStorage
import java.io.IOException

/**
 * P1 storage adapter using native SQLite transactions (no Android network dependencies).
 * One versioned aggregate row commits timer, pending answers and history atomically.
 * Room/normalized tables can migrate this row later; never erase the old database.
 * All access through one TimerRepository.
 */
internal class WearSnapshotStorage(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "digi-v03.db", null, 1), SnapshotStorage {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE snapshot (id INTEGER PRIMARY KEY CHECK(id = 1), payload BLOB NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw IOException("Database upgrade requires an explicit migration: $oldVersion -> $newVersion")
    }
    override fun read(): ByteArray? = readableDatabase.query(
        "snapshot", arrayOf("payload"), "id = 1", null, null, null, null
    ).use { if (it.moveToFirst()) it.getBlob(0) else null }

    override fun replace(bytes: ByteArray) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val row = ContentValues().apply { put("id", 1); put("payload", bytes) }
            // An exception or transaction failure leaves the previous row unchanged.
            if (db.replaceOrThrow("snapshot", null, row) == -1L) throw IOException("Snapshot write failed")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
