package com.nordinary.hush.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nordinary.hush.data.models.DeviceTriggerDto
import kotlinx.coroutines.flow.Flow

@Dao
abstract class DeviceTriggerDao {

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  abstract suspend fun save(trigger: DeviceTriggerDto)

  @Query("DELETE FROM device_trigger WHERE address = :address")
  abstract suspend fun delete(address: String)

  @Query("DELETE FROM device_trigger WHERE preset_id = :presetId")
  abstract suspend fun deleteByPreset(presetId: String)

  @Query("DELETE FROM device_trigger")
  abstract suspend fun deleteAll()

  @Query("SELECT * FROM device_trigger WHERE address = :address")
  abstract suspend fun get(address: String): DeviceTriggerDto?

  @Query("SELECT * FROM device_trigger ORDER BY name COLLATE NOCASE")
  abstract suspend fun list(): List<DeviceTriggerDto>

  @Query("SELECT * FROM device_trigger ORDER BY name COLLATE NOCASE")
  abstract fun listFlow(): Flow<List<DeviceTriggerDto>>
}
