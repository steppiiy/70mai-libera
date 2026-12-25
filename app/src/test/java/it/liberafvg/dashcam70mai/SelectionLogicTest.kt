package it.liberafvg.dashcam70mai

import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.download.SelectionLogic
import it.liberafvg.dashcam70mai.ui.BackNavigation
import it.liberafvg.dashcam70mai.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectionLogicTest {
    private fun f(n: String, p: String = "sd/Normal/Front") = FileEntry(p, n, 10, Category.NORMAL)
    private val a = f("A-1F.MP4"); private val b = f("A-1C.MP4", "sd/Normal/Cabin"); private val c = f("A-2F.MP4")
    private val downloaded = setOf("A-1C.MP4")
    private val isDl: (String) -> Boolean = { it in downloaded }

    @Test fun selectAllSkipsDownloadedAndTogglesOff() {
        val all = SelectionLogic.toggleAll(emptySet(), listOf(a, b, c), isDl)
        assertEquals(setOf(SelectionLogic.key(a), SelectionLogic.key(c)), all)
        assertEquals(emptySet<String>(), SelectionLogic.toggleAll(all, listOf(a, b, c), isDl))
    }

    @Test fun queueKeepsOrderAndSkipsDownloaded() {
        val sel = setOf(SelectionLogic.key(c), SelectionLogic.key(b), SelectionLogic.key(a))
        assertEquals(listOf(a, c), SelectionLogic.queue(sel, listOf(a, b, c), isDl))
    }

    @Test fun toggleAddsAndRemoves() {
        val s1 = SelectionLogic.toggle(emptySet(), a)
        assertEquals(1, s1.size)
        assertEquals(0, SelectionLogic.toggle(s1, a).size)
    }
}

class BackNavigationTest {
    @Test fun parents() {
        assertEquals(Screen.Video, BackNavigation.target(Screen.Player, null, true))
        assertEquals(Screen.Home, BackNavigation.target(Screen.Video, null, true))
        assertEquals(Screen.Home, BackNavigation.target(Screen.Live, null, true))
        assertEquals(Screen.Home, BackNavigation.target(Screen.Settings, null, true))
        assertEquals(Screen.Connecting, BackNavigation.target(Screen.Settings, null, false))
    }

    @Test fun rootsExit() {
        assertNull(BackNavigation.target(Screen.Home, null, true))
        assertNull(BackNavigation.target(Screen.Connecting, null, false))
        assertNull(BackNavigation.target(Screen.Import, null, false))
    }

    @Test fun importReturnsToOpener() {
        assertEquals(Screen.Settings, BackNavigation.target(Screen.Import, Screen.Settings, true))
        assertEquals(Screen.Connecting, BackNavigation.target(Screen.Import, Screen.Connecting, false))
    }
}
