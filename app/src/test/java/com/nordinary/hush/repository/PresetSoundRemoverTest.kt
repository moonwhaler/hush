package com.nordinary.hush.repository

import androidx.room.withTransaction
import com.google.gson.Gson
import com.nordinary.hush.data.DeviceTriggerDao
import com.nordinary.hush.data.PresetDao
import com.nordinary.hush.data.models.PresetDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class PresetSoundRemoverTest {

  private val presetDao = mockk<PresetDao>(relaxed = true)
  private val deviceTriggerDao = mockk<DeviceTriggerDao>(relaxed = true)
  private lateinit var remover: PresetSoundRemover

  @Before
  fun setUp() {
    mockkStatic("androidx.room.RoomDatabaseKt")
    remover = PresetSoundRemover(
      appDb = mockk {
        every { presets() } returns presetDao
        every { deviceTriggers() } returns deviceTriggerDao
        val transaction = slot<suspend () -> List<String>>()
        coEvery { withTransaction(capture(transaction)) } coAnswers { transaction.captured.invoke() }
      },
      gson = Gson(),
      shortcuts = mockk(relaxed = true),
    )
  }

  @After
  fun tearDown() {
    unmockkAll()
  }

  @Test
  fun removeSounds_deletesEmptiedPresetsWithTheirDevices() = runTest {
    coEvery { presetDao.list() } returns listOf(
      PresetDto("empty", "Empty", """{"user.x":1.0}"""),
      PresetDto("kept", "Kept", """{"rain":0.5,"user.x":1.0}"""),
    )

    assertEquals(listOf("empty"), remover.removeSounds(setOf("user.x")))
    coVerify(exactly = 1) {
      presetDao.deleteById("empty")
      deviceTriggerDao.deleteByPreset("empty")
    }
    coVerify(exactly = 0) { deviceTriggerDao.deleteByPreset("kept") }
  }

  @Test
  fun removeSounds_dropsTheSpeedsOfRemovedSounds() = runTest {
    coEvery { presetDao.list() } returns listOf(
      PresetDto("kept", "Kept", """{"rain":0.5,"user.x":1.0}""", """{"rain":75,"user.x":60}"""),
    )

    remover.removeSounds(setOf("user.x"))
    coVerify(exactly = 1) { presetDao.setMix("kept", """{"rain":0.5}""", """{"rain":75}""") }
  }
}
