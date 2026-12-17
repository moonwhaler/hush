package com.nordinary.hush.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.data.models.PresetDto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PresetDaoTest {

  private lateinit var appDb: AppDatabase
  private lateinit var presetDao: PresetDao

  private val presets = listOf(
    PresetDto(
      id = "test-preset-1",
      name = "test-name-1",
      sortOrder = 4,
      soundStatesJson = """{"crickets": 1.0, "water_stream": 0.32}""",
    ),
    PresetDto(
      id = "test-preset-2",
      name = "test-name-2",
      sortOrder = 3,
      soundStatesJson = """{"rain": 0.8, "thunder": 0.8}""",
    ),
    PresetDto(
      id = "test-preset-3",
      name = "test-name-3",
      sortOrder = 2,
      soundStatesJson = """{"seashore": 0.48, "wind_through_palm_trees": 0.52}""",
    ),
    PresetDto(
      id = "test-preset-4",
      name = "test-name-4",
      sortOrder = 1,
      soundStatesJson = """{"seagulls": 0.24, "soft_wind": 0.24}""",
    ),
    PresetDto(
      id = "test-preset-5",
      name = "test-name-5",
      sortOrder = 0,
      soundStatesJson = """{"campfire": 0.88, "night": 0.24, "wolves": 0.12}""",
    ),
  )

  private val ordered = presets.sortedBy { it.sortOrder }

  @Before
  fun setUp() {
    appDb = Room.inMemoryDatabaseBuilder(
      ApplicationProvider.getApplicationContext(),
      AppDatabase::class.java,
    ).build()
    presetDao = appDb.presets()
  }

  @After
  fun tearDown() {
    appDb.close()
  }

  @Test
  fun saveThenDelete() = runTest {
    presets.forEach { presetDao.save(it) }
    assertEquals(ordered, presetDao.list())

    val deleted = presets.random()
    presetDao.deleteById(deleted.id)
    assertNull(presetDao.getById(deleted.id))
    assertEquals(ordered - deleted, presetDao.list())

    presetDao.deleteAll()
    assertTrue(presetDao.list().isEmpty())
    presets.forEach { assertNull(presetDao.getById(it.id)) }
  }

  @Test
  fun saveThenGet() = runTest {
    presets.forEach { presetDao.save(it) }
    presets.forEach { assertEquals(it, presetDao.getById(it.id)) }
    presets.forEach {
      assertEquals(it, presetDao.getByMixJsonFlow(it.soundStatesJson, it.soundSpeedsJson).firstOrNull())
    }

    assertEquals(ordered[1], presetDao.getNext(ordered[0].sortOrder))
    assertNull(presetDao.getNext(ordered[4].sortOrder))
    assertEquals(ordered[3], presetDao.getNext(ordered[2].sortOrder))

    assertNull(presetDao.getPrevious(ordered[0].sortOrder))
    assertEquals(ordered[3], presetDao.getPrevious(ordered[4].sortOrder))
    assertEquals(ordered[1], presetDao.getPrevious(ordered[2].sortOrder))

    assertEquals(ordered[0], presetDao.getFirst())
    assertEquals(ordered[4], presetDao.getLast())
    assertEquals(4, presetDao.maxSortOrder())
  }

  @Test
  fun saveThenList() = runTest {
    presets.forEach { presetDao.save(it) }
    assertEquals(ordered, presetDao.list())
    assertEquals(ordered, presetDao.listFlow().first())
  }

  @Test
  fun setSortOrderAndMix() = runTest {
    presets.forEach { presetDao.save(it) }
    presetDao.setSortOrder(ordered[0].id, 10)
    presetDao.setMix(ordered[1].id, """{"rain":0.5}""", """{"rain":75}""")

    assertEquals(ordered.drop(1).map { it.id } + ordered[0].id, presetDao.list().map { it.id })
    assertEquals(
      ordered[1].copy(soundStatesJson = """{"rain":0.5}""", soundSpeedsJson = """{"rain":75}"""),
      presetDao.getById(ordered[1].id),
    )
  }

  @Test
  fun saveThenCountByName() = runTest {
    presets.forEach { presetDao.save(it) }
    val random = presets.random()
    assertEquals(1, presetDao.countByName(random.name))
    assertEquals(0, presetDao.countByName("does not exist"))
  }
}
