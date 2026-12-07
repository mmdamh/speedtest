package com.mmdamh.speedtest.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LadderTest {
    @Test
    fun planNeverExceedsItsBudget() {
        for (provider in TestProvider.entries) {
            var budget = 1_000_000L
            while (budget <= 600_000_000L) {
                val plan = Ladder.plan(provider, budget)
                assertTrue("$provider $budget", Ladder.plannedBytes(plan) <= budget)
                budget += 1_700_000L
            }
        }
    }

    @Test
    fun planIsEmptyWhenNothingFits() {
        assertTrue(Ladder.plan(TestProvider.CLOUDFLARE, 50_000L).isEmpty())
        assertTrue(Ladder.plan(TestProvider.LIBRESPEED, 500_000L).isEmpty())
    }

    @Test
    fun planStartsSmallAndGrows() {
        for (provider in TestProvider.entries) {
            val sizes = Ladder.plan(provider, 400_000_000L).map { it.bytes }
            assertEquals(sizes.sorted(), sizes)
        }
    }

    @Test
    fun libreSpeedSizesAreWholeMebibytes() {
        Ladder.rungs(TestProvider.LIBRESPEED).forEach { assertEquals(0, it.bytes % Ladder.MIB) }
    }

    @Test
    fun splitStaysInsideTheBudgetAndKeepsUploadAlive() {
        val (down, up) = Ladder.split(100_000_000L, upload = true)
        assertTrue(down + up <= 100_000_000L)
        assertTrue(up > 0)
        assertEquals(0L, Ladder.split(100_000_000L, upload = false).second)
    }

    @Test
    fun smallestBudgetStillGivesBothDirectionsAUsablePlan() {
        for (provider in TestProvider.entries) {
            val (down, up) = Ladder.split(Ladder.MIN_BUDGET_BYTES, upload = true)
            assertTrue(Ladder.plan(provider, down).isNotEmpty())
            assertTrue(Ladder.plan(provider, up).isNotEmpty())
        }
    }

    @Test
    fun effectiveBudgetIsClamped() {
        assertEquals(Ladder.MIN_BUDGET_BYTES, Ladder.effectiveBudget(1L))
        assertEquals(Ladder.MAX_BUDGET_BYTES, Ladder.effectiveBudget(Long.MAX_VALUE))
    }
}
