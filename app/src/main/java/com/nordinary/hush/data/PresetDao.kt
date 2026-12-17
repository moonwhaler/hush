package com.nordinary.hush.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nordinary.hush.data.models.PresetDto
import kotlinx.coroutines.flow.Flow

@Dao
abstract class PresetDao {

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  abstract suspend fun save(preset: PresetDto)

  @Query("DELETE FROM preset WHERE id = :presetId")
  abstract suspend fun deleteById(presetId: String)

  @Query("DELETE FROM preset")
  abstract suspend fun deleteAll()

  @Query("SELECT * FROM preset WHERE id = :presetId")
  abstract suspend fun getById(presetId: String): PresetDto?

  @Query("SELECT * FROM preset WHERE id = :presetId")
  abstract fun getByIdFlow(presetId: String): Flow<PresetDto?>

  @Query(
    "SELECT * FROM preset WHERE soundStatesJson = :soundStatesJson AND sound_speeds_json = :soundSpeedsJson " +
      "ORDER BY sort_order LIMIT 1",
  )
  abstract fun getByMixJsonFlow(soundStatesJson: String, soundSpeedsJson: String): Flow<PresetDto?>

  @Query("SELECT * FROM preset WHERE sort_order > :sortOrder ORDER BY sort_order ASC LIMIT 1")
  abstract suspend fun getNext(sortOrder: Int): PresetDto?

  @Query("SELECT * FROM preset WHERE sort_order < :sortOrder ORDER BY sort_order DESC LIMIT 1")
  abstract suspend fun getPrevious(sortOrder: Int): PresetDto?

  @Query("SELECT * FROM preset ORDER BY sort_order ASC LIMIT 1")
  abstract suspend fun getFirst(): PresetDto?

  @Query("SELECT * FROM preset ORDER BY sort_order DESC LIMIT 1")
  abstract suspend fun getLast(): PresetDto?

  @Query("SELECT * FROM preset ORDER BY sort_order")
  abstract suspend fun list(): List<PresetDto>

  @Query("SELECT * FROM preset ORDER BY sort_order")
  abstract fun listFlow(): Flow<List<PresetDto>>

  @Query("SELECT MAX(sort_order) FROM preset")
  abstract suspend fun maxSortOrder(): Int?

  @Query("UPDATE preset SET sort_order = :sortOrder WHERE id = :presetId")
  abstract suspend fun setSortOrder(presetId: String, sortOrder: Int)

  @Query(
    "UPDATE preset SET soundStatesJson = :soundStatesJson, sound_speeds_json = :soundSpeedsJson WHERE id = :presetId",
  )
  abstract suspend fun setMix(presetId: String, soundStatesJson: String, soundSpeedsJson: String)

  @Query("SELECT COUNT(*) FROM preset WHERE name = :name")
  abstract suspend fun countByName(name: String): Int
}
