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
    @Test fun manualReorderAndArchiveReusePreserveStops()=runBlocking{
        val context=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(context,HentDatabase::class.java).build()
        try{
            val dao=db.stops()
            val a=dao.add(Candidate(GeoPoint(48.58,-3.83),"A"),"#DB438D")
            val b=dao.add(Candidate(GeoPoint(48.59,-3.83),"B"))
            val c=dao.add(Candidate(GeoPoint(48.60,-3.83),"C"))
            dao.mark(b,"delivered")
            dao.constraints(a,480,600,4,true);dao.setKind(a,"pickup");dao.setPriority(a,"first")
            dao.setManualOrder(listOf(a,c),listOf(c,a))
            assertEquals(listOf(c,b,a),dao.snapshot().map{it.id})
            dao.archive()
            val archive=dao.history().first().single()
            dao.reuseArchive(archive.id)
            val reused=dao.snapshot()
            assertEquals(listOf("C","B","A"),reused.map{it.label})
            assertTrue(reused.all{it.status=="pending"})
            assertEquals("pickup",reused.last().kind)
            assertEquals("#DB438D",reused.last().color)
            assertEquals("first",reused.last().priority)
            assertEquals(4,reused.last().serviceMinutes)
            assertTrue(reused.last().lunchClosed)
            assertEquals(1,dao.history().first().size)
            try{dao.reuseArchive(archive.id);fail("Current tour should require confirmation")}catch(_:IllegalStateException){}
            assertEquals(reused.map{it.id},dao.snapshot().map{it.id})
            dao.reuseArchive(archive.id,archiveCurrent=true)
            assertEquals(listOf("C","B","A"),dao.snapshot().map{it.label})
            assertEquals(2,dao.history().first().size)
        }finally{db.close()}
    }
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
