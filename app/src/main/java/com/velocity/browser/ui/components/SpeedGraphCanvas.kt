package com.velocity.browser.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velocity.browser.downloader.DownloadUtils
import com.velocity.browser.downloader.SpeedSample
import com.velocity.browser.ui.theme.AuroraViolet
import com.velocity.browser.ui.theme.BorderSubtle
import com.velocity.browser.ui.theme.ElectricCyan
import com.velocity.browser.ui.theme.SurfaceDark
import com.velocity.browser.ui.theme.TextPrimary
import com.velocity.browser.ui.theme.TextSecondary

@Composable
fun SpeedGraphCanvas(
    samples: List<SpeedSample>,
    currentSpeedBytesPerSec: Long,
    activeCount: Int,
    modifier: Modifier = Modifier
) {
    val peakSpeed = (samples.maxOfOrNull { it.bytesPerSec } ?: 0L).coerceAtLeast(currentSpeedBytesPerSec)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SurfaceDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "LIVE THROUGHPUT",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = DownloadUtils.formatSpeed(currentSpeedBytesPerSec),
                    color = ElectricCyan,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "PEAK ${DownloadUtils.formatSpeed(peakSpeed)}",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = "$activeCount active stream${if (activeCount == 1) "" else "s"}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {
            val w = size.width
            val h = size.height
            val maxY = (peakSpeed.toFloat() * 1.2f).coerceAtLeast(1024f * 256f)

            // Subtle horizontal grid lines
            val gridColor = Color(0xFF1F2B3F)
            for (i in 1..3) {
                val y = h * (i / 4f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
            }

            if (samples.size < 2) {
                drawLine(
                    brush = Brush.horizontalGradient(listOf(ElectricCyan.copy(alpha = 0.45f), AuroraViolet.copy(alpha = 0.45f))),
                    start = Offset(0f, h - 2f),
                    end = Offset(w, h - 2f),
                    strokeWidth = 2.5f
                )
                return@Canvas
            }

            val stepX = w / (samples.size - 1).coerceAtLeast(1)
            val linePath = Path()
            val fillPath = Path()

            samples.forEachIndexed { idx, sample ->
                val x = idx * stepX
                val ratio = (sample.bytesPerSec.toFloat() / maxY).coerceIn(0f, 1f)
                val y = h - (ratio * (h - 8f)) - 4f
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    val prevSample = samples[idx - 1]
                    val prevX = (idx - 1) * stepX
                    val prevRatio = (prevSample.bytesPerSec.toFloat() / maxY).coerceIn(0f, 1f)
                    val prevY = h - (prevRatio * (h - 8f)) - 4f
                    val ctrlX = (prevX + x) / 2f
                    linePath.cubicTo(ctrlX, prevY, ctrlX, y, x, y)
                    fillPath.cubicTo(ctrlX, prevY, ctrlX, y, x, y)
                }
            }

            fillPath.lineTo(w, h)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        ElectricCyan.copy(alpha = 0.32f),
                        AuroraViolet.copy(alpha = 0.14f),
                        Color.Transparent
                    )
                )
            )
            drawPath(
                path = linePath,
                brush = Brush.horizontalGradient(listOf(ElectricCyan, AuroraViolet)),
                style = Stroke(width = 3.5f, cap = StrokeCap.Round)
            )
        }
    }
}
