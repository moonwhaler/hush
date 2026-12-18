package com.nordinary.hush.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSceneTest {

  @Test
  fun dial_sitsBesideTheMixOnPhones() {
    assertTrue(dialFitsBeside(312.dp, 1F))
    assertTrue(dialFitsBeside(363.dp, 1.3F))
  }

  @Test
  fun dial_movesAboveTheMixWithLargeTextOrLittleWidth() {
    assertFalse(dialFitsBeside(363.dp, 2F))
    assertFalse(dialFitsBeside(312.dp, 1.3F))
    assertFalse(dialFitsBeside(280.dp, 1F))
  }
}
