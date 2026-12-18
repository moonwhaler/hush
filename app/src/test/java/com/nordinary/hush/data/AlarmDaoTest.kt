package com.nordinary.hush.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nordinary.hush.data.models.AlarmDto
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
class AlarmDaoTest {

  private lateinit var appDb: AppDatabase
  private lateinit var alarmDao: AlarmDao

  @Before
  fun setUp() {
    appDb = Room.inMemoryDatabaseBuilder(
      ApplicationProvider.getApplicationContext(),
      AppDatabase::class.java,
    ).build()

    alarmDao = appDb.alarms()
  }

  @After
  fun tearDown() {
    appDb.close()
  }

  @Test
  fun saveThenGetByIdAndDeleteById() = runTest {
    val alarm1 = buildAlarm(id = 1, minuteOfDay = 120, weeklySchedule = 0, isEnabled = false)
    val alarm2 = buildAlarm(id = 2, minuteOfDay = 240, weeklySchedule = 1, isEnabled = true)
    alarmDao.save(alarm1)
    alarmDao.save(alarm2)
    assertEquals(alarm1, alarmDao.getById(alarm1.id))
    assertEquals(alarm2, alarmDao.getById(alarm2.id))

    alarmDao.deleteById(alarm1.id)
    assertNull(alarmDao.getById(alarm1.id))
    assertNotNull(alarmDao.getById(alarm2.id))
  }

  @Test
  fun saveThenListScheduled() = runTest {
    val alarm1 = buildAlarm(id = 1, minuteOfDay = 120, weeklySchedule = 0, isEnabled = false)
    val alarm2 = buildAlarm(id = 2, minuteOfDay = 240, weeklySchedule = 1, isEnabled = true)
    val alarm3 = alarm1.copy(id = 3, minuteOfDay = 360, snoozedUntilMillis = 1000)
    alarmDao.save(alarm1)
    alarmDao.save(alarm2)
    alarmDao.save(alarm3)

    assertEquals(listOf(alarm2, alarm3), alarmDao.listScheduled())
  }

  @Test
  fun saveThenListFlow() = runTest {
    val alarm1 = buildAlarm(id = 1, minuteOfDay = 240, weeklySchedule = 0, isEnabled = false)
    val alarm2 = buildAlarm(id = 2, minuteOfDay = 120, weeklySchedule = 1, isEnabled = true)
    alarmDao.save(alarm1)
    alarmDao.save(alarm2)

    assertEquals(listOf(alarm2, alarm1), alarmDao.listFlow().first())
  }

  private fun buildAlarm(
    id: Int,
    minuteOfDay: Int,
    weeklySchedule: Int,
    isEnabled: Boolean,
  ): AlarmDto {
    return AlarmDto(
      id = id,
      label = null,
      minuteOfDay = minuteOfDay,
      isEnabled = isEnabled,
      weeklySchedule = weeklySchedule,
      vibrate = true,
      presetId = null,
    )
  }
}
