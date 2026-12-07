package com.mmdamh.speedtest.core

enum class TestProvider { LIBRESPEED, CLOUDFLARE }

/** [count] sequential requests of [bytes] bytes each. */
data class Stage(val bytes: Int, val count: Int)

/**
 * Pure planning logic for the stepped ("ladder") test. It has no Android
 * dependencies so it can be unit-tested on the JVM.
 *
 * The user picks one number: the maximum data the whole test may use. The ladder is
 * built from small requests to large ones and is cut so that it never exceeds that
 * number. The budget is a cap, not a target: on slow links the engine stops
 * climbing early and uses less.
 */
object Ladder {
    const val MIB = 1_048_576
    const val MIN_BUDGET_BYTES = 10_000_000L
    const val MAX_BUDGET_BYTES = 500_000_000L

    /** Keeps a little room for latency probes and the server list. */
    private const val USABLE_SHARE = 0.98
    private const val DOWNLOAD_SHARE = 0.6

    /** Full ladder for a provider, before it is fitted to a budget. */
    fun rungs(provider: TestProvider): List<Stage> = when (provider) {
        // LibreSpeed's garbage.php takes ckSize in MiB, so sizes are exact MiB multiples.
        TestProvider.LIBRESPEED -> listOf(
            Stage(1 * MIB, 8), Stage(5 * MIB, 4), Stage(10 * MIB, 3), Stage(20 * MIB, 3)
        )
        TestProvider.CLOUDFLARE -> listOf(
            Stage(100_000, 8), Stage(1_000_000, 6), Stage(10_000_000, 5),
            Stage(25_000_000, 4), Stage(50_000_000, 2)
        )
    }

    fun effectiveBudget(requestedBytes: Long): Long =
        requestedBytes.coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)

    /** Splits the whole-test budget into (download, upload) budgets. */
    fun split(budgetBytes: Long, upload: Boolean): Pair<Long, Long> {
        val usable = (budgetBytes * USABLE_SHARE).toLong()
        if (!upload) return usable to 0L
        val download = (usable * DOWNLOAD_SHARE).toLong()
        return download to (usable - download)
    }

    /** Fits the ladder into [phaseBudgetBytes]. The sum of the result never exceeds it. */
    fun plan(provider: TestProvider, phaseBudgetBytes: Long): List<Stage> {
        val plan = ArrayList<Stage>()
        var remaining = phaseBudgetBytes
        for (rung in rungs(provider)) {
            val fit = minOf((remaining / rung.bytes).toInt(), rung.count)
            if (fit <= 0) break
            plan += Stage(rung.bytes, fit)
            remaining -= fit.toLong() * rung.bytes
            if (fit < rung.count) break
        }
        return plan
    }

    fun plannedBytes(plan: List<Stage>): Long = plan.sumOf { it.bytes.toLong() * it.count }
}
