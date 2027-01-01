package cn.qinghe.ledger

class HeatLevelTest {
    @org.junit.Test
    fun usesAbsoluteDailySpendingTiers() {
        org.junit.Assert.assertEquals(0, heatLevel(0))
        org.junit.Assert.assertEquals(1, heatLevel(100))
        org.junit.Assert.assertEquals(1, heatLevel(2_460))
        org.junit.Assert.assertEquals(1, heatLevel(2_999))
        org.junit.Assert.assertEquals(2, heatLevel(3_000))
        org.junit.Assert.assertEquals(2, heatLevel(9_999))
        org.junit.Assert.assertEquals(3, heatLevel(10_000))
        org.junit.Assert.assertEquals(3, heatLevel(29_999))
        org.junit.Assert.assertEquals(4, heatLevel(30_000))
    }
}

