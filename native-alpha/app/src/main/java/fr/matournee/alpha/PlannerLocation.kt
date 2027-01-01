package fr.matournee.alpha

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object FixPolicy {
    fun accepts(ageMillis: Long, accuracy: Float, maxAge: Long = 15000L): Boolean =
        ageMillis in 0..maxAge && accuracy.isFinite() && accuracy in 0.1f..10000f
    // Preparing a stationary tour can use a confirmed coarse origin; live
    // guidance still requires a recent precise fix.
    fun precise(ageMillis:Long,accuracy:Float)=accepts(ageMillis,accuracy)&&accuracy<=65f
    fun planning(ageMillis:Long,accuracy:Float)=accepts(ageMillis,accuracy,30_000L)&&accuracy<=250f
    fun preferred(previous: GpsFix?, candidate: GpsFix): Boolean {
        if (previous == null) return true
        val gap = candidate.elapsedNanos - previous.elapsedNanos
        return gap > 0L && (gap >= 5_000_000_000L || candidate.accuracy <= previous.accuracy * 1.65f + 6f)
    }
}
internal object LocationBudget {
    fun intervalMs(navigating:Boolean,provider:String)=when {
        provider=="network"->if(navigating)3000L else 5000L
        navigating->1000L
        else->2500L
    }
    fun shouldFallback(navigating:Boolean,elapsed:Long,accuracy:Float?,age:Long)=
        elapsed>=(if(navigating)8000L else 12000L) &&
            (accuracy==null||age>(if(navigating)5000L else 9000L)||accuracy>(if(navigating)65f else 180f))
}
internal class PlannerLocation(private val activity: Activity) {
    private val manager get() = activity.getSystemService(LocationManager::class.java)
    private val listeners = mutableMapOf<String, LocationListener>()
    private var navigating=false
    private var activeProvider:String?=null
    private var providerStarted=0L
    private var providerFix:GpsFix?=null
    private var available=emptyList<String>()
    private val handler = Handler(Looper.getMainLooper())
    private val expiry = object : Runnable {
        override fun run() {
            if (_fix.value != null && fresh() == null) {
                _fix.value = null
                _message.value = "Actualisation GPS…"
            }
            val now=SystemClock.elapsedRealtime()
            val f=providerFix
            val age=f?.let{(SystemClock.elapsedRealtimeNanos()-it.elapsedNanos)/1_000_000L}?:Long.MAX_VALUE
            // Do not keep fused, GPS and network running in parallel.
            // If fused fails to yield a fresh accurate fix, activate GNSS instead.
            if(activeProvider=="fused"&&LocationManager.GPS_PROVIDER in available&&
                LocationBudget.shouldFallback(navigating,now-providerStarted,f?.accuracy,age)){
                if(!subscribe(LocationManager.GPS_PROVIDER) && !subscribe("fused")) {
                    _message.value = "Position indisponible"
                }
            }
            if (listeners.isNotEmpty()) handler.postDelayed(this, 2000L)
        }
    }
    private val _fix = MutableStateFlow<GpsFix?>(null)
    val fix = _fix.asStateFlow()
    private val _message = MutableStateFlow("GPS non activé")
    val message = _message.asStateFlow()
    var onFreshFix: ((GpsFix) -> Unit)? = null
    val active get() = listeners.isNotEmpty()
    fun permitted(): Boolean =
        activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    private fun accept(location: Location) {
        val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L
        val point = GeoPoint(location.latitude, location.longitude)
        if (!point.valid || !location.hasAccuracy() || !FixPolicy.accepts(age, location.accuracy)) return
        val sample = GpsFix(point, location.accuracy, location.elapsedRealtimeNanos,
            location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0f },
            location.bearing.takeIf { location.hasBearing() && it.isFinite() && location.speed >= 2f &&
                (!location.hasBearingAccuracy() || location.bearingAccuracyDegrees <= 30f) })
        providerFix=sample
        val previous=_fix.value
        if (!FixPolicy.preferred(previous, sample)) return
        _fix.value = sample
        _message.value = if (sample.accuracy <= 100f) "GPS ±${sample.accuracy.toInt()} m" else "Position approximative"
        onFreshFix?.invoke(sample)
    }
    fun setNavigation(active:Boolean){
        if(navigating==active)return
        navigating=active
        if(this.active)start()
    }
    @SuppressLint("MissingPermission")
    private fun subscribe(provider:String):Boolean{
        val m=manager?:return false
        for(listener in listeners.values)runCatching{m.removeUpdates(listener)}
        listeners.clear();activeProvider=null;providerFix=null
        val listener=object:LocationListener{
            override fun onLocationChanged(location:Location){
                if(listeners[provider]===this)accept(location)
            }
            override fun onProviderEnabled(provider:String){}
            override fun onProviderDisabled(provider:String){
                if(activeProvider==provider)handler.post{if(activeProvider==provider)start()}
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
        }
        listeners[provider]=listener;activeProvider=provider;providerStarted=SystemClock.elapsedRealtime()
        return try{
            m.requestLocationUpdates(provider,LocationBudget.intervalMs(navigating,provider),0f,listener,Looper.getMainLooper())
            runCatching { m.getLastKnownLocation(provider) }.getOrNull()?.let(::accept)
            true
        } catch(_:Exception){runCatching{m.removeUpdates(listener)};listeners.remove(provider);activeProvider=null;false}
    }
    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        if (!permitted()) { _message.value = "GPS non activé"; return }
        val m = manager ?: return
        if (fresh() == null) _fix.value = null
        val enabled=runCatching{m.getProviders(true)}.getOrDefault(emptyList())
        val fine=activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        available=listOf("fused",LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER)
            .filter{it in enabled&&(it!=LocationManager.GPS_PROVIDER||fine)}
        if(available.isEmpty()){_message.value="Localisation désactivée";return}
        if(fresh()==null)_message.value="Recherche GPS…"
        val subscribed=available.any{subscribe(it)}
        if(!subscribed)_message.value="Position indisponible" else handler.post(expiry)
    }
    fun fresh(): GpsFix? = _fix.value?.takeIf {
        FixPolicy.accepts((SystemClock.elapsedRealtimeNanos() - it.elapsedNanos) / 1_000_000L, it.accuracy)
    }
    fun stop() {
        handler.removeCallbacks(expiry)
        for (listener in listeners.values) runCatching { manager?.removeUpdates(listener) }
        listeners.clear();activeProvider=null;providerFix=null;available=emptyList()
    }
}

