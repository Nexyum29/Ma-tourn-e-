package fr.matournee.alpha

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {
    @Test fun v1StopsSurviveAndOperationsAreAtomic() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val name="migration-${UUID.randomUUID()}.db"
        val path=context.getDatabasePath(name);path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path,null).use { sql->
            sql.execSQL("CREATE TABLE stops (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, position INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, label TEXT NOT NULL, kind TEXT NOT NULL, color TEXT NOT NULL, priority TEXT NOT NULL, status TEXT NOT NULL)")
            sql.execSQL("INSERT INTO stops (position,latitude,longitude,label,kind,color,priority,status) VALUES (0,48.58,-3.83,'Test v1','delivery','#218556','auto','pending')")
            sql.version=1
        }
        val db=Room.databaseBuilder(context,HentDatabase::class.java,name).addMigrations(HentDatabase.MIGRATION_1_2,HentDatabase.MIGRATION_2_3).build()
        try {
            val dao=db.stops();val original=dao.snapshot().single()
            assertEquals("Test v1",original.label);assertNull(original.fromMinute);assertFalse(original.lunchClosed)
            val added=dao.add(Candidate(GeoPoint(48.59,-3.83),"Test v2"))
            dao.setOrder(listOf(original.id,added),listOf(added,original.id))
            assertEquals(listOf(added,original.id),dao.snapshot().map{it.id})
            dao.constraints(original.id,480,600,4,true)
            assertTrue(dao.snapshot().last().lunchClosed)
            assertEquals(1,dao.mark(added,"delivered"))
            assertEquals(0,dao.mark(added,"absent"))
            dao.archive()
            assertTrue(dao.snapshot().isEmpty())
            val archive=dao.history().first()
            assertEquals(1,archive.size);assertEquals(1,archive[0].delivered);assertEquals(1,archive[0].remaining)
            val recent=LocalPlaces.suggestions(emptyList(),archive,"",null,emptySet(),"all")
            assertEquals("Test v2",recent.single().name)
            val favorite=Candidate(original.point,original.label,localLabel="Favori")
            val restored=LocalPlaces.decode(org.json.JSONArray(LocalPlaces.encode(listOf(favorite))))
            assertEquals(favorite,restored.single())
            assertEquals("Favori",LocalPlaces.suggestions(restored,archive,"",null,emptySet(),"all").first().localLabel)
        }finally{db.close();context.deleteDatabase(name)}
    }
}
