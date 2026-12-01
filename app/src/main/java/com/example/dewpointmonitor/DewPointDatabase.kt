package com.example.dewpointmonitor

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

enum class Trend {
    IN_AUMENTO, // Delta > +0.3°C
    STABILE,    // Delta tra -0.3°C e +0.3°C
    IN_CALO     // Delta < -0.3°C
}

@Entity(tableName = "dew_point_readings")
data class DewPointReading(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val averageDewPoint: Double,
    val temperature: Double,
    val sourcesDetail: String,
    val deltaFromPrevious: Double,
    val trend: Trend
)

@Dao
interface DewPointDao {
    @Insert
    suspend fun insert(reading: DewPointReading)

    @Query("SELECT * FROM dew_point_readings ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLastReading(): DewPointReading?

    @Query("SELECT * FROM dew_point_readings ORDER BY timestamp DESC LIMIT 40")
    fun observeRecentReadings(): Flow<List<DewPointReading>>
}

@Database(entities = [DewPointReading::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dewPointDao(): DewPointDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dewpoint_monitor.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
