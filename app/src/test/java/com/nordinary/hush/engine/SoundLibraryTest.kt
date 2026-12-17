package com.nordinary.hush.engine

import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.SoundGroup
import com.nordinary.hush.models.SoundInfo
import com.nordinary.hush.models.Text
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class SoundLibraryTest {

  private val userSounds = MutableSharedFlow<List<SoundCatalog.Entry>>()

  @Test
  fun entries_listUserSoundsBeforeTheCatalog() = runTest {
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    runCurrent()
    assertNull(library.entries.value)

    userSounds.emit(listOf(entry("user.a")))
    assertEquals(listOf("user.a") + SoundCatalog.entries.map { it.info.id }, library.snapshot().map { it.info.id })
    assertEquals("user.a", library.find("user.a")?.info?.id)
    assertNull(library.find("user.b"))
  }

  @Test
  fun snapshot_waitsForUserSounds() = runTest {
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    val snapshot = async { library.snapshot() }
    runCurrent()
    assertFalse(snapshot.isCompleted)

    userSounds.emit(emptyList())
    assertEquals(SoundCatalog.entries.size, snapshot.await().size)
  }

  @Test
  fun mayPlay_acceptsUserSoundIdsUntilLoaded() = runTest {
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    runCurrent()
    assertTrue(library.mayPlay("noise.pink"))
    assertTrue(library.mayPlay("user.a"))
    assertFalse(library.mayPlay("crickets"))

    userSounds.emit(listOf(entry("user.a")))
    runCurrent()
    assertTrue(library.mayPlay("user.a"))
    assertFalse(library.mayPlay("user.b"))
  }

  @Test
  fun playable_dropsUnknownSounds() = runTest {
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    runCurrent()
    userSounds.emit(listOf(entry("user.a")))

    val preset = Preset("id", "name", sortedMapOf("crickets" to 1F, "noise.pink" to 0.4F, "user.a" to 0.5F))
    val expected = preset.copy(soundStates = sortedMapOf("noise.pink" to 0.4F, "user.a" to 0.5F))
    assertEquals(expected, library.playable(preset))
    assertEquals(expected, library.mayPlay(preset))
    assertNull(library.playable(Preset("id", "name", sortedMapOf("crickets" to 1F))))
  }

  @Test
  fun mayPlay_keepsTheSpeedsOfTheRemainingSounds() = runTest {
    val library = SoundLibrary(userSounds, flowOf(emptyList()), backgroundScope)
    runCurrent()
    val preset = Preset(
      "id",
      "name",
      sortedMapOf("crickets" to 1F, "user.a" to 0.5F),
      sortedMapOf(
        "crickets" to 60,
        "user.a" to 80,
      ),
    )
    assertEquals(sortedMapOf("user.a" to 80), library.mayPlay(preset)?.soundSpeeds)
  }

  @Test
  fun entries_listPackSoundsAfterTheCatalog() = runTest {
    val packs = MutableSharedFlow<List<SoundCatalog.Entry>>()
    val library = SoundLibrary(userSounds, packs, backgroundScope)
    runCurrent()
    userSounds.emit(listOf(entry("user.a")))
    runCurrent()
    assertNull(library.entries.value)
    assertTrue(library.mayPlay("pack.p.a"))

    packs.emit(listOf(entry("pack.p.a")))
    val ids = library.snapshot().map { it.info.id }
    assertEquals(listOf("user.a") + SoundCatalog.entries.map { it.info.id } + "pack.p.a", ids)
    assertFalse(library.mayPlay("pack.p.b"))
  }

  @Test
  fun entries_keepUserSoundsWhenPacksFail() = runTest {
    val library = SoundLibrary(userSounds, flow { throw IOException("broken pack") }, backgroundScope)
    runCurrent()
    userSounds.emit(listOf(entry("user.a")))
    assertEquals("user.a", library.snapshot().first().info.id)
  }

  private fun entry(id: String) = SoundCatalog.Entry(
    SoundInfo(id, SoundGroup.USER, Text.Plain(id), Text.Plain(id), 0),
    SoundCatalog.Source.Generated { _, _ -> error("not played in this test") },
  )
}
