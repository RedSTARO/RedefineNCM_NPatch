package vi0

/** Mirrors the two read-only service getters used by the 9.6.43 playback page. */
interface h {
    var isPaused: Boolean
    var durationMs: Int
}

class s {
    private val player = object : h {
        override var isPaused = true
        override var durationMs = 65_000
    }

    fun d(): h = player

    companion object {
        @JvmField val a = s()
    }
}
