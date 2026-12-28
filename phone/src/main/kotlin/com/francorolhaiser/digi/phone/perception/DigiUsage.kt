package com.francorolhaiser.digi.phone.perception

import com.francorolhaiser.digi.phone.storage.StorageContract

import com.francorolhaiser.digi.phone.memory.DigiMemory
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import org.json.JSONObject
import java.time.LocalDate

/** Local totals only. No screen contents, keystrokes, coordinates or app event history. */
internal object DigiUsage{
    private const val PREF=StorageContract.APP_USAGE
    fun allowed(c:Context):Boolean=runCatching{
        val ops=c.getSystemService(AppOpsManager::class.java)
        val mode=if(Build.VERSION.SDK_INT>=29)ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.packageName)
            else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.packageName)
        mode==AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
    fun optedIn(c:Context)=DigiMemory.prefs(c).getBoolean("floating_usage",false)&&allowed(c)
    /** Called off the UI thread. Keep foreground-app identity only in memory. */
    fun latest(c:Context,since:Long,now:Long,previous:String?):String?{
        if(!optedIn(c))return null
        return runCatching{
            val events=c.getSystemService(UsageStatsManager::class.java).queryEvents(since,now)?:return@runCatching previous
            var current=previous
            val event=UsageEvents.Event()
            while(events.hasNextEvent()){
                events.getNextEvent(event)
                when(event.eventType){
                    UsageEvents.Event.ACTIVITY_RESUMED->current=event.packageName
                    UsageEvents.Event.ACTIVITY_PAUSED->if(current==event.packageName)current=null
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,UsageEvents.Event.KEYGUARD_SHOWN->current=null
                }
            }
            current
        }.getOrNull()
    }
    fun excluded(c:Context,pkg:String?)=pkg==null||pkg==c.packageName||pkg=="android"||pkg=="com.android.systemui"||
        pkg=="com.android.settings"||pkg.contains("permissioncontroller",true)||pkg.contains("packageinstaller",true)
    @Synchronized fun add(c:Context,pkg:String,ms:Long){
        if(excluded(c,pkg)||!optedIn(c)||ms !in 1..7000)return
        val p=c.getSharedPreferences(PREF,Context.MODE_PRIVATE)
        val key=LocalDate.now().toString()
        val totals=runCatching{JSONObject(p.getString(key,"{}")?:"{}")}.getOrDefault(JSONObject())
        totals.put(pkg,(totals.optLong(pkg,0L)+ms).coerceAtMost(86_400_000L))
        val editor=p.edit().putString(key,totals.toString())
        val cutoff=LocalDate.now().minusDays(29).toString()
        p.all.keys.filter{it<cutoff}.forEach{editor.remove(it)}
        editor.apply()
    }
    @Synchronized fun today(c:Context):List<Pair<String,Long>>{
        val p=c.getSharedPreferences(PREF,Context.MODE_PRIVATE)
        val totals=runCatching{JSONObject(p.getString(LocalDate.now().toString(),"{}")?:"{}")}.getOrDefault(JSONObject())
        return totals.keys().asSequence().map{it to totals.optLong(it,0L)}.filter{it.second>0}.sortedByDescending{it.second}.toList()
    }
    @Synchronized fun clear(c:Context){c.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().clear().apply()}
    fun label(c:Context,pkg:String):String=runCatching{c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg,0)).toString()}.getOrDefault(pkg)
}
