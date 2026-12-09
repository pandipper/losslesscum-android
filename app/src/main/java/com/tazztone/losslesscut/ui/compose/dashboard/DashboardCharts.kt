package com.tazztone.losslesscut.ui.compose.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberStart
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.core.cartesian.data.columnSeries
import com.patrykandpatrick.vico.core.cartesian.data.lineSeries
import com.patrykandpatrick.vico.core.cartesian.layer.ColumnCartesianLayer

/**
 * Vico-backed charts for the dashboard.
 *
 * Vico supplies the baselines, spacing and scaling that a hand-rolled Canvas chart has to fake;
 * the previous Canvas version had no baseline, so equal counts could read as different heights.
 */

/** How much of each source survived the cut, as a five-bucket column chart. */
@Composable
fun KeptRatioColumnChart(
    histogram: List<Pair<Float, Int>>,
    modifier: Modifier = Modifier
) {
    if (histogram.isEmpty()) return

    // No keys on `remember`: the producer must outlive every data change.
    //
    // Keying it on `histogram` (the old code) created a fresh CartesianChartModelProducer whenever
    // the stats changed, and Vico treats a swapped producer as a programming error — it throws
    // `IllegalStateException: A new CartesianChartModelProducer was provided` from inside
    // `CartesianChartHost`. That is exactly the crash after a successful export: the export writes
    // a new record, EditStatsStore reloads, the histogram changes, and the dashboard rebuilds the
    // producer on the next frame. Keeping one producer and feeding it via runTransaction is the
    // documented contract, and it is also what makes the chart update in place instead of
    // re-creating the whole view.
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(histogram) {
        producer.runTransaction {
            columnSeries { series(histogram.map { it.second }) }
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    val bottomLabels = histogram.map { "${(it.first * 100).toInt()}%" }
    val formatter = CartesianValueFormatter { _, value, _ ->
        bottomLabels.getOrElse(value.toInt()) { "" }
    }
    val axisLabel = rememberTextComponent(
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    // Columns need a LineComponent, not a Fill: ColumnProvider.series() takes the concrete
    // LineComponent list, so the accent fill is wrapped once here.
    val column = rememberLineComponent(fill(accent.copy(alpha = 0.85f)))

    Box(modifier = modifier) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberColumnCartesianLayer(
                    columnProvider = ColumnCartesianLayer.ColumnProvider.series(column)
                ),
                startAxis = VerticalAxis.rememberStart(),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = formatter,
                    label = axisLabel
                )
            ),
            modelProducer = producer,
            modifier = Modifier.fillMaxWidth(),
            scrollState = rememberVicoScrollState(scrollEnabled = false)
        )
    }
}

/**
 * Segments per export over the newest sessions, as a line.
 *
 * Shows direction rather than absolute numbers: a flat line with a high value means consistently
 * surgical cutting, while a falling line means the edits are getting coarser.
 */
@Composable
fun RecentSegmentsLineChart(
    counts: List<Int>,
    modifier: Modifier = Modifier
) {
    if (counts.size < 2) return

    // Same rule as KeptRatioColumnChart: one producer for the lifetime of the composable, data
    // pushed through runTransaction. Re-creating it on every data change throws.
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(counts) {
        producer.runTransaction {
            lineSeries { series(counts) }
        }
    }

    val axisLabel = rememberTextComponent(
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(),
            startAxis = VerticalAxis.rememberStart(),
            bottomAxis = HorizontalAxis.rememberBottom(label = axisLabel)
        ),
        modelProducer = producer,
        modifier = modifier.fillMaxWidth(),
        scrollState = rememberVicoScrollState(scrollEnabled = false)
    )
}

/**
 * Source-length ranking, biggest jobs first, as horizontal bars.
 *
 * The user asked for a horizontal ranking chart but also asked not to surface file names, so the
 * rows rank *how long the source was* rather than which file it was. Vico's Compose module has no
 * horizontal bar layer, so this is a Canvas drawing over plain Compose rows — the point of a
 * ranking is the relative bar length, which needs no axes.
 */
@Composable
fun SourceLengthRankChart(
    rows: List<com.tazztone.losslesscut.domain.model.EditStats.SourceLengthRow>,
    modifier: Modifier = Modifier
) {
    if (rows.isEmpty()) return

    val accent = MaterialTheme.colorScheme.primary
    val track = Color(0xFF1E2536)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val maxCount = (rows.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)

    Column(modifier = modifier) {
        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lengthBucketLabel(row.bucketMinutesUpperBound),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    modifier = Modifier.width(56.dp)
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(12.dp)
                ) {
                    drawRoundRect(
                        color = track,
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2f)
                    )
                    val ratio = row.count.toFloat() / maxCount
                    if (ratio > 0f) {
                        drawRoundRect(
                            color = accent,
                            size = Size(size.width * ratio, size.height),
                            cornerRadius = CornerRadius(size.height / 2f)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = row.count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    modifier = Modifier.width(24.dp)
                )
            }
        }
    }
}

/** Human-readable label for a source-length bucket upper bound, in minutes. */
private fun lengthBucketLabel(upperMinutes: Int): String = when {
    upperMinutes <= 1 -> "<1m"
    upperMinutes <= 5 -> "1-5m"
    upperMinutes <= 15 -> "5-15m"
    upperMinutes <= 60 -> "15-60m"
    else -> ">60m"
}

/**
 * Export activity by hour of day, as a 24-cell strip.
 *
 * Uses a Canvas rather than Vico because a heat strip is not a Cartesian series: there is no y
 * axis, just 24 equally sized cells whose fill intensity encodes the count. Vico would need a fake
 * column layer to express that.
 */
@Composable
fun HourlyActivityHeatstrip(
    hourlyCounts: List<Int>,
    modifier: Modifier = Modifier
) {
    if (hourlyCounts.isEmpty()) return

    val accent = MaterialTheme.colorScheme.primary
    val track = Color(0xFF1E2536)
    val maxCount = (hourlyCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val axisLabel = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val gap = size.width * 0.008f
            val cellWidth = (size.width - gap * (KEYS_PER_ROW - 1)) / KEYS_PER_ROW
            hourlyCounts.take(KEYS_PER_ROW).forEachIndexed { index, count ->
                val left = index * (cellWidth + gap)
                val intensity = count.toFloat() / maxCount
                drawRoundRect(
                    color = if (count == 0) track else accent.copy(alpha = 0.25f + 0.75f * intensity),
                    topLeft = Offset(left, 0f),
                    size = Size(cellWidth, size.height),
                    cornerRadius = CornerRadius(cellWidth * 0.25f)
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0", style = MaterialTheme.typography.labelSmall, color = axisLabel)
            Text("6", style = MaterialTheme.typography.labelSmall, color = axisLabel)
            Text("12", style = MaterialTheme.typography.labelSmall, color = axisLabel)
            Text("18", style = MaterialTheme.typography.labelSmall, color = axisLabel)
            Text("23", style = MaterialTheme.typography.labelSmall, color = axisLabel)
        }
    }
}

/** Hours covered by the activity strip. */
private const val KEYS_PER_ROW = 24
