package com.redstar.redefinencm

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Resources
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.IdRes
import androidx.compose.runtime.Composable

// IDs in the verified 9.6.43 player layout, not in the module's resource table.
@SuppressLint("ResourceType") @IdRes private const val PLAYER_ROOT = 0x7f0929e9
@SuppressLint("ResourceType") @IdRes private const val PLAYER_CONTAINER = 0x7f092a36

/** Match only a standalone player root, never an embedded player or the home mini bar. */
internal fun playerRoot(activity: Activity): ViewGroup? {
    val parent = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return null
    if (!parent.isAttachedToWindow || parent.layoutTransition != null) return null
    if (parent.childCount == 2) {
        val extra = parent.getChildAt(1)
        if (extra.visibility != View.GONE || extra.javaClass.simpleName != "GlobalFloatingContainer") return null
    } else if (parent.childCount != 1) return null
    val root = parent.getChildAt(0) as? ViewGroup ?: return null
    if (!root.isShown || !root.isEnabled || root.alpha != 1f || root.layoutParams !is FrameLayout.LayoutParams) return null
    val knownIds = root.id == PLAYER_ROOT
    if (!knownIds && root.javaClass.simpleName != "PlayerContainerRelativeLayout") return null
    if (root.showsPodcast()) return null
    var matched = false
    for (i in 0 until root.childCount) {
        val container = root.getChildAt(i) as? RelativeLayout ?: continue
        if (container.visibility != View.VISIBLE || container.alpha <= 0f) continue
        if (!(knownIds && container.id == PLAYER_CONTAINER) && !container.hasSongControls()) continue
        if (matched) return null
        matched = true
    }
    return root.takeIf { matched }
}

// Resource IDs can move between releases. Require both metadata and time labels in one
// visible controls column; a generic RelativeLayout or a title alone is not a player.
private fun RelativeLayout.hasSongControls(): Boolean {
    for (i in 0 until childCount) {
        val controls = getChildAt(i) as? LinearLayout ?: continue
        if (controls.visibility != View.VISIBLE) continue
        var title = false
        var times = 0
        for (j in 0 until controls.childCount) {
            val row = controls.getChildAt(j) as? ViewGroup ?: continue
            if (row.visibility != View.VISIBLE) continue
            for (k in 0 until row.childCount) {
                val text = row.getChildAt(k) as? TextView ?: continue
                if (text.visibility != View.VISIBLE) continue
                when (text.javaClass.simpleName) {
                    "PlayerPageMarqueeTextView" -> title = true
                    "PlayerPageTextView" -> times++
                }
            }
        }
        if (title && times == 2) return true
    }
    return false
}

/** In-place content switch. No window or decor overlay. */
internal class PlayerSlot(
    private val activity: Activity,
    private val resources: Resources,
    private val onFailure: (Throwable) -> Unit,
    private val onBack: () -> Unit,
) : AutoCloseable {
    private var native: ViewGroup? = null
    private var nativeFocus: View? = null
    private var frame: BackFrame? = null
    private var layer: ModuleLayer? = null
    private var unregister: (() -> Unit)? = null
    private var restoreBars: (() -> Unit)? = null
    private var lightBars: Boolean? = null
    private var closed = false

    // Check ownership and scene only. Song actions never need the native button hierarchy.
    val activeSongPage: Boolean
        get() {
            val current = frame ?: return false
            val parent = current.parent as? FrameLayout ?: return false
            if (!current.isShown || parent.getChildAt(0) !== current || parent.childCount !in 2..3 ||
                (parent.childCount == 3 && parent.getChildAt(2).visibility == View.VISIBLE)) return false
            val root = native ?: return false
            return root === parent.getChildAt(1) && root.isAttachedToWindow &&
                root.visibility == View.INVISIBLE && root.isEnabled && root.alpha > 0f && !root.showsPodcast()
        }

    fun open(onSongReady: () -> Unit = {}, content: @Composable () -> Unit): Boolean {
        if (closed || activity.isFinishing || activity.isDestroyed) return false
        frame?.let { return it.isAttachedToWindow }
        val root = playerRoot(activity) ?: return false
        val parent = root.parent as? FrameLayout ?: return false
        val params = root.layoutParams as? FrameLayout.LayoutParams ?: return false
        onSongReady()

        val replacement = BackFrame(activity, ::back)
        val composition = ModuleLayer(activity, resources) { error ->
            if (!closed) try { close() } finally { onFailure(error) }
        }
        frame = replacement
        layer = composition
        var mounted = false
        try {
            composition.render(content)
            replacement.addView(composition.view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            native = root
            nativeFocus = root.findFocus()
            // The host still owns this hierarchy and reads metadata by ID. INVISIBLE keeps it
            // measured and attached but removes it from drawing, input and accessibility.
            root.visibility = View.INVISIBLE
            parent.addView(replacement, 0, FrameLayout.LayoutParams(params))
            if (closed || !composition.view.isAttachedToWindow || !composition.view.hasComposition) return false
            replacement.requestFocus()
            if (Build.VERSION.SDK_INT >= 33) {
                val dispatcher = activity.onBackInvokedDispatcher
                val callback = OnBackInvokedCallback { back() }
                dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
                unregister = { dispatcher.unregisterOnBackInvokedCallback(callback) }
            }
            mounted = true
            return true
        } finally {
            if (!mounted) close()
        }
    }

    private fun back() {
        if (!closed && frame?.isShown == true && !activity.isFinishing && !activity.isDestroyed) onBack()
    }

    // Change only the icon bits. Keep the player's edge-to-edge policy, bar colours and insets.
    @Suppress("DEPRECATION")
    fun bars(light: Boolean) {
        if (closed || frame == null || lightBars == light) return
        val window = activity.window
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            if (restoreBars == null) {
                val original = controller.systemBarsAppearance and mask
                restoreBars = { controller.setSystemBarsAppearance(original, mask) }
            }
            controller.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            val decor = window.decorView
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            if (restoreBars == null) {
                val original = decor.systemUiVisibility and mask
                restoreBars = { decor.systemUiVisibility = (decor.systemUiVisibility and mask.inv()) or original }
            }
            decor.systemUiVisibility = (decor.systemUiVisibility and mask.inv()) or (if (light) mask else 0)
        }
        lightBars = light
    }

    override fun close() {
        if (closed) return
        closed = true
        val replacement = frame
        val root = native
        val focus = nativeFocus
        val composition = layer
        native = null
        nativeFocus = null
        frame = null
        layer = null
        try {
            unregister?.invoke()
        } finally {
            unregister = null
            try {
                (replacement?.parent as? ViewGroup)?.removeView(replacement)
            } finally {
                try {
                    if (root?.visibility == View.INVISIBLE) root.visibility = View.VISIBLE
                    if (focus?.isShown == true && !activity.isFinishing && !activity.isDestroyed) focus.requestFocus()
                } finally {
                    try { restoreBars?.invoke() } finally {
                        restoreBars = null
                        composition?.close()
                    }
                }
            }
        }
    }

    // A listener on ComposeView misses keys when its AndroidComposeView child takes focus.
    // Confine the legacy fallback to this subtree; never intercept Activity/Window callbacks.
    @SuppressLint("ViewConstructor")
    private class BackFrame(activity: Activity, private val back: () -> Unit) : FrameLayout(activity) {
        private var tracking = false
        private val origin = IntArray(2)
        private var delivered: WindowInsets? = null

        init {
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
            isFocusableInTouchMode = true
            isSaveFromParentEnabled = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        // The host's AppCompat parent can consume status bars before this late-mounted child
        // sees them. Rebase the window's insets to this frame. Do not inset the background or
        // consume insets for the host's siblings, even on Android 9/10.
        private fun deliverInsets(fallback: WindowInsets? = null) {
            val window = rootView
            if (width == 0 || height == 0 || window.width == 0 || window.height == 0) return
            getLocationInWindow(origin)
            val root = rootWindowInsets
            val local = when {
                root == null -> fallback
                width == window.width && height == window.height && origin[0] == 0 && origin[1] == 0 -> root
                Build.VERSION.SDK_INT >= 29 -> root.inset(
                    origin[0].coerceAtLeast(0), origin[1].coerceAtLeast(0),
                    (window.width - origin[0] - width).coerceAtLeast(0),
                    (window.height - origin[1] - height).coerceAtLeast(0),
                )
                else -> fallback
            } ?: return
            if (local == delivered) return
            delivered = local
            super.dispatchApplyWindowInsets(local)
        }

        override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
            deliverInsets(insets)
            return insets
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (changed || delivered == null) deliverInsets()
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            if (!hasWindowFocus) tracking = false
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) deliverInsets()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK || !isShown) return super.dispatchKeyEvent(event)
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) tracking = true
                    if (tracking) return true
                }
                KeyEvent.ACTION_UP -> if (tracking) {
                    tracking = false
                    if (!event.isCanceled) back()
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }
    }
}
