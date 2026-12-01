package io.github.sebbejohansson.yggdrasil.nodes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GoalFilesTest {
    @Test fun readsPicturesAndOtherFilesFromTheGoal() {
        val g = Goals.parseOne("""{"id":3,"title":"t","repos":["a"],"state":"draft","images":[
            {"id":1,"name":"a.png","mediaType":"image/png","kind":"design","bytes":2048},
            {"id":2,"name":"input.txt","mediaType":"text/plain; charset=utf-8","kind":"context","bytes":12}]}""")!!
        assertEquals(listOf("a.png", "input.txt"), g.files.map { it.name })
        assertTrue(g.files[0].isPicture)
        assertFalse(g.files[1].isPicture)
        assertEquals(12L, g.files[1].bytes)
    }

    @Test fun anOlderSindriHasNoFiles() {
        assertTrue(Goals.parseOne("""{"id":3,"title":"t","state":"draft"}""")!!.files.isEmpty())
    }

    @Test fun anyFileTypeIsAcceptedWithinSindrisLimits() {
        assertNull(Goals.checkFile("input.txt", 10, 0))
        assertNull(Goals.checkFile("notes.pdf", Goals.MAX_FILE_BYTES.toLong(), 7))
        assertNotNull(Goals.checkFile("big.bin", Goals.MAX_FILE_BYTES + 1L, 0))
        assertNotNull(Goals.checkFile("empty.txt", 0, 0))
        assertNotNull(Goals.checkFile("x.txt", 1, Goals.MAX_FILES))
        assertNotNull(Goals.checkFile("", 1, 0))
    }

    @Test fun sizesRead() {
        assertEquals("12 B", Goals.size(12))
        assertEquals("1.5 KB", Goals.size(1536))
        assertEquals("2.0 MB", Goals.size(2L shl 20))
    }
}
