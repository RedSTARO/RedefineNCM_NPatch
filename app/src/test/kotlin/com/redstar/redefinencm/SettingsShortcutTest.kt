package com.redstar.redefinencm

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsShortcutTest {
    private val owner = "example.music"
    private fun shortcut() = Intent("$owner.REDEFINE_SETTINGS").setClassName(owner, "example.Launcher")

    @Test fun deliveredOnceAndRestoredAsNormalLaunch() {
        val launch = shortcut()
        assertTrue(SettingsShortcut.consume(launch, owner))
        assertEquals(Intent.ACTION_MAIN, launch.action)
        assertTrue(launch.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertFalse(SettingsShortcut.consume(launch, owner))
    }

    @Test fun ordinaryLaunchAnotherOwnerAndRecentsDoNotOpenSettings() {
        assertFalse(SettingsShortcut.consume(Intent(Intent.ACTION_MAIN), owner))
        assertFalse(SettingsShortcut.consume(shortcut().setClassName("other", "other.Main"), owner))
        assertFalse(SettingsShortcut.consume(shortcut().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY), owner))
    }
}
