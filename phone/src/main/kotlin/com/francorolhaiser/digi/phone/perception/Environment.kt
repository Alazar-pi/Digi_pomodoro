package com.francorolhaiser.digi.phone.perception

/** Snapshot handed to future policies, not stored in the trace log. Null means unavailable. */
data class Environment(val wallMillis:Long,val screenInteractive:Boolean,val sinceDigiTouchMs:Long?,
                       val foregroundApp:String?,val foregroundTodayMs:Long?,val batteryPercent:Int?,
                       val charging:Boolean?,val availableRamBytes:Long?,val freeStorageBytes:Long?)
