package fr.matournee.alpha

import android.Manifest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    private lateinit var model: PlannerViewModel
    private lateinit var planner: PlannerMap
    private lateinit var locator: PlannerLocation
    private val handler = Handler(Looper.getMainLooper())
    private var waitingCenter = false
    private val expireCenter = Runnable { waitingCenter = false }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (locator.permitted()) {
            waitingCenter = true
            handler.removeCallbacks(expireCenter)
            handler.postDelayed(expireCenter, 10000L)
            locator.start()
        } else waitingCenter = false
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this)[PlannerViewModel::class.java]
        planner = PlannerMap(this, savedInstanceState, { model.preview(it) }, { model.select(it) }, { waitingCenter = false; model.setFollow(false) }, { model.selectAlternative(it) })
        locator = PlannerLocation(this)
        locator.onFreshFix = { fix ->
            model.onFix(fix)
            if (waitingCenter) {
                waitingCenter = false
                handler.removeCallbacks(expireCenter)
                planner.center(fix.point)
            }
        }
        setContent { HentTheme { PlannerScreen(model, planner, locator, ::recenter) } }
    }
    private fun recenter() {
        model.setFollow(true)
        if (!locator.permitted()) {
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        val fix = locator.fresh()
        if (fix != null) { planner.center(fix.point); return }
        waitingCenter = true
        handler.removeCallbacks(expireCenter)
        handler.postDelayed(expireCenter, 10000L)
        locator.start()
    }
    override fun onStart() { super.onStart(); planner.start(); if (locator.permitted()) locator.start() }
    override fun onResume() { super.onResume(); planner.resume() }
    override fun onPause() { planner.pause(); super.onPause() }
    override fun onStop() { waitingCenter = false; handler.removeCallbacks(expireCenter); locator.stop(); model.gpsUnavailable(); planner.stop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); planner.lowMemory() }
    override fun onSaveInstanceState(outState: Bundle) { planner.save(outState); super.onSaveInstanceState(outState) }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); locator.stop(); planner.destroy(); super.onDestroy() }
}
