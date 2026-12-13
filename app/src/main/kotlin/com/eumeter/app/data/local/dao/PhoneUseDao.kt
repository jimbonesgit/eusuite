package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.eumeter.app.data.local.entity.PhoneUseEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PhoneUseDao {
    /** Re-reads overlap: the same stretch twice is one row (unique kind/pkg/start). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<PhoneUseEntity>)

    @Query("SELECT * FROM phone_use WHERE kind = :kind AND pkg = :pkg ORDER BY `end`")
    fun observeFor(kind: String, pkg: String): Flow<List<PhoneUseEntity>>

    /** One metric's rows from [since] on: what its home tile reads, back to where the tile's own period begins (2026-12-08). */
    @Query("SELECT * FROM phone_use WHERE kind = :kind AND pkg = :pkg AND `end` >= :since ORDER BY `end`")
    fun observeForSince(kind: String, pkg: String, since: Long): Flow<List<PhoneUseEntity>>

    /** The recent rows only — what a home panel's period needs. */
    @Query("SELECT * FROM phone_use WHERE `end` >= :since")
    fun observeSince(since: Long): Flow<List<PhoneUseEntity>>

    @Query("SELECT * FROM phone_use WHERE start >= :from AND start < :to ORDER BY start")
    suspend fun startingBetween(from: Long, to: Long): List<PhoneUseEntity>

    @Query("SELECT MIN(start) FROM phone_use")
    suspend fun earliest(): Long?
}
