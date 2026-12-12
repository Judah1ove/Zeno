package app.opentv.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Launcher aliases all target the same singleTask activity; no activity or player recreation. */
object LauncherIcons {
    val variants = listOf("Purple", "Red", "Original", "Classic")
    fun variant(theme: ThemePreset): String = when(theme) {
        ThemePreset.BLACK_PURPLE -> "Purple"
        ThemePreset.BLACK_RED -> "Red"
        ThemePreset.MIDNIGHT_NAVY, ThemePreset.GLOSSY_BLUE -> "Original"
        ThemePreset.RETRO_BLUE, ThemePreset.LIGHT_BLUE -> "Classic"
    }
    fun component(context: Context, variant: String) = ComponentName(context.packageName,"app.opentv.launcher.$variant")
    fun apply(context: Context, theme: ThemePreset) {
        val pm=context.packageManager
        val selected=variant(theme)
        val changes=variants.mapNotNull { name ->
            val component=component(context,name)
            val state=if(name==selected) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            val current=pm.getComponentEnabledSetting(component)
            val enabled=current==PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (current==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && name=="Purple")
            if(enabled==(name==selected)) null else component to state
        }
        if(changes.isEmpty()) return
        try {
            if(Build.VERSION.SDK_INT>=33) pm.setComponentEnabledSettings(changes.map { (name,state) ->
                PackageManager.ComponentEnabledSetting(name,state,PackageManager.DONT_KILL_APP)
            }) else {
                // Enable the replacement first so older launchers never see a missing entry.
                changes.sortedByDescending { it.second==PackageManager.COMPONENT_ENABLED_STATE_ENABLED }.forEach { (name,state) ->
                    pm.setComponentEnabledSetting(name,state,PackageManager.DONT_KILL_APP)
                }
            }
        } catch(error: RuntimeException) {
            android.util.Log.e("ZenoLauncher","Launcher icon could not be updated",error)
            StatusBus.set("The launcher icon could not be updated. Reopen XENO TV to retry.")
        }
    }
}
