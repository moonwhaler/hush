package com.nordinary.hush.ui.recorder

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.useraudio.MicRecorder
import com.nordinary.hush.useraudio.WavWriter
import com.nordinary.hush.useraudio.userSoundSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecorderViewModelTest {

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val file = userSoundSource(context, SESSION_ID)

  @After
  fun tearDown() {
    file.delete()
  }

  @Test
  fun aNewSessionIsIdle() {
    assertEquals(RecorderViewModel.State.IDLE, viewModel().state.value)
  }

  @Test
  fun aCompleteRecordingOfTheSessionIsFinished() {
    WavWriter(file, MicRecorder.SAMPLE_RATE, 1).use { it.write(ShortArray(4800), 4800) }
    assertEquals(RecorderViewModel.State.FINISHED, viewModel().state.value)
  }

  @Test
  fun anIncompleteRecordingOfTheSessionIsIdle() {
    val writer = WavWriter(file, MicRecorder.SAMPLE_RATE, 1)
    writer.write(ShortArray(4800), 4800)
    assertEquals(RecorderViewModel.State.IDLE, viewModel().state.value)
    writer.close()
  }

  private fun viewModel() = RecorderViewModel(context, SavedStateHandle(mapOf("sessionId" to SESSION_ID)))

  private companion object {
    const val SESSION_ID = "recorder-test"
  }
}
