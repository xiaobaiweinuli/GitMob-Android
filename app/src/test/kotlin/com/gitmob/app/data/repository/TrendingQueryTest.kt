package com.gitmob.app.data.repository

import com.gitmob.app.data.model.TrendingPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrendingQueryTest {
    private val today = LocalDate.of(2026, 12, 20)

    @Test
    fun `query uses per-period star threshold and pushed window`() {
        assertEquals("stars:>500 pushed:>2026-12-18", trendingSearchQuery(TrendingPeriod.DAILY, null, today))
        assertEquals("stars:>3000 pushed:>2026-12-13", trendingSearchQuery(TrendingPeriod.WEEKLY, null, today))
        assertEquals("stars:>5000 pushed:>2026-11-20", trendingSearchQuery(TrendingPeriod.MONTHLY, null, today))
    }

    @Test
    fun `language qualifier is appended only when present`() {
        assertEquals("stars:>3000 pushed:>2026-12-13 language:Kotlin", trendingSearchQuery(TrendingPeriod.WEEKLY, "Kotlin", today))
        assertEquals("stars:>3000 pushed:>2026-12-13", trendingSearchQuery(TrendingPeriod.WEEKLY, "  ", today))
    }

    @Test
    fun `path encodes the query and sorts by stars`() {
        val path = searchPath(TrendingPeriod.WEEKLY, "C++")
        assertTrue(path.startsWith("/search/repositories?q="))
        assertTrue("query must be url-encoded", !path.contains(" language:C++"))
        assertTrue(path.contains("sort=stars&order=desc"))
        assertTrue(path.contains("per_page=30"))
    }

    @Test
    fun `search path carries the requested page`() {
        assertTrue(searchPath(TrendingPeriod.WEEKLY, null, page = 1).contains("page=1"))
        assertTrue(searchPath(TrendingPeriod.WEEKLY, null, page = 3).contains("page=3"))
    }

    @Test
    fun `periods map to search api values`() {
        assertEquals("daily", TrendingPeriod.DAILY.apiValue)
        assertEquals(2, TrendingPeriod.DAILY.days)
        assertEquals(30, TrendingPeriod.MONTHLY.days)
    }
}
