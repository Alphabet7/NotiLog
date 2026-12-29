package com.prabhjot.lipo

import org.junit.Assert.*
import org.junit.Test

class DealTest {
    private val today = 20_000L
    private fun days(n: Int, price: (Int) -> Int) = (1..n).map { DayPrice(today - it, price(it)) }.sortedBy { it.day }
    private fun judge(price: Int?, h: List<DayPrice>, compare: Int? = price, target: Int? = null, available: Boolean = true) =
        Deal.judge(price, compare, available, target, h, today)

    @Test fun exchangeRateWobbleIsNotASale() {
        val h = days(40) { 18668 + if (it % 2 == 0) 250 else -250 }
        assertEquals(Kind.REGULAR, judge(18200, h).kind)
        assertFalse(Deal.shouldAlert(judge(18200, h), 18200, null))
    }

    @Test fun realDropAlertsOnceThenOnlyWhenCheaper() {
        val v = judge(14934, days(40) { 18668 })
        assertEquals(Kind.SALE, v.kind); assertEquals(20, v.percentOff); assertTrue(v.record)
        assertTrue(Deal.shouldAlert(v, 14934, null))
        assertFalse(Deal.shouldAlert(v, 14900, 14934))
        assertTrue(Deal.shouldAlert(v, 13000, 14934))
    }

    @Test fun alertResetsOnlyAfterPriceRecovers() {
        assertEquals(14934, Deal.nextAlertedAt(false, 15100, 14934))
        assertNull(Deal.nextAlertedAt(false, 18668, 14934))
        assertEquals(13000, Deal.nextAlertedAt(true, 13000, 14934))
    }

    @Test fun firstDayUsesTheStoresOwnListPrice() {
        assertEquals(Kind.LEARNING, judge(18668, emptyList()).kind)
        assertEquals(Kind.SALE, judge(14934, emptyList(), compare = 18668).kind)
    }

    @Test fun inflatedListPriceIsCalledOut() {
        val v = judge(18668, days(20) { 18668 }, compare = 25000)
        assertEquals(Kind.FAKE_SALE, v.kind)
        assertFalse(Deal.shouldAlert(v, 18668, null))
    }

    @Test fun targetSoldOutHighAndWaiting() {
        val h = days(20) { 18668 }
        assertEquals(Kind.TARGET, judge(18500, h, target = 18500).kind)
        assertEquals(Kind.SOLD_OUT, judge(10000, h, target = 18500, available = false).kind)
        assertEquals(Kind.HIGH, judge(21000, h).kind)
        assertEquals(Kind.WAITING, judge(null, h).kind)
    }

    @Test fun readsTitles() {
        val a = packName("CNHL Racing Series 8000mAh 14.8V 4S Lipo Battery 120C Hard Case with EC5 Plug", "CA")
        assertEquals("4S 8000mAh 120C", a.main); assertEquals("Racing · EC5 · hard case", a.detail); assertEquals(1, a.count)
        val b = packName("[Combo] 2 Packs CNHL G+Plus 3000mAh 22.2V 6S 70C Lipo Battery with XT90 Plug", "CA")
        assertEquals("6S 3000mAh 70C", b.main); assertEquals("G+Plus · XT90 · 2 packs", b.detail); assertEquals(2, b.count)
    }

    @Test fun findsLinks() {
        val t = "Look https://chinahobbyline.com/collections/ca-warehouse/products/abc-1?variant=42 and https://chinahobbyline.com/products/x\nhttps://evil.com/chinahobbyline.com/products/y"
        assertEquals(listOf(PackLink("abc-1", 42), PackLink("x", null)), findLinks(t))
    }

    @Test fun readsMoney() {
        assertEquals(14999, parseMoney("$149.99")); assertEquals(15000, parseMoney("150")); assertNull(parseMoney("abc"))
        assertEquals("$1,234.50", money(123450))
    }
}
