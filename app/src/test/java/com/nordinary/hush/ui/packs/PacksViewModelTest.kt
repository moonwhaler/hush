package com.nordinary.hush.ui.packs

import com.google.gson.Gson
import com.nordinary.hush.TestDispatcherRule
import com.nordinary.hush.packs.InstalledPack
import com.nordinary.hush.packs.PackDownload
import com.nordinary.hush.packs.PackFixtures
import com.nordinary.hush.packs.PackInstaller
import com.nordinary.hush.packs.PackManifest
import com.nordinary.hush.packs.PackSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PacksViewModelTest {

  @get:Rule
  val dispatcherRule = TestDispatcherRule()

  @Test
  fun downloadsOutsideTheIndexAreShownBesideTheInstalledPacks() = runTest {
    val installedPack = InstalledPack(
      PackManifest.parse(PackFixtures.manifest(id = "rain"), Gson()),
      PackSource("https://github.com/someone/rain", 7),
      File("rain"),
    )
    val download = PackDownload("rain", "Rain", "rain", "https://example.com/rain", null, -1, PackSource.INDEX)
    val state = PackInstaller.State.AwaitingConfirmation(replacesOtherSource = true, affectedPresets = emptyList())
    val viewModel = PacksViewModel(
      catalog = mockk(relaxed = true),
      packRepository = mockk { every { installed } returns flowOf(listOf(installedPack)) },
      installer = mockk {
        every { downloads } returns
          MutableStateFlow(mapOf("rain" to PackInstaller.Download(download, state, PackInstaller.Session())))
      },
      presetSoundRemover = mockk(),
    )

    val items = viewModel.items.first { it.isNotEmpty() }
    assertEquals(listOf("rain", "download:rain"), items.map { it.id })
    assertEquals(state, items.last().installState)
    assertEquals(download, items.last().download)
  }

  @Test
  fun packsOfOneRepositoryHaveTheirOwnIds() = runTest {
    val source = PackSource("https://github.com/someone/forest", 7)
    val packs = listOf("old", "new").map {
      InstalledPack(PackManifest.parse(PackFixtures.manifest(id = it), Gson()), source, File(it))
    }

    val viewModel = PacksViewModel(
      catalog = mockk(relaxed = true),
      packRepository = mockk { every { installed } returns flowOf(packs) },
      installer = mockk { every { downloads } returns MutableStateFlow(emptyMap()) },
      presetSoundRemover = mockk(),
    )

    assertEquals(listOf("old", "new"), viewModel.items.first { it.isNotEmpty() }.map { it.id })
  }
}
