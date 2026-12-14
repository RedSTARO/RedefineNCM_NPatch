// Android adaptation for RedefineNCM_NPatch, 2026-12-14. SPDX-License-Identifier: AGPL-3.0-only
/*
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.amll

// Compose on Android reports wheel/rotary scroll in platform ticks, not CSS pixels.
internal fun amllComposeWheelDeltaMode(): AmllWheelDeltaMode =
    AmllWheelDeltaMode.LINE
