// SPDX-License-Identifier: AGPL-3.0-only
package com.redstar.redefinencm.ui

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Register Compose's standard test host only in this Robolectric sandbox, never in the APK. */
internal fun playerComposeTestRule(): ComposeContentTestRule {
    val app = RuntimeEnvironment.getApplication()
    val pm = shadowOf(app.packageManager)
    val info = pm.addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    info.theme = android.R.style.Theme_Material_Light_NoActionBar
    pm.addOrUpdateActivity(info)
    return createComposeRule()
}
