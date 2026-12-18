package com.nordinary.hush.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nordinary.hush.data.models.AlarmDto
import kotlinx.coroutines.flow.Flow

@Dao
abstract class AlarmDao {

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  abstract suspend fun save(alarm: AlarmDto): Long

  @Query("DELETE FROM alarm WHERE id = :alarmId")
  abstract suspend fun deleteById(alarmId: Int)

  @Query("SELECT * FROM alarm WHERE id = :alarmId")
  abstract suspend fun getById(alarmId: Int): AlarmDto?

  /**
   * @return the alarms that still have to ring: the enabled and the snoozed ones.
   */
  @Query("SELECT * FROM alarm WHERE isEnabled = 1 OR snoozedUntilMillis IS NOT NULL ORDER BY minuteOfDay ASC")
  abstract suspend fun listScheduled(): List<AlarmDto>

  @Query("SELECT * FROM alarm ORDER BY minuteOfDay ASC")
  abstract suspend fun list(): List<AlarmDto>

  @Query("SELECT * FROM alarm ORDER BY minuteOfDay ASC")
  abstract fun listFlow(): Flow<List<AlarmDto>>
}
