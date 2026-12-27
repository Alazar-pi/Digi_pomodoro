package com.francorolhaiser.digi.phone

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.francorolhaiser.digi.core.*
import java.io.IOException
import java.time.LocalDate
import org.json.JSONObject

/** Durable history and evidence diary. The phone timer commits its own snapshot first; history is an idempotent projection. */
internal class PhoneHistoryStore(context: Context):SQLiteOpenHelper(context,"digi_history.db",null,3) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE records (id TEXT PRIMARY KEY, origin TEXT NOT NULL, revision INTEGER NOT NULL, date TEXT NOT NULL, data BLOB NOT NULL)")
        db.execSQL("CREATE INDEX records_date ON records(date)")
        createFindings(db)
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
        when {
            oldVersion==1 && newVersion==3 -> createFindings(db)
            oldVersion==2 && newVersion==3 -> {
                db.execSQL("ALTER TABLE findings ADD COLUMN latestText TEXT")
                db.execSQL("ALTER TABLE findings ADD COLUMN latestEvidence TEXT")
                db.execSQL("UPDATE findings SET latestText=text, latestEvidence=evidence")
            }
            else->throw IOException("Historial: migración no definida.")
        }
    }
    private fun createFindings(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE findings (id TEXT PRIMARY KEY, fn INTEGER NOT NULL, text TEXT NOT NULL, unlocked TEXT NOT NULL, validThrough TEXT NOT NULL, evidence TEXT NOT NULL, latestText TEXT, latestEvidence TEXT, active INTEGER NOT NULL)")
    }
    data class DiaryEntry(val finding:SpokenFinding,val active:Boolean,val latestText:String)
    @Synchronized fun diary():List<DiaryEntry> =
        readableDatabase.query("findings",arrayOf("id","text","unlocked","validThrough","active","latestText"),null,null,null,null,"unlocked DESC,id").use{c->
            buildList{while(c.moveToNext())add(DiaryEntry(SpokenFinding(c.getString(0),c.getString(1),c.getString(2),c.getString(3)),c.getInt(4)==1,c.getString(5)?:c.getString(1)))}
        }
    private fun evidenceJson(e:Evidence):String {
        fun group(g:GroupStats)=JSONObject().put("n",g.n).put("dates",g.dates).put("mean",g.mean).put("variance",g.variance)
        return JSONObject().put("first",group(e.first)).put("second",e.second?.let(::group)?:JSONObject.NULL)
            .put("difference",e.difference).put("low",e.low).put("high",e.high).put("pAdjusted",e.adjustedP?:JSONObject.NULL)
            .put("method",e.method).put("certainty",e.certainty.name).toString()
    }
    // Avoid repeating the expensive bootstrap when the synchronized history and date
    // have not changed. Keep a single in-memory snapshot; no new persistent schema.
    private var analyzedDate:LocalDate?=null
    private var analyzedRecords:List<Record>?=null
    private var analyzedPool:List<SpokenFinding> = emptyList()
    @Synchronized fun refreshFindings(today:LocalDate=LocalDate.now()):List<SpokenFinding>{
        val db=writableDatabase
        val records=read(db)
        if(analyzedDate==today && analyzedRecords==records)return analyzedPool
        val findings=Insights.calculate(records,today)
        val existing=diary().associateBy{it.finding.key}
        val accepted=mutableSetOf<String>()
        var newToday=existing.values.count{it.finding.unlocked==today.toString()}
        db.beginTransaction()
        try{
            db.execSQL("UPDATE findings SET active=0")
            for(f in findings){
                val old=existing[f.key]
                // Keep first observation and evidence immutable; refresh only validity.
                // A changed conclusion/text receives a distinct candidate key from the engine.
                val expiry=f.validThrough?:today.plusDays(1).toString()
                if(old!=null && LocalDate.parse(old.finding.unlocked)>today)continue
                if(old==null){
                    if(newToday>=2)continue
                    newToday++
                    val v=ContentValues().apply{
                        put("id",f.key);put("fn",f.function);put("text",f.text);put("unlocked",today.toString())
                        put("validThrough",expiry);put("evidence",evidenceJson(f.evidence));put("latestText",f.text);put("latestEvidence",evidenceJson(f.evidence));put("active",1)
                    }
                    check(db.insertOrThrow("findings",null,v)!=-1L)
                }else{
                    // Certainty can weaken; do not repeat stronger historical wording as current.
                    // The active pool is reconstructed from current evidence below.
                    db.execSQL("UPDATE findings SET active=1,validThrough=?,latestText=?,latestEvidence=? WHERE id=?",arrayOf(expiry,f.text,evidenceJson(f.evidence),f.key))
                }
                accepted.add(f.key)
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        // The historical text remains unchanged in the diary, while speech uses current validated wording.
        val pool=findings.filter{it.key in accepted}.mapNotNull{f->
            val unlocked=existing[f.key]?.finding?.unlocked?:today.toString()
            if(LocalDate.parse(unlocked)>today)null else SpokenFinding(f.key,f.text,unlocked,
                f.validThrough?:today.plusDays(1).toString())
        }
        analyzedDate=today;analyzedRecords=records;analyzedPool=pool
        return pool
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
        val db=writableDatabase;db.beginTransaction()
        try{db.delete("records",null,null);db.delete("findings",null,null);db.setTransactionSuccessful()}
        finally{db.endTransaction()}
        analyzedDate=null;analyzedRecords=null;analyzedPool=emptyList()
    }
}
