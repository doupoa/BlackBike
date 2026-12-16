package org.blackbike.lab

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager

data class Background(val screen:Boolean,val saver:Boolean,val idle:Boolean,val exempt:Boolean,val restricted:Boolean,val bucket:Int){
    fun diagnostic()="screen=$screen|saver=$saver|idle=$idle|exempt=$exempt|restricted=$restricted|bucket=$bucket"
}
fun Context.backgroundState():Background{
    val power=getSystemService(PowerManager::class.java)!!
    return Background(power.isInteractive,power.isPowerSaveMode,power.isDeviceIdleMode,
        power.isIgnoringBatteryOptimizations(packageName),
        getSystemService(ActivityManager::class.java)!!.isBackgroundRestricted,
        getSystemService(UsageStatsManager::class.java)!!.appStandbyBucket)
}
