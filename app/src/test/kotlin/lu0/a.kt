package lu0

import android.content.Context
import com.netease.cloudmusic.meta.MusicInfo

object a {
    @JvmStatic fun d(context: Context, song: MusicInfo): Boolean {
        check(context is android.app.Activity)
        return song.intercepted
    }
}
