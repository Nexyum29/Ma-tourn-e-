package fr.matournee.alpha

import kotlin.math.*

internal fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
    val r = Math.PI / 180.0
    val dlat = (b.latitude - a.latitude) * r; val dlon = (b.longitude - a.longitude) * r
    val h = sin(dlat / 2).pow(2) + cos(a.latitude * r) * cos(b.latitude * r) * sin(dlon / 2).pow(2)
    return 6371000.0 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}
internal data class Visit(val index: Int, val arrival: Double, val serviceAt: Double, val end: Double, val late: Double)
internal data class Schedule(val visits: List<Visit>, val end: Double, val drive: Double, val wait: Double, val lateCount: Int, val lateMinutes: Double) {
    val feasible get() = end.isFinite()
}
internal data class WorkStop(
    val point: GeoPoint, val earliest: Int? = null, val latest: Int? = null,
    val service: Int = 2, val lunchClosed: Boolean = false, val priority: String = "auto",
    val zone: Int = 0
)
internal object TourEngine {
    internal fun rank(s: WorkStop) = s.zone * 3 + when(s.priority) { "first" -> 0; "last" -> 2; else -> 1 }
    internal fun serviceAt(arrival: Double, stop: WorkStop): Double {
        var t = max(arrival, stop.earliest?.toDouble() ?: arrival)
        if (stop.lunchClosed) {
            val noon = floor(t / 1440.0) * 1440.0 + 720.0
            if (t < noon + 120 && (t >= noon || t + stop.service > noon)) t = noon + 120
        }
        return t
    }
    fun evaluate(order: List<Int>, matrix: Array<DoubleArray>, stops: List<WorkStop>,
                 departure: Double, returnIndex: Int? = null, details: Boolean = true): Schedule {
        var t = departure; var prev = 0; var drive = 0.0; var wait = 0.0; var late = 0.0; var missed = 0
        val visits = if(details) ArrayList<Visit>(order.size) else null
        fun failed() = Schedule(emptyList(), Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0, Int.MAX_VALUE, Double.POSITIVE_INFINITY)
        for (i in order) {
            val d = matrix.getOrNull(prev)?.getOrNull(i + 1) ?: return failed()
            if (!d.isFinite() || d < 0) return failed()
            val stop = stops[i]; drive += d
            val arrival = t + d
            val at = serviceAt(arrival, stop)
            val lateness = max(0.0, at - (stop.latest?.toDouble() ?: at))
            if (lateness > 1e-6) { late += lateness; missed++ }
            wait += at - arrival
            t = at + stop.service
            visits?.add(Visit(i, arrival, at, t, lateness))
            prev = i + 1
        }
        if (returnIndex != null) {
            val d = matrix.getOrNull(prev)?.getOrNull(returnIndex) ?: return failed()
            if (!d.isFinite() || d < 0) return failed()
            t += d; drive += d
        }
        return Schedule(visits ?: emptyList(), t, drive, wait, missed, late)
    }
    internal fun better(a: Schedule, b: Schedule): Boolean {
        if (a.lateCount != b.lateCount) return a.lateCount < b.lateCount
        if (abs(a.lateMinutes - b.lateMinutes) > 1e-6) return a.lateMinutes < b.lateMinutes
        return a.end + a.drive * .1 < b.end + b.drive * .1 - 1e-6
    }
    /** Calibrate unmeasured links using actual tour legs. Known directions
     * retain their exact measured road time; the reverse direction is not assumed equal.
     * This is a proposal matrix, never used for the displayed final schedule. */
    fun refineEstimates(estimate:Array<DoubleArray>, measured:Array<DoubleArray>):Array<DoubleArray>{
        require(estimate.size==measured.size&&estimate.all{it.size==estimate.size}&&measured.all{it.size==estimate.size})
        val ratios=ArrayList<Double>()
        for(i in estimate.indices)for(j in estimate.indices){
            val e=estimate[i][j];val m=measured[i][j]
            if(e>=.5&&e.isFinite()&&m.isFinite()&&m>0)ratios.add(m/e)
        }
        ratios.sort()
        // The median prevents one bridge, detour or slow street from distorting all other links.
        val scale=(ratios.getOrNull(ratios.size/2)?:1.0).coerceIn(.65,2.0)
        return Array(estimate.size){i->DoubleArray(estimate.size){j->
            when{
                i==j->0.0
                measured[i][j].isFinite()->measured[i][j]
                else->estimate[i][j]*scale*1.12 // modest uncertainty margin for unverified links
            }
        }}
    }
    fun optimize(matrix: Array<DoubleArray>, stops: List<WorkStop>, departure: Double,
                 returnIndex: Int? = null, preferred:List<Int>?=null, check: () -> Unit = {}): List<Int> {
        if (stops.isEmpty()) return emptyList()
        val n = stops.size
        require(n <= MAX_STOPS && departure.isFinite())
        require(stops.all { it.point.valid && it.service in 0..180 && (it.earliest == null || it.earliest in 0..1439) && (it.latest == null || it.latest in 0..1439) })
        require(matrix.size > n && matrix.all { it.size == matrix.size })
        val ranks = stops.map(::rank)
        val ids = stops.indices.toList()
        fun grouped(o: List<Int>) = o.sortedBy { ranks[it] }
        fun score(o: List<Int>) = evaluate(o, matrix, stops, departure, returnIndex, false)
        fun greedy(smart: Boolean): List<Int> {
            val remaining = ids.toMutableList(); val result = ArrayList<Int>(n)
            var previous = 0; var time = departure
            while (remaining.isNotEmpty()) {
                check()
                val r = remaining.minOf { ranks[it] }
                val next = remaining.filter { ranks[it] == r }.minBy { i ->
                    val drive = matrix[previous][i + 1]
                    if (!drive.isFinite() || drive < 0) Double.POSITIVE_INFINITY
                    else if (!smart) drive else {
                        val raw = time + drive; val at = serviceAt(raw, stops[i]); val slack = stops[i].latest?.let { it - at } ?: Double.POSITIVE_INFINITY
                        drive + (at - raw) * .65 + if (slack < 0) 3000 + abs(slack) * 3 else if (slack < 50) -(50-slack)*.6 else 0.0
                    }
                }
                val d = matrix[previous][next + 1]
                time = serviceAt(time + d, stops[next]) + stops[next].service
                previous = next + 1; result.add(next); remaining.remove(next)
            }
            return result
        }
        val previous=preferred?.takeIf{it.size==n&&it.toSet()==ids.toSet()}?.let(::grouped)
        val seeds = (listOf(grouped(ids), greedy(false), greedy(true), grouped(ids.sortedWith(compareBy({ stops[it].latest ?: Int.MAX_VALUE }, { stops[it].earliest ?: 0 }))))+listOfNotNull(previous)).distinct()
        val scored = seeds.map { it to score(it) }.sortedWith { a,b -> if (better(a.second,b.second)) -1 else if (better(b.second,a.second)) 1 else 0 }
        var best = scored.first().first; var bestScore = scored.first().second
        var checks = 0; val large = n > 60; val budget = if (large) 12000 else 18000
        outer@ for ((seed, initial) in scored.take(if (large) 2 else 3)) {
            var order = seed; var value = initial
            for (pass in 0 until (if (large) 3 else 6)) {
                var improved = false
                for (i in 0 until n) {
                    check()
                    val id = order[i]; val r = ranks[id]
                    val targets = if (large) {
                        val local = (max(0,i-12)..min(n-1,i+12)).filter { it != i && ranks[order[it]] == r }
                        val near = order.indices.filter { it != i && ranks[order[it]] == r }.sortedBy { matrix[id+1][order[it]+1] }.take(8)
                        (local + near).distinct()
                    } else order.indices.filter { it != i && ranks[order[it]] == r }
                    for (j in targets) {
                        if (ranks[order[i]] != ranks[order[j]]) continue
                        val candidate = order.toMutableList(); candidate.add(j,candidate.removeAt(i))
                        val s = score(candidate); checks++
                        if (better(s,value)) { order = candidate; value = s; improved = true }
                        else if(i < j) {
                            val reversed = order.take(i) + order.subList(i,j+1).reversed() + order.drop(j+1)
                            val sv = score(reversed); checks++
                            if (better(sv,value)) { order = reversed; value = sv; improved = true }
                        }
                        if (better(value,bestScore)) { best = order.toList(); bestScore = value }
                        if (checks % 64 == 0) check()
                        if (checks >= budget) break@outer
                    }
                }
                if (!improved) break
            }
        }
        // A shared physical delivery point can keep its separate customer
        // records together when priorities and opening windows allow it.
        val clustered=ArrayList<Int>(n);val seen=HashSet<Int>()
        for(id in best)if(seen.add(id)){
            clustered.add(id)
            val group=stops[id]
            if(group.earliest==null&&group.latest==null&&!group.lunchClosed)
                for(other in best)if(other !in seen){
                    val candidate=stops[other]
                    if(candidate.point==group.point&&ranks[other]==ranks[id]&&candidate.earliest==null&&candidate.latest==null&&!candidate.lunchClosed){
                        seen.add(other);clustered.add(other)
                    }
                }
        }
        if(clustered!=best){
            val groupedScore=score(clustered)
            if(groupedScore.feasible&&!better(bestScore,groupedScore)){best=clustered;bestScore=groupedScore}
        }
        check()
        kotlin.check(bestScore.feasible) { "Aucun circuit routier complet" }
        return best
    }
}

