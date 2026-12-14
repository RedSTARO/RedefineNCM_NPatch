package com.redstar.redefinencm.playback

import org.junit.Assert.*
import org.junit.Test

class SongUriTest {
    @Test fun distinguishesSongLinksFromUntrustedIds() {
        assertEquals(42L, songFromUri("orpheus://song/42"))
        assertEquals(42L, songFromUri("https://music.163.com/song?id=42&source=share"))
        assertEquals(42L, songFromUri("https://y.music.163.com/m/song?id=42"))
        listOf("42", "orpheus://album/42", "https://music.163.com@other.com/song?id=42",
            "https://music.163.com/song?id=42&id=32", "https://music.163.com/song?id=-1",
            "https://music.163.com/program?id=42", "orpheus://song/9999999999999999999",
            "orpheus://song/42/1", "orpheus://song/0").forEach { assertNull(it, songFromUri(it)) }
    }
}
