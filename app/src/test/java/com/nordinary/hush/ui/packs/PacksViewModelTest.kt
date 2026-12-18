package com.nordinary.hush.ui.packs

import com.google.gson.Gson
import com.nordinary.hush.TestDispatcherRule
import com.nordinary.hush.packs.InstalledPack
import com.nordinary.hush.packs.PackFixtures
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
  fun packsOfOneRepositoryHaveTheirOwnIds() = runTest {
    val source = PackSource("https://github.com/someone/forest", 7)
    val packs = listOf("old", "new").map {
      InstalledPack(PackManifest.parse(PackFixtures.manifest(id = it), Gson()), source, File(it))
    }

    val viewModel = PacksViewModel(
      catalog = mockk(relaxed = true),
      packRepository = mockk { every { installed } returns flowOf(packs) },
      installer = mockk { every { states } returns MutableStateFlow(emptyMap()) },
      presetSoundRemover = mockk(),
    )

    assertEquals(listOf("old", "new"), viewModel.items.first { it.isNotEmpty() }.map { it.id })
  }
}
