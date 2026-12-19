package com.nordinary.hush.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.nordinary.hush.HiltTestActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class WindDownTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createAndroidComposeRule<HiltTestActivity>()

  private var stopAt by mutableStateOf<Long?>(System.currentTimeMillis() + 60_000)
  private var playing by mutableStateOf(true)
  private lateinit var windDown: WindDownState

  @Test
  fun theVeilGoesWhenTheSoundsStopBeforeTheTimer() {
    show()
    assertTrue(windDown.veil > 0F)
    playing = false
    composeRule.waitForIdle()
    assertEquals(0F, windDown.veil)
  }

  @Test
  fun theVeilGoesWithTheTimer() {
    show()
    stopAt = null
    composeRule.waitForIdle()
    assertEquals(0F, windDown.veil)
  }

  @Test
  fun theVeilStaysOnceTheTimerHasStoppedTheSounds() {
    stopAt = System.currentTimeMillis() - 1
    show()
    playing = false
    stopAt = null
    composeRule.waitForIdle()
    assertEquals(1F, windDown.veil)
  }

  private fun show() {
    composeRule.setContent { windDown = rememberWindDown(stopAt, startMillis = null, playing = playing) }
    composeRule.waitForIdle()
  }
}
