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
internal class PlannerLocation(private val activity: Activity) {
    private val manager get() = activity.getSystemService(LocationManager::class.java)
    private val listeners = mutableMapOf<String, LocationListener>()
    private var lastFused: GpsFix?=null
    private val handler = Handler(Looper.getMainLooper())
    private val expiry = object : Runnable {
        override fun run() {
            if (_fix.value != null && fresh() == null) {
                _fix.value = null
                _message.value = "Actualisation GPS…"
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
        // Do not alternate two independently filtered positions at driving speed.
        val source=location.provider
        val previous=_fix.value
        if(source=="fused"&&sample.accuracy<=35)lastFused=sample
        val fused=lastFused
        if(source!="fused"&&fused!=null&&sample.elapsedNanos-fused.elapsedNanos in 0..2_500_000_000L&&fused.accuracy<=35)return
        if(source==LocationManager.NETWORK_PROVIDER&&previous!=null&&previous.accuracy<=35&&sample.elapsedNanos-previous.elapsedNanos in 0..5_000_000_000L)return
        if (!FixPolicy.preferred(previous, sample)) return
        _fix.value = sample
        _message.value = if (sample.accuracy <= 100f) "GPS ±${sample.accuracy.toInt()} m" else "Position approximative"
        onFreshFix?.invoke(sample)
    }
    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        if (!permitted()) { _message.value = "GPS non activé"; return }
        val m = manager ?: return
        if (fresh() == null) _fix.value = null
        val providers = runCatching { m.getProviders(true) }.getOrDefault(emptyList()).filter {
            it in listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        }
        _message.value = "Recherche GPS…"
        if (providers.isEmpty()) { _message.value = "Localisation désactivée"; return }
        for (provider in providers) {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (listeners[provider] === this) accept(location)
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            listeners[provider] = listener
            try {
                m.requestLocationUpdates(provider, if(provider==LocationManager.NETWORK_PROVIDER)2500L else 500L, 0f, listener, Looper.getMainLooper())
                m.getLastKnownLocation(provider)?.let(::accept)
            } catch (_: Exception) { listeners.remove(provider) }
        }
        if (listeners.isEmpty()) _message.value = "Position indisponible" else handler.post(expiry)
    }
    fun fresh(): GpsFix? = _fix.value?.takeIf {
        FixPolicy.accepts((SystemClock.elapsedRealtimeNanos() - it.elapsedNanos) / 1_000_000L, it.accuracy)
    }
    fun stop() {
        handler.removeCallbacks(expiry)
        for (listener in listeners.values) runCatching { manager?.removeUpdates(listener) }
        listeners.clear();lastFused=null
    }
}

