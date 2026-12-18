package com.nordinary.hush.repository

import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.nordinary.hush.AppDispatchers
import com.nordinary.hush.data.DeviceTriggerDao
import com.nordinary.hush.data.PresetDao
import com.nordinary.hush.data.models.PresetDto
import com.nordinary.hush.engine.SoundLibrary
import com.nordinary.hush.models.Mix
import com.nordinary.hush.models.Preset
import com.nordinary.hush.models.toRoomDto
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.inject.Inject

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
class PresetRepositoryTest {

  @get:Rule
  val hiltRule = HiltAndroidRule(this)

  private val presetDtos = listOf(
    PresetDto(
      id = "test-preset-1",
      name = "test-name-1",
      soundStatesJson = """{"crickets":1.0,"water_stream":0.32}""",
      sortOrder = 0,
    ),
    PresetDto(
      id = "test-preset-2",
      name = "test-name-2",
      soundStatesJson = """{"rain":0.8,"thunder":0.8}""",
      sortOrder = 1,
    ),
    PresetDto(
      id = "test-preset-3",
      name = "test-name-3",
      soundStatesJson = """{"seashore":0.48,"wind_through_palm_trees":0.52}""",
      sortOrder = 2,
    ),
  )

  private val presets = listOf(
    Preset(
      id = "test-preset-1",
      name = "test-name-1",
      soundStates = sortedMapOf(
        "crickets" to 1F,
        "water_stream" to 0.32F,
      ),
    ),
    Preset(
      id = "test-preset-2",
      name = "test-name-2",
      soundStates = sortedMapOf(
        "rain" to 0.8F,
        "thunder" to 0.8F,
      ),
    ),
    Preset(
      id = "test-preset-3",
      name = "test-name-3",
      soundStates = sortedMapOf(
        "seashore" to 0.48F,
        "wind_through_palm_trees" to 0.52F,
      ),
    ),
  )

  @set:Inject
  internal lateinit var gson: Gson

  private lateinit var presetDaoMock: PresetDao
  private lateinit var deviceTriggerDaoMock: DeviceTriggerDao

  @Before
  fun setUp() {
    mockkStatic("androidx.room.RoomDatabaseKt")

    hiltRule.inject()
    presetDaoMock = mockk(relaxed = true)
    deviceTriggerDaoMock = mockk(relaxed = true)
  }

  @After
  fun tearDown() {
    unmockkAll()
  }

  @Test
  fun save() = runTest {
    val preset = presets.random()
    val repository = presetRepository(this)

    try {
      repository.save(preset.copy(id = ""))
      throw Exception("should not reach here")
    } catch (e: Throwable) {
      assertTrue(e is IllegalArgumentException)
    }

    coEvery { presetDaoMock.getById(preset.id) } returns null andThen presetDtos[2]
    coEvery { presetDaoMock.maxSortOrder() } returns 4
    repository.save(preset)
    repository.save(preset)
    coVerifyOrder {
      presetDaoMock.save(PresetDto(preset.id, preset.name, gson.toJson(preset.soundStates), sortOrder = 5))
      presetDaoMock.save(PresetDto(preset.id, preset.name, gson.toJson(preset.soundStates), sortOrder = 2))
    }
  }

  @Test
  fun delete() = runTest {
    val preset = presets.random()
    val repository = presetRepository(this)
    repository.delete(preset.id)
    coVerify(exactly = 1) {
      presetDaoMock.deleteById(preset.id)
      deviceTriggerDaoMock.deleteByPreset(preset.id)
    }
  }

  @Test
  fun listFlow() = runTest {
    val presets = listOf(Preset("preset-1", sortedMapOf()))
    every { presetDaoMock.listFlow() } returns flowOf(presets.map { it.toRoomDto(gson, sortOrder = 0) })

    val repository = presetRepository(this)
    assertEquals(presets, repository.listFlow().first())
  }

  @Test
  fun get() = runTest {
    coEvery { presetDaoMock.getById(any()) } answers { presetDtos.find { it.id == firstArg() } }

    val repository = presetRepository(this)
    assertNull(repository.get("does not exists"))

    val expected = presets.random()
    val actual = repository.get(expected.id)
    assertEquals(expected, actual)
  }

  @Test
  fun getByMixFlow() = runTest {
    every {
      presetDaoMock.getByMixJsonFlow(any(), any())
    } answers {
      flowOf(presetDtos.find { it.soundStatesJson == firstArg() && it.soundSpeedsJson == secondArg() })
    }

    val repository = presetRepository(this)
    assertNull(repository.getByMixFlow(Mix(sortedMapOf("does not exist" to 0.8F))).firstOrNull())

    val expected = presets.random()
    val actual = repository.getByMixFlow(expected.mix).firstOrNull()
    assertEquals(expected, actual)
  }

  @Test
  fun getRandom() = runTest {
    val playable = PresetDto(
      id = "test-preset-4",
      name = "test-name-4",
      soundStatesJson = """{"crickets":1.0,"noise.pink":0.5}""",
    )
    coEvery { presetDaoMock.list() } returns emptyList() andThen presetDtos andThen presetDtos + playable

    val repository = presetRepository(this)
    assertNull(repository.getRandom())
    assertNull(repository.getRandom())
    assertEquals(
      Preset(id = "test-preset-4", name = "test-name-4", soundStates = sortedMapOf("noise.pink" to 0.5F)),
      repository.getRandom(),
    )
  }

  @Test
  fun getNextPreset() = runTest {
    coEvery { presetDaoMock.getById(any()) } answers { presetDtos.find { it.id == firstArg() } }
    coEvery { presetDaoMock.getNext(any()) } answers { presetDtos.find { it.sortOrder > firstArg<Int>() } }
    coEvery { presetDaoMock.getFirst() } returns presetDtos.first()

    val repository = presetRepository(this)
    assertEquals(presets[2], repository.getNextPreset(presets[1]))
    assertEquals(presets[0], repository.getNextPreset(presets[2]))
    assertNull(repository.getNextPreset(presets[0].copy(id = "unsaved")))
  }

  @Test
  fun getPreviousPreset() = runTest {
    coEvery { presetDaoMock.getById(any()) } answers { presetDtos.find { it.id == firstArg() } }
    coEvery { presetDaoMock.getPrevious(any()) } answers { presetDtos.findLast { it.sortOrder < firstArg<Int>() } }
    coEvery { presetDaoMock.getLast() } returns presetDtos.last()

    val repository = presetRepository(this)
    assertEquals(presets[0], repository.getPreviousPreset(presets[1]))
    assertEquals(presets[2], repository.getPreviousPreset(presets[0]))
    assertNull(repository.getPreviousPreset(presets[0].copy(id = "unsaved")))
  }

  @Test
  fun move() = runTest {
    val repository = presetRepository(this)
    repository.move(listOf("b", "a"))
    coVerifyOrder {
      presetDaoMock.setSortOrder("b", 0)
      presetDaoMock.setSortOrder("a", 1)
    }
  }

  @Test
  fun existsByName() = runTest {
    coEvery { presetDaoMock.countByName("test-preset-1") } returns 0
    coEvery { presetDaoMock.countByName("test-preset-2") } returns 1

    val repository = presetRepository(this)
    assertEquals(false, repository.existsByName("test-preset-1"))
    assertEquals(true, repository.existsByName("test-preset-2"))
  }

  @Test
  fun readFromUrl() = runTest {
    val index = presetDtos.indices.random()
    val dto = presetDtos[index]
    val urlV1 = "hush://preset?v=1&" +
      "n=${Uri.encode(dto.name)}&" +
      "s=${Uri.encode(dto.soundStatesJson)}"

    val repository = presetRepository(this)
    val preset1 = repository.readFromUrl(urlV1)
    assertEquals(presets[index].name, preset1?.name)
    assertEquals(presets[index].soundStates, preset1?.soundStates)

    assertNull(repository.readFromUrl("hush://preset?v=1&n=test"))
    assertNull(repository.readFromUrl("hush://preset?v=1&n=test&s=invalid-json"))
    assertNull(repository.readFromUrl("hush://preset?v=invalid&n=test&s=${Uri.encode("{}")}"))
    assertNull(repository.readFromUrl("hush://preset?n=test&ps=invalid-json"))
    assertNull(repository.readFromUrl("hush://preset?n=test"))
  }

  @Test
  fun readFromUrl_rejectsBrokenMixes() = runTest {
    val repository = presetRepository(this)
    listOf("", "null", "3", """{"rain":5}""", """{"rain":-0.1}""", """{"rain":null}""", """{"rain":"NaN"}""").forEach {
      assertNull(it, repository.readFromUrl("hush://preset?v=1&n=test&s=${Uri.encode(it)}"))
    }

    val mix = Uri.encode("""{"rain":1.0}""")
    assertNull(repository.readFromUrl("hush://preset?v=1&n=test&s=$mix&p=${Uri.encode("""{"rain":null}""")}"))
    assertNotNull(repository.readFromUrl("hush://preset?v=1&n=test&s=$mix&p=null"))
  }

  @Test
  fun readFromUrl_normalisesSpeedsOfTheMix() = runTest {
    val url = "hush://preset?v=1&n=test&" +
      "s=${Uri.encode("""{"rain":1.0}""")}&" +
      "p=${Uri.encode("""{"rain":73,"wind":80}""")}"

    assertEquals(sortedMapOf("rain" to 75), presetRepository(this).readFromUrl(url)?.soundSpeeds)
  }

  @Test
  fun writeAsUrl_carriesSpeeds() = runTest {
    val repository = presetRepository(this)
    val preset = Preset("test", sortedMapOf("rain" to 1F, "wind" to 0.5F), sortedMapOf("rain" to 60))
    val read = repository.readFromUrl(repository.writeAsUrl(preset))
    assertEquals(preset.mix, read?.mix)
    assertFalse("p=" in repository.writeAsUrl(Preset("test", preset.soundStates)))
  }

  @Test
  fun writeAsUrl() = runTest {
    val index = presetDtos.indices.random()
    val dto = presetDtos[index]
    val urlV1 = "hush://preset?v=1&" +
      "n=${Uri.encode(dto.name)}&" +
      "s=${Uri.encode(dto.soundStatesJson)}"

    val repository = presetRepository(this)
    assertEquals(urlV1, repository.writeAsUrl(presets[index]))
  }

  private fun presetRepository(scope: TestScope): PresetRepository {
    return PresetRepository(
      appDb = mockk {
        every { presets() } returns presetDaoMock
        every { deviceTriggers() } returns deviceTriggerDaoMock
        val transactionLambda = slot<suspend () -> Unit>()
        coEvery { withTransaction(capture(transactionLambda)) } coAnswers { transactionLambda.captured.invoke() }
      },
      gson = gson,
      soundLibrary = SoundLibrary(flowOf(emptyList()), flowOf(emptyList()), scope.backgroundScope),
    )
  }
}
