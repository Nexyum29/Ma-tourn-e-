package fr.matournee.alpha

import kotlin.math.*

/** Only verified road portions of the last explicitly optimized tour. Unlike
 * the planning display, marking a client delivered does not remove these legs. */
internal data class ForecastLeg(val from:GeoPoint,val to:GeoPoint,val seconds:Double)
internal data class NavigationForecast(val legs:Map<Pair<Long,Long>,ForecastLeg>){
    companion object{
        fun from(order:List<Long>,rows:List<StopEntity>,route:RoadRoute):NavigationForecast{
            val byId=rows.associateBy{it.id}
            val legs=order.zipWithNext().mapIndexedNotNull{i,(a,b)->
                val from=byId[a]?.point?:return@mapIndexedNotNull null
                val to=byId[b]?.point?:return@mapIndexedNotNull null
                // Leg zero starts at the optimization origin; leg i+1 connects clients i and i+1.
                val seconds=route.legs.getOrNull(i+1)?.seconds?.takeIf{it.isFinite()&&it>=0}?:return@mapIndexedNotNull null
                (a to b) to ForecastLeg(from,to,seconds)
            }.toMap()
            return NavigationForecast(legs)
        }
    }
    fun seconds(from:StopEntity,to:StopEntity):Double?{
        val leg=legs[from.id to to.id]?:return null
        return leg.seconds.takeIf{leg.from==from.point&&leg.to==to.point}
    }
}
internal data class ArrivalEstimate(val minute:Double,val late:Boolean)
internal object NavigationArrivals{
    fun remaining(g:Guidance):Double?{
        val progress=g.progress?:return null
        val route=g.route?:return null
        return (g.estimatedSeconds?:progress.providerRemainingSeconds?:
            if(route.distance>0)route.seconds*(progress.remaining/route.distance).coerceIn(0.0,1.0)else if(route.distance==0.0)0.0 else null)
            ?.takeIf{it.isFinite()&&it>=0}
    }
    fun predict(rows:List<StopEntity>,target:Long,seconds:Double?,now:Double,defaultService:Int,forecast:NavigationForecast?):Map<Long,ArrivalEstimate>{
        if(seconds==null||!seconds.isFinite()||seconds<0||!now.isFinite())return emptyMap()
        val pending=rows.filter{it.status=="pending"}
        if(pending.firstOrNull()?.id!=target)return emptyMap()
        val arrivals=linkedMapOf<Long,ArrivalEstimate>()
        var time=now+seconds/60.0
        for((i,stop)in pending.withIndex()){
            if(i>0){
                val next=forecast?.seconds(pending[i-1],stop)?:break
                time+=next/60.0
            }
            val work=WorkStop(stop.point,stop.fromMinute,stop.toMinute,stop.serviceMinutes?:defaultService,stop.lunchClosed)
            val serviceAt=TourEngine.serviceAt(time,work)
            arrivals[stop.id]=ArrivalEstimate(time,serviceAt>(work.latest?.toDouble()?:serviceAt)+1e-6)
            time=serviceAt+work.service
        }
        return arrivals
    }
}

/** Comparison of the provider durations from the same route calculation,
 * not a comparison of the active remaining time to an entire other route. */
internal object AlternativeBadges{
    fun label(active:RoadRoute,other:RoadRoute):String?{
        if(!active.seconds.isFinite()||active.seconds<0||!other.seconds.isFinite()||other.seconds<0)return null
        val delta=((other.seconds-active.seconds)/60.0).roundToInt()
        return when{delta==0->"Même durée";delta>0->"+$delta min";else->"−${-delta} min"}
    }
    data class Badge(val index:Int,val label:String,val faster:Boolean,val anchors:List<GeoPoint>)
    private fun sample(points:List<GeoPoint>,cap:Int):List<GeoPoint>{
        if(points.size<=cap)return points
        return List(cap){i->points[(i.toLong()*(points.size-1)/(cap-1)).toInt()]}
    }
    private fun cross(p:GeoPoint,a:GeoPoint,b:GeoPoint):Double{
        val sy=111_195.0;val sx=sy*cos(Math.toRadians(p.latitude))
        val ax=(a.longitude-p.longitude)*sx;val ay=(a.latitude-p.latitude)*sy
        val dx=(b.longitude-a.longitude)*sx;val dy=(b.latitude-a.latitude)*sy
        val den=dx*dx+dy*dy;val f=if(den<.001)0.0 else (-(ax*dx+ay*dy)/den).coerceIn(0.0,1.0)
        return hypot(ax+f*dx,ay+f*dy)
    }
    fun badges(routes:List<RoadRoute>,selected:Int):List<Badge>{
        val active=routes.getOrNull(selected)?:return emptyList()
        val primary=sample(active.points,160)
        if(primary.size<2)return emptyList()
        val segments=primary.zipWithNext()
        return routes.mapIndexedNotNull{i,r->
            if(i==selected||r.points.size<2)return@mapIndexedNotNull null
            val label=label(active,r)?:return@mapIndexedNotNull null
            // Use only anchors on visibly different portions of the alternative.
            // Midpoints retain candidates even for sparsely encoded road lines.
            val count=minOf(r.points.size,80)
            val indices=List(count){j->(j.toLong()*(r.points.size-1)/(count-1)).toInt()}
            val candidates=indices.flatMap{j->
                val a=r.points[j]
                val b=r.points.getOrNull(j+1)
                listOfNotNull(a,b?.let{GeoPoint((a.latitude+it.latitude)/2,(a.longitude+it.longitude)/2)})
            }.filter{p->segments.minOf{(a,b)->cross(p,a,b)}>=45.0}
            // Confirm the bounded candidate set against actual segments; sampling can cut corners.
            val anchors=sample(candidates,16).filter{p->
                val latPad=45.0/111195.0
                val lonPad=latPad/cos(Math.toRadians(p.latitude)).coerceAtLeast(.08)
                (0 until active.points.lastIndex).none{j->
                    val a=active.points[j];val b=active.points[j+1]
                    p.latitude>=minOf(a.latitude,b.latitude)-latPad&&p.latitude<=maxOf(a.latitude,b.latitude)+latPad&&
                    p.longitude>=minOf(a.longitude,b.longitude)-lonPad&&p.longitude<=maxOf(a.longitude,b.longitude)+lonPad&&cross(p,a,b)<45.0
                }
            }
            if(anchors.isEmpty())return@mapIndexedNotNull null
            Badge(i,label,label.startsWith("−"),anchors)
        }
    }
}
