package com.tazztone.losslesscut.ui.compose.dashboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression guard for the post-export crash.
 *
 * Vico throws `IllegalStateException: A new CartesianChartModelProducer was provided` when the
 * producer instance changes while a `CartesianChartHost` is composed. The old code wrote
 * `remember(histogram) { CartesianChartModelProducer() }`, so every stats refresh after an export
 * created a new producer and the dashboard crashed on the next frame.
 *
 * This is a source-level check rather than a Compose UI test: Robolectric does not run the real
 * Choreographer/animation frame loop that triggers the exception, and the project has no
 * `ui-test-junit4` dependency in unit tests. Pinning the source form is enough to stop the exact
 * regression from coming back, and it runs in milliseconds.
 */
class DashboardChartsProducerTest {

    private val source: String by lazy {
        val file = File("src/main/java/com/tazztone/losslesscut/ui/compose/dashboard/DashboardCharts.kt")
        assertTrue("DashboardCharts.kt not found at ${file.absolutePath}", file.exists())
        file.readText()
    }

    @Test
    fun `producers are remembered without data keys`() {
        // The producer must be created once per composable lifetime and fed via runTransaction.
        assertTrue(
            "expected `remember { CartesianChartModelProducer() }`",
            source.contains("remember { CartesianChartModelProducer() }")
        )
        assertFalse(
            "producer must not be keyed on data — that is the post-export crash",
            source.contains("remember(histogram) { CartesianChartModelProducer() }") ||
                source.contains("remember(counts) { CartesianChartModelProducer() }")
        )
    }

    @Test
    fun `both chart producers are updated through runTransaction`() {
        // Two charts, two runTransaction blocks: one per producer.
        val transactions = Regex("producer\\.runTransaction").findAll(source).count()
        assertTrue("expected at least two runTransaction calls, found $transactions", transactions >= 2)
    }
}
