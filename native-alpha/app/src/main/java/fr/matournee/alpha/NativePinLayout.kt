package fr.matournee.alpha

/** Stable screen offsets only for EXACT duplicate coordinates. Independent
 * of camera projection, zoom, list order and selected stop. */
internal data class NativePinOffset(val x:Float,val y:Float)
internal object NativePinLayout{
    fun offsets(rows:List<StopEntity>):Map<Long,NativePinOffset>{
        val result=linkedMapOf<Long,NativePinOffset>()
        rows.groupBy{it.point}.values.forEach{same->
            same.sortedBy{it.id}.forEachIndexed{i,stop->
                // Slot zero remains at the measured point. Subsequent icons
                // fan in stable rows rather than changing slots on every frame.
                val slot=i%15
                val band=if(slot==0)0 else (slot-1)/6+1
                val col=if(slot==0)0 else ((slot-1)%6)/2+1
                val sign=if(slot%2==1)-1 else 1
                result[stop.id]=NativePinOffset(if(slot==0)0f else sign*col*22f,-(band-1).coerceAtLeast(0)*24f)
            }
        }
        return result
    }
}
