package com.redstar.redefinencm

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.redstar.redefinencm.ui.ModuleTheme
import kotlinx.coroutines.CoroutineExceptionHandler

/** The host and the module may both ship AndroidX, but their classes and R values are unrelated. */
private class ModuleContext(base: Context, private val module: Resources) :
    ContextThemeWrapper(base, android.R.style.Theme_Material_NoActionBar) {
    override fun getResources() = module
    override fun getAssets() = module.assets
    override fun getClassLoader(): ClassLoader = checkNotNull(ModuleContext::class.java.classLoader)
    private val ownTheme by lazy {
        module.newTheme().apply { applyStyle(android.R.style.Theme_Material_NoActionBar, true) }
    }
    override fun getTheme(): Resources.Theme = ownTheme
}

/** One composition per visible surface. The host decor never receives an AndroidX owner or tag. */
internal class ModuleLayer(activity: Activity, resources: Resources, onFailure: (Throwable) -> Unit) :
    SavedStateRegistryOwner, ViewModelStoreOwner, AutoCloseable {
    override val lifecycle = LifecycleRegistry(this)
    override val viewModelStore = ViewModelStore()
    private val registry = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = registry.savedStateRegistry
    val view = ComposeView(ModuleContext(activity, resources))
    private val recomposer: Recomposer
    private var closed = false

    init {
        registry.performAttach()
        registry.performRestore(null)
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeViewModelStoreOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.isSaveEnabled = false
        view.isSaveFromParentEnabled = false
        view.isClickable = true // No touches through the transparent margins onto hidden controls.
        lifecycle.currentState = Lifecycle.State.CREATED
        val failures = CoroutineExceptionHandler { _, error ->
            // Finish unwinding the composition before removing views. Never handle a later
            // window's failure on the strength of an already disposed recomposer.
            Handler(Looper.getMainLooper()).post { if (!closed) onFailure(error) }
        }
        recomposer = view.createLifecycleAwareWindowRecomposer(failures, lifecycle)
        view.setParentCompositionContext(recomposer)
    }

    fun render(content: @Composable () -> Unit) {
        check(!closed)
        lifecycle.currentState = Lifecycle.State.RESUMED
        view.setContent { ModuleTheme(content) }
    }

    fun dock(decor: FrameLayout, width: Int, height: Int, bottom: Int, end: Int = 0) {
        val previous = view.layoutParams as? FrameLayout.LayoutParams
        if (view.parent === decor && previous?.width == width && previous.height == height &&
            previous.bottomMargin == bottom && previous.marginEnd == end) return
        val lp = FrameLayout.LayoutParams(width, height, Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = bottom
            marginEnd = end
        }
        if (view.parent == null) decor.addView(view, lp) else view.layoutParams = lp
    }

    override fun close() {
        if (closed) return
        closed = true
        lifecycle.currentState = Lifecycle.State.DESTROYED
        recomposer.cancel()
        view.disposeComposition()
        (view.parent as? ViewGroup)?.removeView(view)
        viewModelStore.clear()
    }
}

/** Independent window makes both normal and gesture Back local to this surface. */
internal class PlayerWindow(
    activity: Activity, resources: Resources, onFailure: (Throwable) -> Unit, private val onBack: () -> Unit,
) : Dialog(activity, android.R.style.Theme_Material_NoActionBar), AutoCloseable {
    private val layer = ModuleLayer(activity, resources, onFailure)
    private val panel = checkNotNull(window)
    private var unregisterBack: (() -> Unit)? = null

    @Suppress("DEPRECATION")
    fun open(content: @Composable () -> Unit) {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCanceledOnTouchOutside(false)
        panel.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        WindowCompat.setDecorFitsSystemWindows(panel, false)
        panel.statusBarColor = Color.TRANSPARENT
        panel.navigationBarColor = Color.TRANSPARENT
        layer.render(content)
        setContentView(layer.view)
        show()
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = android.window.OnBackInvokedCallback { onBack() }
            val dispatcher = onBackInvokedDispatcher
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            unregisterBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
        panel.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    fun bars(light: Boolean) {
        WindowCompat.getInsetsController(panel, panel.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    // Legacy platform Dialog.onBackPressed calls cancel() when cancelable.
    override fun cancel() = onBack()
    override fun close() {
        try {
            unregisterBack?.invoke()
        } finally {
            unregisterBack = null
            try { dismiss() } finally { layer.close() }
        }
    }
}
