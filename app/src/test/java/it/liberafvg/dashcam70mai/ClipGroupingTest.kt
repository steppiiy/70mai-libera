package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.util.CameraAngle
import it.liberafvg.dashcam70mai.util.ClipGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipGroupingTest {

    private fun f(name: String, path: String = "Normal", cat: Category = Category.NORMAL) =
        FileEntry(path = path, name = name, size = 1000L, category = cat)

    @Test
    fun cameraFromNameSuffix() {
        assertEquals(CameraAngle.FRONT, ClipGrouping.cameraOf("20240101-120000-0001F.MP4"))
        assertEquals(CameraAngle.INSIDE, ClipGrouping.cameraOf("20240101-120000-0001C.MP4"))
        assertEquals(CameraAngle.REAR, ClipGrouping.cameraOf("20240101-120000-0001R.MP4"))
        assertEquals(CameraAngle.REAR, ClipGrouping.cameraOf("20240101-120000-0001B.MP4"))
    }

    @Test
    fun cameraFromPathWhenNoSuffix() {
        assertEquals(CameraAngle.FRONT, ClipGrouping.cameraOf("clip1.MP4", "sd/Front"))
        assertEquals(CameraAngle.INSIDE, ClipGrouping.cameraOf("clip1.MP4", "sd/Cabin"))
        assertEquals(CameraAngle.REAR, ClipGrouping.cameraOf("clip1.MP4", "sd/Rear"))
        assertNull(ClipGrouping.cameraOf("clip1.MP4", "sd/Normal"))
    }

    @Test
    fun clipKeyStripsCameraSuffix() {
        assertEquals("20240101-120000-0001.MP4", ClipGrouping.clipKey("20240101-120000-0001F.MP4"))
        assertEquals("20240101-120000-0001.MP4", ClipGrouping.clipKey("20240101-120000-0001R.MP4"))
        assertEquals("20240101-120000-0001.MP4", ClipGrouping.clipKey("20240101-120000-0001C.MP4"))
    }

    @Test
    fun groupsThreeCamerasIntoOneRecording() {
        val entries = listOf(
            f("20240101-120000-0001F.MP4", "Front"),
            f("20240101-120000-0001C.MP4", "Cabin"),
            f("20240101-120000-0001R.MP4", "Rear")
        )
        val recs = ClipGrouping.groupRecordings(entries)
        assertEquals(1, recs.size)
        val r = recs.first()
        assertEquals(3, r.files.size)
        assertEquals(listOf(CameraAngle.FRONT, CameraAngle.INSIDE, CameraAngle.REAR), r.cameras)
        assertEquals("20240101-120000-0001F.MP4", r.files[CameraAngle.FRONT]!!.name)
        assertEquals("20240101-120000-0001R.MP4", r.files[CameraAngle.REAR]!!.name)
    }

    @Test
    fun separateTimestampsStayDistinctAndSortedNewestFirst() {
        val entries = listOf(
            f("20240101-120000-0001F.MP4", "Front"),
            f("20240101-130000-0002F.MP4", "Front"),
            f("20240101-130000-0002R.MP4", "Rear")
        )
        val recs = ClipGrouping.groupRecordings(entries)
        assertEquals(2, recs.size)
        // newest first
        assertTrue(recs[0].files[CameraAngle.FRONT]!!.name.contains("130000"))
        assertEquals(2, recs[0].files.size)
        assertEquals(1, recs[1].files.size)
    }

    @Test
    fun singleCameraFilenamesDefaultToFront() {
        val recs = ClipGrouping.groupRecordings(listOf(f("20240101-120000.MP4", "Normal")))
        assertEquals(1, recs.size)
        assertEquals(setOf(CameraAngle.FRONT), recs.first().files.keys)
    }
}
