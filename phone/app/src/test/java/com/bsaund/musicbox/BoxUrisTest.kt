package com.bsaund.musicbox

import com.bsaund.musicbox.box.BoxUris
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoxUrisTest {
    private val root = "file:///home/pi/Dropbox/Music"

    @Test fun matchesWhatMopidyReports() {
        // A real URI from the box's tracklist (Python urllib.parse.quote).
        val path = "Kevin's Favorites/Laurie Berkner/Dinosaurs/01 We Are The Dinosaurs by The Laurie Berkner Band (20th Anniversary Edition).mp3"
        assertEquals(
            "file:///home/pi/Dropbox/Music/Kevin%27s%20Favorites/Laurie%20Berkner/Dinosaurs/01%20We%20Are%20The%20Dinosaurs%20by%20The%20Laurie%20Berkner%20Band%20%2820th%20Anniversary%20Edition%29.mp3",
            BoxUris.trackUri(root, path),
        )
    }

    @Test fun unicodeAndBackAgain() {
        val path = "World/Beyoncé & Co/Café Tacvba — Live/01 ¡Olé!.flac"
        val uri = BoxUris.trackUri(root, path)
        org.junit.Assert.assertTrue(uri, uri.startsWith("file:///home/pi/Dropbox/Music/World/Beyonc%C3%A9%20%26%20Co/Caf%C3%"))
        assertEquals(path, BoxUris.relativePath(root, uri))
        assertEquals(path, BoxUris.relativePath("$root/", uri))
    }

    @Test fun outsideTheMusicFolder() {
        assertNull(BoxUris.relativePath(root, "tunein:station:s1234"))
        assertNull(BoxUris.relativePath(root, "file:///var/lib/mopidy/x.mp3"))
    }
}
