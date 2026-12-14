package com.redstar.redefinencm

import android.content.Context

internal data class Options(
    val navigation: Boolean = true,
    val mini: Boolean = true,
    val player: Boolean = true,
    val lyrics: Boolean = true,
    val motion: Boolean = true,
    val netease: Boolean = true,
    val ttml: Boolean = false,
    val translations: Boolean = true,
    val roman: Boolean = false,
) {
    fun save(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("navigation", navigation).putBoolean("mini", mini)
            .putBoolean("player", player).putBoolean("lyrics", lyrics)
            .putBoolean("motion", motion).putBoolean("netease", netease)
            .putBoolean("ttml", ttml).putBoolean("translations", translations)
            .putBoolean("roman", roman).apply()
    }

    companion object {
        private const val FILE = "com.redstar.redefinencm.options"

        fun load(context: Context): Options {
            val values = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).all
            fun flag(key: String, fallback: Boolean) = values[key] as? Boolean ?: fallback
            return Options().run {
                Options(flag("navigation", navigation), flag("mini", mini), flag("player", player),
                    flag("lyrics", lyrics), flag("motion", motion), flag("netease", netease),
                    flag("ttml", ttml), flag("translations", translations), flag("roman", roman))
            }
        }
    }
}
