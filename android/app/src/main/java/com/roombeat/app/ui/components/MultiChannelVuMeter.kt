package com.roombeat.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.audio.AudioRmsAnalyzer
import com.roombeat.app.audio.ChannelLevels
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.JetBrainsMonoFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SurfacePanel
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncAmber
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import kotlinx.coroutines.isActive

/**
 * Clean, evenly spaced scale ticks with guaranteed minimum pixel separation
 * so labels never overlap at compact card heights.
 */
private val SCALE_TICKS_DB = listOf(0.0f, -12.0f, -24.0f, -36.0f, -60.0f)

/**
 * Live stereo level meter for each connected speaker.
 * Uses smooth frame-synchronized drawing with automatic reduced-motion fallback.
 */
@Composable
fun MultiChannelVuMeter(
    channels: List<ChannelLevels>,
    modifier: Modifier = Modifier,
    isReducedMotion: Boolean = isSystemReducedMotionEnabled(),
    segmentCount: Int = 20,
    showScaleTicks: Boolean = true,
    showNumericReadouts: Boolean = true,
    meterHeight: Dp = 148.dp,
    title: String = "Sound Levels",
    onChannelClick: ((String) -> Unit)? = null
) {
    MultiChannelVuMeter(
        channelsProvider = { channels },
        modifier = modifier,
        isReducedMotion = isReducedMotion,
        segmentCount = segmentCount,
        showScaleTicks = showScaleTicks,
        showNumericReadouts = showNumericReadouts,
        meterHeight = meterHeight,
        title = title,
        onChannelClick = onChannelClick
    )
}

/**
 * Overload backed directly by an [AudioRmsAnalyzer].
 */
@Composable
fun MultiChannelVuMeter(
    analyzer: AudioRmsAnalyzer,
    modifier: Modifier = Modifier,
    isReducedMotion: Boolean = isSystemReducedMotionEnabled(),
    segmentCount: Int = 20,
    showScaleTicks: Boolean = true,
    showNumericReadouts: Boolean = true,
    meterHeight: Dp = 148.dp,
    title: String = "Sound Levels",
    onChannelClick: ((String) -> Unit)? = null
) {
    val channelsMap by analyzer.channelsFlow.collectAsState()
    val channelsList = remember(channelsMap) { channelsMap.values.toList() }

    MultiChannelVuMeter(
        channelsProvider = {
            if (channelsList.isNotEmpty()) channelsList else listOf(
                ChannelLevels(channelId = AudioRmsAnalyzer.CHANNEL_LOCAL, name = "This phone")
            )
        },
        modifier = modifier,
        isReducedMotion = isReducedMotion,
        segmentCount = segmentCount,
        showScaleTicks = showScaleTicks,
        showNumericReadouts = showNumericReadouts,
        meterHeight = meterHeight,
        title = title,
        onChannelClick = onChannelClick
    )
}

/**
 * Lambda-driven level meter to keep live animations smooth without excess recompositions.
 */
@Composable
fun MultiChannelVuMeter(
    channelsProvider: () -> List<ChannelLevels>,
    modifier: Modifier = Modifier,
    isReducedMotion: Boolean = isSystemReducedMotionEnabled(),
    segmentCount: Int = 20,
    showScaleTicks: Boolean = true,
    showNumericReadouts: Boolean = true,
    meterHeight: Dp = 148.dp,
    title: String = "Sound Levels",
    onChannelClick: ((String) -> Unit)? = null
) {
    val typography = RoomBeatTheme.typography

    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isReducedMotion) {
        if (!isReducedMotion) {
            while (isActive) {
                withFrameNanos { frameNanos ->
                    frameTick = frameNanos
                }
            }
        }
    }

    val textMeasurer = runCatching { rememberTextMeasurer() }.getOrNull()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("multi_channel_vu_meter"),
        shape = RoundedCornerShape(14.dp),
        color = SurfacePanel,
        border = BorderStroke(1.dp, BorderMilled)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Header Row — single line, non-colliding
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = typography.labelSm.copy(fontSize = 13.sp),
                    color = TextBone,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = if (isReducedMotion) "Static" else "Live",
                    style = typography.labelSm.copy(fontSize = 11.sp),
                    color = if (isReducedMotion) SyncAmber else SyncGreen,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Recessed Meter Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(meterHeight)
                    .background(SurfaceRecessed, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("vu_meter_canvas")
                ) {
                    @Suppress("UNUSED_VARIABLE")
                    val drawTick = frameTick

                    val channels = channelsProvider()
                    val activeChannels = if (channels.isNotEmpty()) {
                        channels
                    } else {
                        listOf(
                            ChannelLevels(
                                channelId = AudioRmsAnalyzer.CHANNEL_LOCAL,
                                name = "This phone"
                            )
                        )
                    }

                    drawMultiChannelVu(
                        channels = activeChannels,
                        isReducedMotion = isReducedMotion,
                        segmentCount = segmentCount,
                        showScaleTicks = showScaleTicks,
                        textMeasurer = textMeasurer
                    )
                }
            }

            // Speaker labels & dB readout row below the meter
            if (showNumericReadouts) {
                val currentChannels = channelsProvider()
                val displayChannels = if (currentChannels.isNotEmpty()) currentChannels else listOf(
                    ChannelLevels(channelId = AudioRmsAnalyzer.CHANNEL_LOCAL, name = "This phone")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showScaleTicks) {
                        Spacer(modifier = Modifier.width(36.dp))
                    }

                    displayChannels.forEach { ch ->
                        val readColor = when {
                            ch.isClipping -> SyncRed
                            ch.maxRmsDbfs >= AudioRmsAnalyzer.GREEN_AMBER_THRESHOLD_DBFS -> SyncAmber
                            else -> TextMuted
                        }
                        val displayName = ch.name.ifEmpty { ch.channelId }
                        val levelLabel = if (ch.maxRmsDbfs <= AudioRmsAnalyzer.MIN_DBFS + 0.5f) {
                            "Quiet"
                        } else {
                            ch.formattedDbfs
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = onChannelClick != null) {
                                    onChannelClick?.invoke(ch.channelId)
                                }
                                .semantics {
                                    contentDescription = "$displayName level: $levelLabel"
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = displayName,
                                fontFamily = GeneralSansFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp,
                                color = TextBone,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = levelLabel,
                                style = typography.codeXs.copy(fontSize = 10.sp),
                                color = readColor,
                                maxLines = 1,
                                modifier = Modifier.testTag("vu_db_readout_${ch.channelId}")
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMultiChannelVu(
    channels: List<ChannelLevels>,
    isReducedMotion: Boolean,
    segmentCount: Int,
    showScaleTicks: Boolean,
    textMeasurer: TextMeasurer?
) {
    val scaleWidthPx = if (showScaleTicks) 36.dp.toPx() else 0f
    val meterTop = 8.dp.toPx()
    val meterBottom = size.height - 8.dp.toPx()
    val meterHeightPx = maxOf(10f, meterBottom - meterTop)

    // 1. Draw evenly spaced scale labels on left rail with anti-overlap guard
    if (showScaleTicks) {
        val tickStyle = TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = TextDim
        )
        val minSpacingPx = 14.dp.toPx()
        var lastLabelY = Float.NEGATIVE_INFINITY

        for (db in SCALE_TICKS_DB) {
            val normalized = AudioRmsAnalyzer.dbfsToNormalized(db)
            val y = meterBottom - (normalized * meterHeightPx)

            val isClipTick = db >= 0f
            val tickColor = when {
                isClipTick -> SyncAmber.copy(alpha = 0.7f)
                else -> BorderActive
            }

            drawLine(
                color = tickColor,
                start = Offset(x = scaleWidthPx - 6.dp.toPx(), y = y),
                end = Offset(x = scaleWidthPx - 1.dp.toPx(), y = y),
                strokeWidth = 1.dp.toPx()
            )

            if (textMeasurer != null && kotlin.math.abs(y - lastLabelY) >= minSpacingPx) {
                val labelStr = when {
                    db <= -60f -> "−∞"
                    db == 0f -> "0"
                    else -> "${db.toInt()}"
                }
                val measured = textMeasurer.measure(labelStr, tickStyle)
                val labelTop = (y - measured.size.height / 2f)
                    .coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f))
                drawText(
                    textMeasurer = textMeasurer,
                    text = labelStr,
                    topLeft = Offset(
                        x = (scaleWidthPx - 10.dp.toPx() - measured.size.width).coerceAtLeast(0f),
                        y = labelTop
                    ),
                    style = tickStyle
                )
                lastLabelY = y
            }
        }
    }

    // 2. Draw Stereo Channel Bars
    val availableWidthPx = size.width - scaleWidthPx
    val numChannels = maxOf(1, channels.size)
    val channelWidthPx = availableWidthPx / numChannels
    val channelPaddingPx = 6.dp.toPx()

    for ((index, channel) in channels.withIndex()) {
        val channelLeftPx = scaleWidthPx + (index * channelWidthPx) + channelPaddingPx
        val channelRightPx = scaleWidthPx + ((index + 1) * channelWidthPx) - channelPaddingPx
        val usableWidthPx = maxOf(10f, channelRightPx - channelLeftPx)

        if (isReducedMotion) {
            drawReducedMotionChannel(
                channel = channel,
                leftPx = channelLeftPx,
                widthPx = usableWidthPx,
                topPx = meterTop,
                bottomPx = meterBottom,
                meterHeightPx = meterHeightPx
            )
        } else {
            drawSegmentedLedChannel(
                channel = channel,
                leftPx = channelLeftPx,
                widthPx = usableWidthPx,
                bottomPx = meterBottom,
                meterHeightPx = meterHeightPx,
                segmentCount = segmentCount
            )
        }

        if (index < numChannels - 1) {
            val dividerX = scaleWidthPx + ((index + 1) * channelWidthPx)
            drawLine(
                color = BorderMilled,
                start = Offset(dividerX, meterTop),
                end = Offset(dividerX, meterBottom),
                strokeWidth = 1.dp.toPx()
            )
        }
    }
}

private fun DrawScope.drawSegmentedLedChannel(
    channel: ChannelLevels,
    leftPx: Float,
    widthPx: Float,
    bottomPx: Float,
    meterHeightPx: Float,
    segmentCount: Int
) {
    val barGapPx = 4.dp.toPx()
    val barWidthPx = maxOf(4f, (widthPx - barGapPx) / 2f)

    val leftBarX = leftPx
    val rightBarX = leftPx + barWidthPx + barGapPx

    val segmentGapPx = 2.dp.toPx()
    val totalGapsHeight = (segmentCount - 1) * segmentGapPx
    val segmentHeightPx = maxOf(2f, (meterHeightPx - totalGapsHeight) / segmentCount)
    val cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())

    val leftNormRms = AudioRmsAnalyzer.dbfsToNormalized(channel.leftRmsDbfs)
    val rightNormRms = AudioRmsAnalyzer.dbfsToNormalized(channel.rightRmsDbfs)

    val leftNormPeakHold = AudioRmsAnalyzer.dbfsToNormalized(channel.leftPeakHoldDbfs)
    val rightNormPeakHold = AudioRmsAnalyzer.dbfsToNormalized(channel.rightPeakHoldDbfs)

    val leftPeakHoldSegment = (leftNormPeakHold * (segmentCount - 1)).toInt()
    val rightPeakHoldSegment = (rightNormPeakHold * (segmentCount - 1)).toInt()

    for (k in 0 until segmentCount) {
        val segNorm = (k + 0.5f) / segmentCount
        val segDbfs = AudioRmsAnalyzer.MIN_DBFS + segNorm * (AudioRmsAnalyzer.MAX_DBFS - AudioRmsAnalyzer.MIN_DBFS)

        val segBaseColor = when {
            segDbfs > AudioRmsAnalyzer.CLIP_THRESHOLD_DBFS -> SyncRed
            segDbfs >= AudioRmsAnalyzer.GREEN_AMBER_THRESHOLD_DBFS -> SyncAmber
            else -> SyncGreen
        }

        val segTopY = bottomPx - ((k + 1) * segmentHeightPx + k * segmentGapPx)

        val isLeftLit = (k.toFloat() / segmentCount) <= leftNormRms && channel.leftRmsDbfs > AudioRmsAnalyzer.MIN_DBFS + 0.5f
        val isLeftPeakHold = (k == leftPeakHoldSegment && channel.leftPeakHoldDbfs > AudioRmsAnalyzer.MIN_DBFS + 0.5f)
        val leftColor = if (isLeftLit || isLeftPeakHold) segBaseColor else segBaseColor.copy(alpha = 0.12f)

        drawRoundRect(
            color = leftColor,
            topLeft = Offset(leftBarX, segTopY),
            size = Size(barWidthPx, segmentHeightPx),
            cornerRadius = cornerRadius
        )

        val isRightLit = (k.toFloat() / segmentCount) <= rightNormRms && channel.rightRmsDbfs > AudioRmsAnalyzer.MIN_DBFS + 0.5f
        val isRightPeakHold = (k == rightPeakHoldSegment && channel.rightPeakHoldDbfs > AudioRmsAnalyzer.MIN_DBFS + 0.5f)
        val rightColor = if (isRightLit || isRightPeakHold) segBaseColor else segBaseColor.copy(alpha = 0.12f)

        drawRoundRect(
            color = rightColor,
            topLeft = Offset(rightBarX, segTopY),
            size = Size(barWidthPx, segmentHeightPx),
            cornerRadius = cornerRadius
        )
    }
}

private fun DrawScope.drawReducedMotionChannel(
    channel: ChannelLevels,
    leftPx: Float,
    widthPx: Float,
    topPx: Float,
    bottomPx: Float,
    meterHeightPx: Float
) {
    val barGapPx = 4.dp.toPx()
    val barWidthPx = maxOf(6f, (widthPx - barGapPx) / 2f)

    val leftBarX = leftPx
    val rightBarX = leftPx + barWidthPx + barGapPx
    val cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

    drawRoundRect(
        color = ChassisBase,
        topLeft = Offset(leftBarX, topPx),
        size = Size(barWidthPx, meterHeightPx),
        cornerRadius = cornerRadius
    )
    drawRoundRect(
        color = ChassisBase,
        topLeft = Offset(rightBarX, topPx),
        size = Size(barWidthPx, meterHeightPx),
        cornerRadius = cornerRadius
    )

    val leftNormRms = AudioRmsAnalyzer.dbfsToNormalized(channel.leftRmsDbfs)
    val leftFillHeight = leftNormRms * meterHeightPx
    val leftColor = when {
        channel.leftRmsDbfs > AudioRmsAnalyzer.CLIP_THRESHOLD_DBFS -> SyncRed
        channel.leftRmsDbfs >= AudioRmsAnalyzer.GREEN_AMBER_THRESHOLD_DBFS -> SyncAmber
        else -> SyncGreen
    }
    if (leftFillHeight > 0f) {
        drawRoundRect(
            color = leftColor,
            topLeft = Offset(leftBarX, bottomPx - leftFillHeight),
            size = Size(barWidthPx, leftFillHeight),
            cornerRadius = cornerRadius
        )
    }

    val rightNormRms = AudioRmsAnalyzer.dbfsToNormalized(channel.rightRmsDbfs)
    val rightFillHeight = rightNormRms * meterHeightPx
    val rightColor = when {
        channel.rightRmsDbfs > AudioRmsAnalyzer.CLIP_THRESHOLD_DBFS -> SyncRed
        channel.rightRmsDbfs >= AudioRmsAnalyzer.GREEN_AMBER_THRESHOLD_DBFS -> SyncAmber
        else -> SyncGreen
    }
    if (rightFillHeight > 0f) {
        drawRoundRect(
            color = rightColor,
            topLeft = Offset(rightBarX, bottomPx - rightFillHeight),
            size = Size(barWidthPx, rightFillHeight),
            cornerRadius = cornerRadius
        )
    }
}

@Preview(name = "Sound Levels (4 Speakers)", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun MultiChannelVuMeterActivePreview() {
    RoomBeatTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            MultiChannelVuMeter(
                channels = listOf(
                    ChannelLevels(channelId = "host", name = "This phone", leftRmsDbfs = -4.2f, rightRmsDbfs = -3.8f, leftPeakHoldDbfs = -1.2f, rightPeakHoldDbfs = -0.8f),
                    ChannelLevels(channelId = "peer1", name = "Galaxy S24", leftRmsDbfs = -9.5f, rightRmsDbfs = -8.1f, leftPeakHoldDbfs = -4.0f, rightPeakHoldDbfs = -3.5f),
                    ChannelLevels(channelId = "peer2", name = "OnePlus 12", leftRmsDbfs = -18.0f, rightRmsDbfs = -16.5f, leftPeakHoldDbfs = -12.0f, rightPeakHoldDbfs = -10.5f),
                    ChannelLevels(channelId = "peer3", name = "Pixel 7a", leftRmsDbfs = 1.2f, rightRmsDbfs = 0.8f, leftPeakHoldDbfs = 2.0f, rightPeakHoldDbfs = 1.5f, isClipping = true)
                ),
                isReducedMotion = false
            )
        }
    }
}
