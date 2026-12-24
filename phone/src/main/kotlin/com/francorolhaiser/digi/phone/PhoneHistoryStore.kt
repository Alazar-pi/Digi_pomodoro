package com.francorolhaiser.digi.phone

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.francorolhaiser.digi.core.*
import java.io.IOException

/** Durable history only: the phone never receives a timer snapshot.
 * Acknowledgements must be returned to the transport only after this transaction succeeds. */
internal class PhoneHistoryStore(context: Context):SQLiteOpenHelper(context,"digi_history.db",null,1) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY, origin TEXT NOT NULL, revision INTEGER NOT NULL, date TEXT NOT NULL, data BLOB NOT NULL)")
        db.execSQL("CREATE INDEX records_date ON records(date)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
        throw IOException("Historial: migración no definida.")
    }
    private fun read(db:SQLiteDatabase):List<Record> =
        db.query("records",arrayOf("data"),null,null,null,null,"date,rowid").use{ cursor ->
            buildList{while(cursor.moveToNext())add(SnapshotCodec.decodeRecordBatch(cursor.getBlob(0)).single())}
        }
    @Synchronized fun history():List<Record> = read(readableDatabase)
    @Synchronized fun ingest(batch:List<Record>):HistoryMerge{
        val db=writableDatabase
        db.beginTransaction()
        try{
            val before=read(db)
            val result=HistorySync.merge(before,batch)
            val known=before.associateBy{it.id}
            for(r in result.records){
                if(known[r.id]==r)continue
                val values=ContentValues().apply{
                    put("id",r.id.toString());put("origin",r.origin.name);put("revision",r.revision)
                    put("date",r.localDate);put("data",SnapshotCodec.encodeRecordBatch(listOf(r)))
                }
                check(db.insertWithOnConflict("records",null,values,SQLiteDatabase.CONFLICT_REPLACE)!=-1L)
            }
            db.setTransactionSuccessful()
            return result
        }finally{db.endTransaction()}
    }
    @Synchronized fun clearLocal(){
        writableDatabase.delete("records",null,null)
    }
}
