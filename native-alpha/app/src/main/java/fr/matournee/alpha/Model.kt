package fr.matournee.alpha

import androidx.room.*
import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.util.Locale

internal const val MAX_STOPS = 150
internal const val DELIVERY_GREEN = "#218556"
internal const val PICKUP_COLOR = "#D49B15"
internal val STOP_COLORS = listOf("#2863C8", DELIVERY_GREEN, "#B87925", "#805AB1", "#CB4442", "#137E83",
    "#65768A", "#DB438D", "#45349B", "#8B6049", "#6F8F27", "#1597B4")

internal data class GeoPoint(val latitude: Double, val longitude: Double) {
    val valid get() = latitude.isFinite() && longitude.isFinite() && latitude in -85.0..85.0 && longitude in -180.0..180.0
    fun label() = String.format(Locale.FRANCE, "%.5f · %.5f", latitude, longitude)
}
internal data class Candidate(val point: GeoPoint, val name: String, val isPro: Boolean = false)
internal data class GpsFix(val point: GeoPoint, val accuracy: Float, val elapsedNanos: Long)
internal data class CameraState(val latitude: Double, val longitude: Double, val zoom: Double)

@Entity(tableName = "stops")
internal data class StopEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val position: Int,
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val kind: String = "delivery",
    val color: String = DELIVERY_GREEN,
    val priority: String = "auto",
    val status: String = "pending"
) {
    @get:Ignore val point get() = GeoPoint(latitude, longitude)
    @get:Ignore val mapColor get() = if (kind == "pickup") PICKUP_COLOR else color
}

@Dao
internal abstract class StopDao {
    @Query("SELECT * FROM stops ORDER BY position, id")
    abstract fun observe(): Flow<List<StopEntity>>
    @Query("SELECT COUNT(*) FROM stops")
    abstract suspend fun count(): Int
    @Query("SELECT COALESCE(MAX(position), -1) FROM stops")
    abstract suspend fun maxPosition(): Int
    @Insert abstract suspend fun insert(stop: StopEntity): Long
    @Query("UPDATE stops SET kind=:kind WHERE id=:id")
    abstract suspend fun setKind(id: Long, kind: String)
    @Query("UPDATE stops SET color=:color WHERE id=:id")
    abstract suspend fun setColor(id: Long, color: String)
    @Query("UPDATE stops SET priority=:priority WHERE id=:id")
    abstract suspend fun setPriority(id: Long, priority: String)
    @Query("DELETE FROM stops WHERE id=:id")
    abstract suspend fun delete(id: Long)
    @Transaction
    open suspend fun add(candidate: Candidate): Long {
        require(candidate.point.valid)
        check(count() < MAX_STOPS) { "Limite de 150 arrêts atteinte" }
        return insert(StopEntity(position = maxPosition() + 1,
            latitude = candidate.point.latitude, longitude = candidate.point.longitude,
            label = candidate.name.trim().ifEmpty { candidate.point.label() }.take(240)))
    }
}

@Database(entities = [StopEntity::class], version = 1, exportSchema = true)
internal abstract class HentDatabase : RoomDatabase() {
    abstract fun stops(): StopDao
    companion object {
        @Volatile private var instance: HentDatabase? = null
        fun get(context: Context): HentDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, HentDatabase::class.java, "hent-native-alpha.db")
                .build().also { instance = it }
        }
    }
}
