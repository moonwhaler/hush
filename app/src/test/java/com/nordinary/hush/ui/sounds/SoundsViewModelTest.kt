package com.nordinary.hush.ui.sounds

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.TestDispatcherRule
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.Text
import com.nordinary.hush.repository.SettingsRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SoundsViewModelTest {

  @get:Rule
  val dispatcherRule = TestDispatcherRule()

  @Test
  fun searchFindsSoundsByTheNameOfTheirPack() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val sounds =
      listOf(sound("crickets", pack = Text.Translated("Night garden", emptyMap())), sound("rain", pack = null))
    val viewModel = SoundsViewModel(
      context = context,
      soundRepository = mockk { every { listInfo() } returns flowOf(sounds) },
      settings = SettingsRepository(context),
      userSoundRepository = mockk(relaxed = true) { every { idsBySource() } returns flowOf(emptyMap()) },
      presetSoundRemover = mockk(),
      playbackController = mockk(relaxed = true),
    )

    viewModel.query.value = "garden"
    assertEquals(listOf("crickets"), shownIds(viewModel))
    viewModel.query.value = "translated"
    assertEquals(emptyList<String>(), shownIds(viewModel))
  }

  private fun shownIds(viewModel: SoundsViewModel) = viewModel.sections.value.orEmpty().flatMap {
    it.sounds
  }.map { it.id }

  private fun sound(id: String, pack: Text?) =
    SoundInfo(id, SoundGroup.NATURE, Text.Plain(id), Text.Plain(""), iconRes = 0, pack = pack)
}
