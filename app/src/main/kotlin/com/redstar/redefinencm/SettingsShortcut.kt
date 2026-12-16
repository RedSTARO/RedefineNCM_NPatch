package com.redstar.redefinencm

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log

internal object SettingsShortcut {
    const val ID = "redefinencm.settings"
    private const val LABEL = "模块设置"

    fun publish(context: Context) {
        val owner = context.packageName
        val component = context.packageManager.getLaunchIntentForPackage(owner)?.component ?: return
        if (component.packageName != owner) return
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val existing = manager.dynamicShortcuts.firstOrNull { it.id == ID }
        if (existing?.activity == component && existing.shortLabel == LABEL &&
            existing.intent?.action == "$owner.REDEFINE_SETTINGS") return
        val intent = Intent("$owner.REDEFINE_SETTINGS").setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val shortcut = ShortcutInfo.Builder(context, ID).setShortLabel(LABEL)
            .setLongLabel("RedefineNCM 设置").setActivity(component).setRank(0)
            .setIcon(Icon.createWithResource(context, context.applicationInfo.icon))
            .setIntent(intent).build()
        // Never replace the host's shortcut list or evict its shortcuts to make room.
        if (!manager.addDynamicShortcuts(listOf(shortcut))) Log.w(TAG, "Shortcut publication deferred")
    }

    fun consume(intent: Intent?, owner: String): Boolean {
        if (intent == null || intent.action != "$owner.REDEFINE_SETTINGS" ||
            intent.component?.packageName != owner) return false
        intent.action = Intent.ACTION_MAIN
        intent.addCategory(Intent.CATEGORY_LAUNCHER)
        return intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
    }
}
