package com.nordinary.hush.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nordinary.hush.HiltTestActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class ExpandedSheetTest {

  @get:Rule(order = 0)
  val hiltRule = HiltAndroidRule(this)

  @get:Rule(order = 1)
  val composeRule = createAndroidComposeRule<HiltTestActivity>()

  @Test
  fun aSheetReachingBehindTheStatusBarFollowsADragOfItsContent() {
    composeRule.setContent {
      val density = LocalDensity.current
      val statusBar = with(density) { WindowInsets.safeDrawing.getTop(density).toDp() }
      val screen = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
      ExpandedSheet(onDismissRequest = {}) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
          Box(Modifier.fillMaxWidth().height(screen - DRAG_HANDLE - statusBar / 2).testTag(CONTENT))
        }
      }
    }

    val sheet = composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag(CONTENT)))
    sheet.performTouchInput { down(center) }
    val tops = List(DRAG_STEPS) {
      sheet.performTouchInput { moveBy(Offset(0F, 10.dp.toPx())) }
      composeRule.onNodeWithTag(CONTENT).getBoundsInRoot().top
    }
    sheet.performTouchInput { cancel() }

    assertEquals(tops.sorted(), tops)
    assertTrue("moved from ${tops.first()} to ${tops.last()}", tops.last() - tops.first() > 200.dp)
  }

  private companion object {
    const val CONTENT = "content"
    const val DRAG_STEPS = 30
    val DRAG_HANDLE = 48.dp
  }
}
