// Android adaptation for RedefineNCM_NPatch, 2026-12-14. SPDX-License-Identifier: AGPL-3.0-only
/*
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.amll

import android.os.Build

internal fun amllSupportsRenderEffectBlur(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
