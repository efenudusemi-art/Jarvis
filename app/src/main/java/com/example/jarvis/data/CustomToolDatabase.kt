package com.example.jarvis.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "custom_tools")
data class CustomToolEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val parametersHint: String,
    val code: String,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Dao
interface CustomToolDao {
    @Query("SELECT * FROM custom_tools ORDER BY createdAtMs DESC")
    fun observeAllTools(): Flow<List<CustomToolEntity>>

    @Query("SELECT * FROM custom_tools ORDER BY createdAtMs DESC")
    suspend fun getAllToolsOnce(): List<CustomToolEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTool(tool: CustomToolEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tools: List<CustomToolEntity>)

    @Query("UPDATE custom_tools SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM custom_tools WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM custom_tools WHERE LOWER(name) = LOWER(:name)")
    suspend fun deleteByName(name: String)
}

@Database(entities = [CustomToolEntity::class], version = 1, exportSchema = false)
abstract class JarvisDatabase : RoomDatabase() {
    abstract fun customToolDao(): CustomToolDao

    companion object {
        @Volatile
        private var instance: JarvisDatabase? = null

        fun getInstance(context: Context): JarvisDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    JarvisDatabase::class.java,
                    "jarvis_tools.db",
                ).build().also { instance = it }
            }
    }
}

class CustomToolRepository(private val dao: CustomToolDao) {
    val allTools: Flow<List<CustomTool>> = dao.observeAllTools().map { entities ->
        entities.map { it.toModel() }
    }

    suspend fun getAllOnce(): List<CustomTool> = dao.getAllToolsOnce().map { it.toModel() }

    suspend fun saveTool(tool: CustomTool) {
        dao.deleteByName(tool.name)
        dao.upsertTool(tool.toEntity())
    }

    suspend fun migrateIfEmpty(legacyTools: List<CustomTool>) {
        if (legacyTools.isNotEmpty() && dao.getAllToolsOnce().isEmpty()) {
            dao.upsertAll(legacyTools.map { it.toEntity() })
        }
    }

    suspend fun setEnabled(toolId: String, enabled: Boolean) {
        dao.setEnabled(toolId, enabled)
    }

    suspend fun delete(toolId: String) {
        dao.deleteById(toolId)
    }

    private fun CustomToolEntity.toModel() = CustomTool(
        id = id,
        name = name,
        description = description,
        parametersHint = parametersHint,
        code = code,
        enabled = enabled,
        createdAtMs = createdAtMs,
    )

    private fun CustomTool.toEntity() = CustomToolEntity(
        id = id,
        name = name,
        description = description,
        parametersHint = parametersHint,
        code = code,
        enabled = enabled,
        createdAtMs = createdAtMs,
    )
}
