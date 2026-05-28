package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.eumeter.app.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: TagEntity): Long

    @Query("DELETE FROM tag_list WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM tag_list WHERE name = :name")
    suspend fun deleteByName(name: String)

    @Query("UPDATE tag_list SET name = :newName WHERE name = :oldName")
    suspend fun renameTag(oldName: String, newName: String)

    @Query("SELECT * FROM tag_list ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TagEntity>>
}
