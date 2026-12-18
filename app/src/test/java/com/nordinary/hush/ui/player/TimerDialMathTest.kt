package com.nordinary.hush.ui.player

import androidx.compose.ui.geometry.Offset
import com.nordinary.hush.ui.components.moonTerminator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimerDialMathTest {

  @Test
  fun angle_runsClockwiseFromTwelve() {
    assertEquals(0F, dialAngle(Offset(0F, -10F)), DELTA)
    assertEquals(90F, dialAngle(Offset(10F, 0F)), DELTA)
    assertEquals(180F, dialAngle(Offset(0F, 10F)), DELTA)
    assertEquals(270F, dialAngle(Offset(-10F, 0F)), DELTA)
  }

  @Test
  fun quarterTurn_isAQuarterOfTheDial() {
    assertEquals(30F, advanceDialMinutes(0F, 0F, 90F), DELTA)
    assertEquals(40F, advanceDialMinutes(70F, 270F, 180F), DELTA)
  }

  @Test
  fun dragPastTwelve_stopsAtTheEnds() {
    assertEquals(0F, advanceDialMinutes(5F, 10F, 330F), DELTA)
    assertEquals(120F, advanceDialMinutes(115F, 350F, 20F), DELTA)
  }

  @Test
  fun dragFromAFullDial_goesDownFromTheTop() {
    assertEquals(110F, advanceDialMinutes(120F, 0F, 330F), DELTA)
  }

  @Test
  fun minutes_snapToFiveWithinTheDial() {
    assertEquals(40, snapDialMinutes(42.2F))
    assertEquals(45, snapDialMinutes(42.6F))
    assertEquals(0, snapDialMinutes(-3F))
    assertEquals(120, snapDialMinutes(300F))
  }

  @Test
  fun tap_setsTheTimeOnTheScale() {
    assertEquals(30, tapDialMinutes(90F))
    assertEquals(5, tapDialMinutes(10F))
    assertEquals(115, tapDialMinutes(350F))
  }

  @Test
  fun tapOnTwelve_setsNothing() {
    assertNull(tapDialMinutes(0F))
    assertNull(tapDialMinutes(7F))
    assertNull(tapDialMinutes(353F))
  }

  @Test
  fun terminator_bulgesBySharesLit() {
    assertEquals(1F, moonTerminator(1F), DELTA)
    assertEquals(0F, moonTerminator(0.5F), DELTA)
    assertEquals(-0.5F, moonTerminator(0.25F), DELTA)
    assertEquals(-1F, moonTerminator(0F), DELTA)
    assertEquals(1F, moonTerminator(2F), DELTA)
  }

  private companion object {
    const val DELTA = 0.001F
  }
}
