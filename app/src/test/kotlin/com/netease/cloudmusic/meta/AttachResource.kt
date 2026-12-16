package com.netease.cloudmusic.meta

// Minimal JVM signatures of the resource configuration read by the 9.6.43 adapter.
class MusicInfo(var filterMusicId: Long = 53L) {
    val config = ResourceConfig()
    var intercepted = false
}

class ResourceConfig(
    var operatorHide: Boolean = false,
    var starHide: Boolean = false,
    var commitHide: Boolean = false,
    var disableOpenPlayList: Boolean = false,
)

private val defaultConfig = ResourceConfig()
fun getConfig(song: MusicInfo?) = song?.config ?: defaultConfig
