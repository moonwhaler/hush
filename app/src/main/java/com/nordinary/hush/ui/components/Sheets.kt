package com.nordinary.hush.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * A modal bottom sheet that opens fully expanded, at most up to the status bar.
 *
 * The space for the status bar is kept outside the sheet. [ModalBottomSheet] itself keeps it inside, by as much as the
 * sheet's position covers the bar: a sheet about as high as the screen then changes its height with every move of a
 * drag, which throws it back and makes it shake.
 */
@Composable
fun ExpandedSheet(
  onDismissRequest: () -> Unit,
  sheetState: SheetState = rememberExpandedSheetState(),
  containerColor: Color = BottomSheetDefaults.ContainerColor,
  contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.modalWindowInsets },
  content: @Composable ColumnScope.() -> Unit,
) {
  ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    sheetState = sheetState,
    containerColor = containerColor,
    contentWindowInsets = contentWindowInsets,
    content = content,
    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
  )
}

/**
 * The state of a modal bottom sheet that opens fully expanded and has no partially expanded stop.
 */
@Composable
fun rememberExpandedSheetState(): SheetState = rememberBottomSheetState(
  initialValue = SheetValue.Hidden,
  enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
)
