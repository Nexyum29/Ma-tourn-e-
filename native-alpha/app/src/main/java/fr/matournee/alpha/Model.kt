package fr.matournee.alpha

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
internal data class Candidate(val point: GeoPoint, val name: String, val isPro: Boolean = false, val approximate: Boolean = false, val nameOnly: String = "", val localLabel: String = "", val searchAliases:String="", val identityNames:List<String> = emptyList(), val osmSource:Boolean = localLabel=="OpenStreetMap")
internal data class GpsFix(val point: GeoPoint, val accuracy: Float, val elapsedNanos: Long, val speed: Float? = null, val bearing: Float? = null)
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
    val status: String = "pending",
    val fromMinute: Int? = null,
    val toMinute: Int? = null,
    val serviceMinutes: Int? = null,
    @ColumnInfo(defaultValue = "0") val lunchClosed: Boolean = false
) {
    @get:Ignore val point get() = GeoPoint(latitude, longitude)
    @get:Ignore val mapColor get() = color
}

@Entity(tableName = "archives")
internal data class TourArchive(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long, val delivered: Int, val absent: Int, val remaining: Int, val details: String
)

@Entity(tableName = "cloud_record")
internal data class CloudRecord(@PrimaryKey val id:Int=1,val revision:Long=0,val fingerprint:String="",val legacyRevision:Long=0,val pendingSettings:String?=null)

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
    @Query("UPDATE stops SET fromMinute=:from, toMinute=:to, serviceMinutes=:service, lunchClosed=:lunch WHERE id=:id")
    abstract suspend fun constraints(id: Long, from: Int?, to: Int?, service: Int?, lunch: Boolean)
    @Query("UPDATE stops SET status=:status WHERE id=:id AND status='pending'")
    abstract suspend fun mark(id: Long, status: String): Int
    @Query("UPDATE stops SET status='pending' WHERE id=:id AND status!='pending'")
    abstract suspend fun undo(id: Long)
    @Query("UPDATE stops SET position=:position WHERE id=:id")
    abstract suspend fun position(id: Long, position: Int)
    @Query("SELECT * FROM stops ORDER BY position, id")
    abstract suspend fun snapshot(): List<StopEntity>
    @Transaction
    open suspend fun setOrder(expected: List<Long>, ordered: List<Long>) {
        val current = snapshot()
        val pending = current.filter { it.status == "pending" }.map { it.id }
        check(pending == expected && ordered.size == expected.size && ordered.toSet() == expected.toSet())
        val processed = current.filter { it.status != "pending" }.map { it.id }
        (processed + ordered).forEachIndexed { index, id -> position(id, index) }
    }
    /** Manual reorder keeps completed slots and their relative order intact. */
    @Transaction
    open suspend fun setManualOrder(expected:List<Long>,ordered:List<Long>){
        val current=snapshot()
        check(current.filter{it.status=="pending"}.map{it.id}==expected&&ordered.size==expected.size&&ordered.toSet()==expected.toSet())
        var next=0
        current.forEachIndexed{i,row->position(if(row.status=="pending")ordered[next++]else row.id,i)}
    }
    @Query("SELECT * FROM archives ORDER BY createdAt DESC")
    abstract fun history(): Flow<List<TourArchive>>
    @Insert abstract suspend fun addArchive(archive: TourArchive): Long
    @Query("DELETE FROM stops")
    abstract suspend fun clearStops()
    @Query("SELECT * FROM archives ORDER BY createdAt DESC, id DESC")
    abstract suspend fun archiveSnapshot():List<TourArchive>
    @Query("DELETE FROM archives") abstract suspend fun clearArchives()
    @Query("SELECT * FROM cloud_record WHERE id=1") abstract suspend fun cloudRecord():CloudRecord?
    @Insert(onConflict=OnConflictStrategy.REPLACE) abstract suspend fun recordCloud(record:CloudRecord)
    @Query("UPDATE cloud_record SET pendingSettings=NULL WHERE id=1") abstract suspend fun finishCloudSettings()
    @Transaction
    open suspend fun cloudRows():Pair<List<StopEntity>,List<TourArchive>> = snapshot() to archiveSnapshot()
    @Transaction
    open suspend fun restoreCloud(rows:List<StopEntity>,trips:List<TourArchive>,record:CloudRecord){
        clearStops();clearArchives()
        rows.forEachIndexed{i,row->insert(row.copy(id=0,position=i))}
        // Insert oldest first to preserve deterministic history order for equal timestamps.
        trips.asReversed().forEach{addArchive(it.copy(id=0))}
        recordCloud(record)
    }
    @Transaction
    open suspend fun archive() {
        val all = snapshot()
        if (all.isEmpty()) return
        val details = org.json.JSONArray()
        for (s in all) details.put(org.json.JSONObject().put("label",s.label).put("status",s.status)
            .put("kind",s.kind).put("lat",s.latitude).put("lon",s.longitude).put("color",s.color).put("priority",s.priority)
            .put("from",s.fromMinute?:org.json.JSONObject.NULL).put("to",s.toMinute?:org.json.JSONObject.NULL)
            .put("service",s.serviceMinutes?:org.json.JSONObject.NULL).put("lunch",s.lunchClosed))
        addArchive(TourArchive(createdAt = System.currentTimeMillis(),
            delivered = all.count { it.status == "delivered" },
            absent = all.count { it.status == "absent" },
            remaining = all.count { it.status == "pending" }, details = details.toString()))
        clearStops()
    }
    @Transaction
    open suspend fun reuseArchive(id:Long,archiveCurrent:Boolean=false){
        val row=archiveSnapshot().firstOrNull{it.id==id}?:error("Tournée introuvable")
        // Validate the entire target before moving the current tour.
        val restored=ArchiveReuse.parse(row.details)
        if(count()>0){check(archiveCurrent){"Confirme la clôture de la tournée en cours."};archive()}
        restored.forEachIndexed{i,stop->insert(stop.copy(id=0,position=i,status="pending"))}
    }
    @Query("DELETE FROM stops WHERE id=:id")
    abstract suspend fun delete(id: Long)
    @Transaction
    open suspend fun add(candidate: Candidate, color:String=DELIVERY_GREEN): Long {
        require(color in STOP_COLORS)
        require(candidate.point.valid)
        check(count() < MAX_STOPS) { "Limite de 150 arrêts atteinte" }
        return insert(StopEntity(position = maxPosition() + 1,
            latitude = candidate.point.latitude, longitude = candidate.point.longitude,
            label = candidate.name.trim().ifEmpty { candidate.point.label() }.take(240),color=color))
    }
}

@Database(entities = [StopEntity::class, TourArchive::class,CloudRecord::class], version = 3, exportSchema = true)
internal abstract class HentDatabase : RoomDatabase() {
    abstract fun stops(): StopDao
    companion object {
        private val instances = mutableMapOf<String,HentDatabase>()
        internal val MIGRATION_1_2 = object : Migration(1,2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stops ADD COLUMN fromMinute INTEGER")
                db.execSQL("ALTER TABLE stops ADD COLUMN toMinute INTEGER")
                db.execSQL("ALTER TABLE stops ADD COLUMN serviceMinutes INTEGER")
                db.execSQL("ALTER TABLE stops ADD COLUMN lunchClosed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS archives (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, createdAt INTEGER NOT NULL, delivered INTEGER NOT NULL, absent INTEGER NOT NULL, remaining INTEGER NOT NULL, details TEXT NOT NULL)")
            }
        }
        internal val MIGRATION_2_3 = object : Migration(2,3) {
            override fun migrate(db:SupportSQLiteDatabase){db.execSQL("CREATE TABLE IF NOT EXISTS cloud_record (id INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL, fingerprint TEXT NOT NULL, legacyRevision INTEGER NOT NULL, pendingSettings TEXT)")}
        }
        fun get(context:Context,scope:String="guest"):HentDatabase = synchronized(this){
            require(scope=="guest"||scope.matches(Regex("[a-f0-9]{64}")))
            instances.getOrPut(scope){Room.databaseBuilder(context.applicationContext,HentDatabase::class.java,if(scope=="guest")"hent-native-alpha.db" else "hent-native-$scope.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3).build()}
        }
    }
}

