package com.nordinary.hush.ui.sounds

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nordinary.hush.R
import com.nordinary.hush.models.SoundSpeed
import com.nordinary.hush.ui.components.rememberSliderState
import kotlin.math.roundToInt

/**
 * The volume of a sound, with its value in percent.
 */
@Composable
internal fun SoundVolumeSlider(volume: Float, onChange: (Float) -> Unit) {
  val state = rememberSliderState(volume)
  Column(Modifier.padding(horizontal = 24.dp)) {
    Row {
      Text(stringResource(R.string.volume), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1F))
      Text(
        text = stringResource(R.string.percent, (state.value * 100).roundToInt()),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    val label = stringResource(R.string.volume)
    Slider(
      state = state,
      onValueChange = {
        state.value = it
        onChange(it)
      },
      modifier = Modifier.semantics { contentDescription = label },
    )
  }
}

/**
 * The speed of a sound in percent of its natural pace, in steps of [SoundSpeed.STEP]. Tapping the value resets it to
 * [SoundSpeed.DEFAULT].
 */
@Composable
internal fun SoundSpeedSlider(percent: Int, onChange: (Int) -> Unit) {
  val state = rememberSliderState(percent / 100F, steps = SPEED_STEPS, valueRange = SPEED_RANGE)
  val shown = SoundSpeed.fromFraction(state.value)

  Column(Modifier.padding(horizontal = 24.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(stringResource(R.string.speed), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1F))
      Text(
        text = stringResource(R.string.percent, shown),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable(
          enabled = shown != SoundSpeed.DEFAULT,
          onClickLabel = stringResource(R.string.reset_speed),
        ) {
          state.value = SoundSpeed.DEFAULT / 100F
          onChange(SoundSpeed.DEFAULT)
        },
      )
    }

    val label = stringResource(R.string.speed)
    Slider(
      state = state,
      onValueChange = {
        state.value = it
        val next = SoundSpeed.fromFraction(it)
        if (next != shown) onChange(next)
      },
      modifier = Modifier.semantics { contentDescription = label },
    )
  }
}

/**
 * A small square label with a speed in percent, shown where a sound plays at a speed other than
 * [SoundSpeed.DEFAULT]. Screen readers read it as [description], or skip it without one.
 */
@Composable
internal fun SpeedBadge(percent: Int, description: String?, modifier: Modifier = Modifier) {
  Text(
    text = stringResource(R.string.percent, percent),
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = modifier
      .clearAndSetSemantics { if (description != null) contentDescription = description }
      .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(4.dp))
      .padding(horizontal = 4.dp, vertical = 1.dp),
  )
}

private const val SPEED_STEPS = (SoundSpeed.MAX - SoundSpeed.MIN) / SoundSpeed.STEP - 1
private val SPEED_RANGE = SoundSpeed.MIN / 100F..SoundSpeed.MAX / 100F
