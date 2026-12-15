package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.net.T800EListing
import it.liberafvg.dashcam70mai.util.CameraAngle
import it.liberafvg.dashcam70mai.util.ClipGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class T800EListingTest {
    private val front = FileEntry("sd/Normal/Front", "NO20261201-120000-000001F.MP4", 1000, Category.NORMAL)

    @Test fun dirTypesPerCamera() {
        val normal = T800EListing.DIR_TYPES.filter { it.category == Category.NORMAL }
        assertEquals(listOf(4, 18, 8), normal.map { it.type })
        assertEquals(listOf(CameraAngle.FRONT, CameraAngle.INSIDE, CameraAngle.REAR), normal.map { it.camera })
        assertEquals(listOf(1, 16, 6), T800EListing.DIR_TYPES.filter { it.category == Category.EVENT }.map { it.type })
    }

    @Test fun siblingsFromFlags() {
        val s = T800EListing.siblingsOf(front, cabin = "1", rear = "1")
        assertEquals(2, s.size)
        assertEquals("sd/Normal/Cabin", s[0].path)
        assertEquals("NO20261201-120000-000001C.MP4", s[0].name)
        assertEquals("sd/Normal/Rear", s[1].path)
        assertEquals("NO20261201-120000-000001R.MP4", s[1].name)
        assertTrue(T800EListing.siblingsOf(front, "0", null).isEmpty())
    }

    @Test fun siblingsGroupWithFront() {
        val all = listOf(front) + T800EListing.siblingsOf(front, "1", "1")
        val recs = ClipGrouping.groupRecordings(all)
        assertEquals(1, recs.size)
        assertEquals(listOf(CameraAngle.FRONT, CameraAngle.INSIDE, CameraAngle.REAR), recs[0].cameras)
    }

    @Test fun urlUsesListedPath() {
        assertEquals("http://192.168.0.1/sd/Normal/Cabin/NO20261201-120000-000001C.MP4",
            T800EListing.httpUrl("192.168.0.1", front.copy(path = "sd/Normal/Cabin", name = "NO20261201-120000-000001C.MP4")))
    }
}
