package com.roombeat.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roombeat.app.ui.theme.BorderActive
import com.roombeat.app.ui.theme.BorderMilled
import com.roombeat.app.ui.theme.ChassisBase
import com.roombeat.app.ui.theme.GeneralSansFontFamily
import com.roombeat.app.ui.theme.JetBrainsMonoFontFamily
import com.roombeat.app.ui.theme.RoomBeatTheme
import com.roombeat.app.ui.theme.SignalOrange
import com.roombeat.app.ui.theme.SurfaceRecessed
import com.roombeat.app.ui.theme.SyncGreen
import com.roombeat.app.ui.theme.SyncRed
import com.roombeat.app.ui.theme.TextBone
import com.roombeat.app.ui.theme.TextDim
import com.roombeat.app.ui.theme.TextMuted
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * UI Test tags for [TactileFaderSlider].
 */
object TactileFaderSliderTags {
    const val CONTAINER = "tactile_fader_container"
    const val SLIDER = "tactile_fader_slider"
    const val TRACK = "tactile_fader_track"
    const val THUMB = "tactile_fader_thumb"
    const val GAIN_READOUT = "tactile_fader_gain_readout"
    const val SNAP_0DB = "tactile_fader_snap_0db"
    const val MARKINGS_ROW = "tactile_fader_markings_row"
    const val MARKING_PLUS_6 = "tactile_fader_mark_plus_6"
    const val MARKING_0 = "tactile_fader_mark_0"
    const val MARKING_MINUS_6 = "tactile_fader_mark_minus_6"
    const val MARKING_MINUS_12 = "tactile_fader_mark_minus_12"
    const val MARKING_MINUS_INF = "tactile_fader_mark_minus_inf"
}

/**
 * Detent threshold constants for magnetic volume slider snapping.
 */
object FaderDetents {
    const val UNITY_GAIN_LINEAR = 1.0f
    const val MUTE_GAIN_LINEAR = 0.0f
    const val SNAP_THRESHOLD_UNITY = 0.045f
    const val SNAP_THRESHOLD_MUTE = 0.035f
    const val MAX_GAIN_LINEAR = 2.0f
}

/**
 * Smooth volume slider with magnetic snap at 100% (normal volume) and mute,
 * double-tap reset, and clean consumer percentage readout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TactileFaderSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    isMuted: Boolean = false,
    isEnabled: Boolean = true,
    label: String = "Volume",
    showMarkings: Boolean = true,
    showSnapChip: Boolean = true,
    onDetentTrigger: (() -> Unit)? = null
) {
    val view = runCatching { LocalView.current }.getOrNull()

    var lastValue by remember { mutableFloatStateOf(value) }
    var wasAtUnity by remember { mutableStateOf(abs(value - FaderDetents.UNITY_GAIN_LINEAR) < 0.01f) }
    var wasAtMute by remember { mutableStateOf(value <= 0.01f) }

    fun triggerHapticDetent() {
        runCatching {
            view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        onDetentTrigger?.invoke()
    }

    fun applyMagneticDetents(rawLinear: Float): Float {
        val clamped = rawLinear.coerceIn(0.0f, FaderDetents.MAX_GAIN_LINEAR)

        val isNearUnity = abs(clamped - FaderDetents.UNITY_GAIN_LINEAR) <= FaderDetents.SNAP_THRESHOLD_UNITY
        if (isNearUnity) {
            if (!wasAtUnity) {
                triggerHapticDetent()
                wasAtUnity = true
            }
            return FaderDetents.UNITY_GAIN_LINEAR
        } else {
            wasAtUnity = false
        }

        val isNearMute = clamped <= FaderDetents.SNAP_THRESHOLD_MUTE
        if (isNearMute) {
            if (!wasAtMute) {
                triggerHapticDetent()
                wasAtMute = true
            }
            return FaderDetents.MUTE_GAIN_LINEAR
        } else {
            wasAtMute = false
        }

        if ((lastValue < FaderDetents.UNITY_GAIN_LINEAR && clamped > FaderDetents.UNITY_GAIN_LINEAR) ||
            (lastValue > FaderDetents.UNITY_GAIN_LINEAR && clamped < FaderDetents.UNITY_GAIN_LINEAR)
        ) {
            triggerHapticDetent()
        }

        lastValue = clamped
        return clamped
    }

    val displayValue = if (isMuted) 0.0f else value.coerceIn(0.0f, FaderDetents.MAX_GAIN_LINEAR)
    val percent = (displayValue * 100f).roundToInt()
    val formattedReadout = when {
        isMuted || displayValue <= 0.0001f -> "Muted"
        else -> "$percent%"
    }

    val isAtNormal = abs(displayValue - FaderDetents.UNITY_GAIN_LINEAR) < 0.005f && !isMuted

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TactileFaderSliderTags.CONTAINER),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = label,
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = TextMuted
                )

                Text(
                    text = formattedReadout,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = when {
                        isMuted -> SyncRed
                        isAtNormal -> SyncGreen
                        displayValue > 1.0f -> SignalOrange
                        else -> TextBone
                    },
                    modifier = Modifier.testTag(TactileFaderSliderTags.GAIN_READOUT)
                )
            }

            if (showSnapChip && isEnabled && !isMuted && !isAtNormal) {
                Surface(
                    color = SurfaceRecessed,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, BorderMilled),
                    modifier = Modifier
                        .testTag(TactileFaderSliderTags.SNAP_0DB)
                        .pointerInput(Unit) {
                            detectTapGestures {
                                triggerHapticDetent()
                                onValueChange(FaderDetents.UNITY_GAIN_LINEAR)
                            }
                        }
                ) {
                    Text(
                        text = "Reset",
                        fontFamily = GeneralSansFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(isEnabled, isMuted) {
                    if (isEnabled && !isMuted) {
                        detectTapGestures(
                            onDoubleTap = {
                                triggerHapticDetent()
                                onValueChange(FaderDetents.UNITY_GAIN_LINEAR)
                            }
                        )
                    }
                }
                .testTag(TactileFaderSliderTags.TRACK)
        ) {
            Slider(
                value = displayValue,
                onValueChange = { raw ->
                    onValueChange(applyMagneticDetents(raw))
                },
                valueRange = 0.0f..FaderDetents.MAX_GAIN_LINEAR,
                enabled = isEnabled && !isMuted,
                colors = SliderDefaults.colors(
                    thumbColor = if (isAtNormal) SyncGreen else SignalOrange,
                    activeTrackColor = if (isAtNormal) SyncGreen else SignalOrange,
                    inactiveTrackColor = SurfaceRecessed,
                    disabledThumbColor = TextDim,
                    disabledActiveTrackColor = BorderMilled,
                    disabledInactiveTrackColor = SurfaceRecessed
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(width = 20.dp, height = 26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (!isEnabled || isMuted) TextDim else if (isAtNormal) SyncGreen else SignalOrange
                            )
                            .border(1.dp, BorderActive, RoundedCornerShape(6.dp))
                            .testTag(TactileFaderSliderTags.THUMB),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(10.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(ChassisBase)
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .testTag(TactileFaderSliderTags.SLIDER)
                    .semantics {
                        contentDescription = "$label: $formattedReadout"
                    }
            )
        }

        if (showMarkings) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .testTag(TactileFaderSliderTags.MARKINGS_ROW),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "0%",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 10.sp,
                    color = TextDim,
                    modifier = Modifier.testTag(TactileFaderSliderTags.MARKING_MINUS_INF)
                )
                Text(
                    text = "50%",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 10.sp,
                    color = TextDim,
                    modifier = Modifier.testTag(TactileFaderSliderTags.MARKING_MINUS_6)
                )
                Text(
                    text = "100%",
                    fontFamily = GeneralSansFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    color = if (isAtNormal) SyncGreen else TextBone,
                    modifier = Modifier.testTag(TactileFaderSliderTags.MARKING_0)
                )
                Text(
                    text = "150%",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 10.sp,
                    color = TextDim,
                    modifier = Modifier.testTag(TactileFaderSliderTags.MARKING_MINUS_12)
                )
                Text(
                    text = "Boost",
                    fontFamily = GeneralSansFontFamily,
                    fontSize = 10.sp,
                    color = TextDim,
                    modifier = Modifier.testTag(TactileFaderSliderTags.MARKING_PLUS_6)
                )
            }
        }
    }
}

@Preview(name = "Volume Slider Normal", showBackground = true, backgroundColor = 0xFF0B0C0E)
@Composable
private fun PreviewTactileFaderSliderUnity() {
    RoomBeatTheme {
        TactileFaderSlider(
            value = 1.0f,
            onValueChange = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
