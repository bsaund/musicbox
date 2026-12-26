package com.bsaund.musicbox

import com.bsaund.musicbox.library.Library
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.File

/** For emulator smoke tests: MUSICBOX_DEMO_OUT=/tmp/x writes the fixture library as the app saves it. */
class DemoDataWriter {
    @Test
    fun writeDemoLibrary() {
        val out = System.getenv("MUSICBOX_DEMO_OUT") ?: return
        File(out).mkdirs()
        File(out, "library.json").writeText(Json.encodeToString(Library.serializer(), Fixtures.library))
    }
}
