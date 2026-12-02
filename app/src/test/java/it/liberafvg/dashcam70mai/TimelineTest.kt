package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.util.ClipGrouping
import it.liberafvg.dashcam70mai.util.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {

    private fun f(name: String, cat: Category, path: String = "x") =
        FileEntry(path = path, name = name, size = 100L, category = cat)

    @Test
    fun mergesCategoriesAndGroupsByDayNewestFirst() {
        val normal = ClipGrouping.groupRecordings(listOf(
            f("20240102-080000-0001F.MP4", Category.NORMAL),
            f("20240101-090000-0001F.MP4", Category.NORMAL)
        ))
        val events = ClipGrouping.groupRecordings(listOf(
            f("20240102-100000-0009F.MP4", Category.EVENT)
        ))
        val sections = Timeline.build(normal + events)
        assertEquals(2, sections.size)
        // day 2 Jan first (newest), with 2 clips, event + normal
        assertEquals(2, sections[0].clips.size)
        assertTrue(sections[0].hasEvents)
        // within a day newest clip first: 10:00 event before 08:00 normal
        assertTrue(sections[0].clips[0].isEvent)
        assertFalse(sections[1].hasEvents)
    }

    @Test
    fun undatedGoesToOwnSectionAtEnd() {
        val recs = ClipGrouping.groupRecordings(listOf(
            f("20240101-090000-0001F.MP4", Category.NORMAL),
            f("randomclip.MP4", Category.NORMAL)
        ))
        val sections = Timeline.build(recs)
        assertEquals("Senza data", sections.last().label)
    }

    @Test
    fun deduplicatesByCategoryAndKey() {
        val a = ClipGrouping.groupRecordings(listOf(f("20240101-090000-0001F.MP4", Category.NORMAL)))
        val sections = Timeline.build(a + a)
        assertEquals(1, sections.sumOf { it.clips.size })
    }
}
