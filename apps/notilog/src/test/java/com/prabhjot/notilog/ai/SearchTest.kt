package com.prabhjot.notilog.ai

import com.prabhjot.notilog.data.NotificationEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private fun e(id: Long, time: Long, title: String = "Title $id", pkg: String = "a") =
        NotificationEntry(id = id, key = "k$id", pkg = pkg, app = "App", title = title, body = "Body", subText = null, category = null, postTime = time)

    @Test fun daysAreSplitExactlyLikeTheOldWay() {
        val now = System.currentTimeMillis()
        val list = (0..400).map { e(it.toLong(), now - it * 9 * 60_000L) } // 60 hours back, every 9 minutes
        val old = list.groupBy { NotificationSearch.dayLabel(it.postTime) }.toList()
        assertEquals(old, NotificationSearch.byDay(list))
    }

    @Test fun filterNeedsEveryWord() {
        val list = listOf(e(1, 1, "Kayak trailer"), e(2, 2, "Kayak"), e(3, 3, "trailer", pkg = "b"))
        assertEquals(listOf(1L), NotificationSearch.filter(list, " KAYAK  trail", null).map { it.id })
        assertEquals(listOf(3L), NotificationSearch.filter(list, "", "b").map { it.id })
        assertEquals(3, NotificationSearch.filter(list, "", null).size)
    }
}
