package it.liberafvg.dashcam70mai

import it.liberafvg.dashcam70mai.util.FilePresentation
import com.github.trunone.mai70protocol.Mai70Protocol
import com.github.trunone.mai70protocol.models.Authority
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class FilePresentationTest {

    @Test
    fun parseDateFromTypicalName() {
        val date = FilePresentation.parseDate("NO20240101-120000.MP4")
        assertEquals(LocalDateTime.of(2024, 1, 1, 12, 0, 0), date)
    }

    @Test
    fun parseDateFromNameWithChannelSuffix() {
        val date = FilePresentation.parseDate("NO20241126-153045-000100.MP4")
        assertEquals(LocalDateTime.of(2024, 11, 26, 15, 30, 45), date)
    }

    @Test
    fun parseDateMissing() {
        assertNull(FilePresentation.parseDate("random.mp4"))
        assertNull(FilePresentation.parseDate("photo.jpg"))
    }

    @Test
    fun formatDateItalian() {
        val text = FilePresentation.formatDate("NO20240101-120000.MP4")
        assertTrue(text.contains("2024"))
        assertTrue(text.contains("12:00"))
        assertFalse(text.contains("Data non"))
    }

    @Test
    fun formatSizeItalianDecimal() {
        assertEquals("1,0 MB", FilePresentation.formatSize(1024L * 1024L))
        assertEquals("512 B", FilePresentation.formatSize(512L))
        assertEquals("2,0 GB", FilePresentation.formatSize(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun mimeAndVideoDetection() {
        val video = FileEntry("Normal", "clip.MP4", 10, Category.NORMAL)
        val photo = FileEntry("Photo", "snap.JPG", 10, Category.PHOTO)
        assertTrue(FilePresentation.isVideo(video))
        assertFalse(FilePresentation.isVideo(photo))
        assertEquals("video/mp4", FilePresentation.mimeType("clip.MP4"))
        assertEquals("image/jpeg", FilePresentation.mimeType("snap.JPG"))
    }

    @Test
    fun categoryLabels() {
        assertEquals("Normali", FilePresentation.categoryLabel(Category.NORMAL))
        assertEquals("Eventi", FilePresentation.categoryLabel(Category.EVENT))
        assertEquals("Parcheggio", FilePresentation.categoryLabel(Category.PARKING))
        assertEquals("Foto", FilePresentation.categoryLabel(Category.PHOTO))
    }
}

class ProtocolHelpersTest {

    @Test
    fun signKeyMatchesLibraryAlgorithm() {
        val query = "client.cgi?&-operation=register&-ip=192.168.0.2&-timestamp=1700000000"
        val token = "testtoken123"
        val expected = Mai70Protocol.calculateMD5(query + token)
        assertEquals(expected, Mai70Protocol.generateSignKey(query, token))
        assertEquals(32, expected.length)
    }

    @Test
    fun buildCgiUrlContainsHostAndSign() {
        val authority = Authority(host = "192.168.0.1", port = 80, token = "mytoken")
        val url = Mai70Protocol.buildCgiUrl(authority, "client.cgi?", "&-operation=register")
        assertTrue(url.startsWith("http://192.168.0.1:80/cgi-bin/client.cgi?&-operation=register&-signkey="))
        val sign = url.substringAfter("-signkey=")
        assertEquals(Mai70Protocol.generateSignKey("client.cgi?&-operation=register", "mytoken"), sign)
    }

    @Test
    fun parseFileListSampleFromLibraryTests() {
        val json = """
            {
                "ResultCode": "0",
                "Result": [
                    {"path": "Normal", "name": "NO20240101-120000.MP4", "size": "104857600"},
                    {"path": "Normal", "name": "NO20240101-120100.MP4", "size": "104857600"}
                ]
            }
        """.trimIndent()
        val entries = Mai70Protocol.parseFileListResponse(json, Category.NORMAL)
        assertNotNull(entries)
        assertEquals(2, entries!!.size)
        assertEquals("NO20240101-120000.MP4", entries[0].name)
        assertEquals(104857600L, entries[0].size)
        assertEquals(Category.NORMAL, entries[0].category)
        val dated = FilePresentation.formatDate(entries[0].name)
        assertTrue(dated.contains("2024"))
        assertTrue(dated.contains("12:00"))
    }

    @Test
    fun parseFileCountsSampleFromLibraryTests() {
        val json = """
            {
                "ResultCode": 0,
                "Result": [
                    {"type": "0", "count": "12"},
                    {"type": "1", "count": "3"}
                ]
            }
        """.trimIndent()
        val counts = Mai70Protocol.parseFileCountsResponse(json)
        assertEquals(12, counts[Category.NORMAL])
        assertEquals(3, counts[Category.EVENT])
    }

    @Test
    fun sanitizeTrailingComma() {
        val messy = "{\"Result\": [{\"name\": \"test.mp4\"},\n]}"
        val sanitized = Mai70Protocol.sanitizeJsonResponse(messy)
        assertFalse(sanitized.contains(",\n]}"))
    }
}
