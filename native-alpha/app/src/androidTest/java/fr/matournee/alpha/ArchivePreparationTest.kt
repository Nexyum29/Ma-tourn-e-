package fr.matournee.alpha

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArchivePreparationTest {
    @Test fun restoredArchiveIsObservedBeforePreparation()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,HentDatabase::class.java).build()
        try {
            val dao=db.stops()
            repeat(27){i->
                dao.insert(StopEntity(position=i,latitude=48.58+i*.0002,longitude=-3.83,label="Client $i",
                    priority=if(i==0)"first" else "auto",status=if(i==0)"delivered" else "pending",serviceMinutes=3))
            }
            dao.archive()
            assertTrue(dao.snapshot().isEmpty())
            val archive=dao.archiveSnapshot().single()
            dao.reuseArchive(archive.id,false)
            val snapshot=dao.snapshot()
            val observed=withTimeout(5000L){dao.observe().first{it.map{r->r.id}==snapshot.map{r->r.id}}}
            assertEquals(27,observed.size)
            assertTrue(observed.all{it.status=="pending"&&it.serviceMinutes==3})
            assertEquals("first",observed.first().priority)
            val now=100_000L
            assertEquals(PreparationLaunchPolicy.Decision.START,
                PreparationLaunchPolicy.decide(true,false,0L,now,now,0L,true))
            assertEquals(snapshot,dao.snapshot())
            assertEquals(archive.id,dao.archiveSnapshot().single().id)
        }finally{db.close()}
    }
}
