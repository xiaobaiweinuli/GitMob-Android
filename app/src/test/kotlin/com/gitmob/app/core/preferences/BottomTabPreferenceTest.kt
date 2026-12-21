package com.gitmob.app.core.preferences

import com.gitmob.app.navigation.BottomTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomTabPreferenceTest {

    @Test
    fun `default order is declaration order with settings pinned last`() {
        val preference = BottomTabPreference(isLoaded = true)
        assertEquals(BottomTab.customizableTabs, preference.order)
        assertEquals(BottomTab.SETTINGS, preference.visible.last())
        assertEquals(BottomTab.entries.size, preference.visible.size)
    }

    @Test
    fun `visible keeps stored order and drops hidden tabs`() {
        val order = listOf(BottomTab.TRENDING, BottomTab.HOME, BottomTab.REPOS, BottomTab.STARS, BottomTab.GIST)
        val preference = BottomTabPreference(isLoaded = true, order = order, hidden = setOf("stars"))
        assertEquals(listOf(BottomTab.TRENDING, BottomTab.HOME, BottomTab.REPOS, BottomTab.GIST, BottomTab.SETTINGS), preference.visible)
    }

    @Test
    fun `stored order fills in missing tabs and drops unknown ids`() {
        assertEquals(
            listOf(BottomTab.STARS, BottomTab.HOME, BottomTab.REPOS, BottomTab.GIST, BottomTab.TRENDING),
            normalizeOrder("stars,home,unknown,repos,gist,trending,stars"),
        )
        assertEquals(BottomTab.customizableTabs, normalizeOrder(null))
        assertEquals(BottomTab.customizableTabs, normalizeOrder(""))
    }

    @Test
    fun `settings cannot be stored in the customizable order`() {
        assertFalse(BottomTab.SETTINGS in normalizeOrder("settings,home"))
        assertFalse(BottomTab.SETTINGS.customizable)
    }

    @Test
    fun `hidden ids are filtered to customizable tabs`() {
        val hidden = normalizeHidden("stars,settings,unknown,home", "home,repos,stars,gist,trending")
        assertTrue("stars" in hidden)
        assertFalse("settings" in hidden)
        assertFalse("unknown" in hidden)
        assertTrue("home" in hidden)
    }

    @Test
    fun `at least the minimum number of tabs stays visible`() {
        // 只有一个可见时，补回按顺序的前 MIN_VISIBLE 个
        val hidden = normalizeHidden("repos,stars,gist,trending", "home,repos,stars,gist,trending")
        val visible = BottomTab.customizableTabs.count { it.id !in hidden }
        assertTrue(visible >= BottomTab.MIN_VISIBLE)
        assertFalse("home" in hidden)
    }

    @Test
    fun `empty hidden keeps every tab`() {
        assertTrue(normalizeHidden(null, null).isEmpty())
    }
}
