package fr.matournee.alpha

import android.graphics.Color
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class NativePinMapTest{
    @Test fun nativePinStaysSelectableAfterCameraPan(){
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        val ready=CountDownLatch(1)
        val failure=AtomicReference<Throwable?>()
        var view:MapView?=null
        val main=Handler(Looper.getMainLooper())
        val pin=LatLng(48.58,-3.83)
        val shifted=LatLng(48.5809,-3.8293)
        try{
            scenario.onActivity{activity->
                MapLibre.getInstance(activity)
                val mv=MapView(activity,MapLibreMapOptions().textureMode(true).compassEnabled(false).logoEnabled(false))
                view=mv
                activity.setContentView(mv)
                mv.onCreate(null);mv.onStart();mv.onResume()
                mv.getMapAsync{map->
                    map.setStyle(Style.Builder().fromJson("""{"version":8,"sources":{},"layers":[{"id":"base","type":"background","paint":{"background-color":"#f3f5ef"}}]}""")){style->
                        try{
                            NativePinStyle.install(style)
                            val image=NativePinGlyph.bitmap(Color.rgb(33,133,86),"auto",false)
                            assertTrue(image.getPixel(32,62) ushr 24>0)
                            style.addImage("test-pin",image)
                            val json="""{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"idx":7,"icon":"test-pin","name":"","offset":[0,0]},"geometry":{"type":"Point","coordinates":[-3.83,48.58]}}]}"""
                            style.getSourceAs<GeoJsonSource>(NativePinStyle.SOURCE)!!.setGeoJson(json)
                            map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(pin).zoom(17.0).build()))
                            val density=activity.resources.displayMetrics.density
                            var panned=false
                            var priorX=0f
                            val poll=object:Runnable{
                                override fun run(){
                                    if(ready.count==0L)return
                                    try{
                                        val pixel=map.projection.toScreenLocation(pin)
                                        val hit=map.queryRenderedFeatures(PointF(pixel.x,pixel.y-17*density),NativePinStyle.ICONS)
                                            .any{it.getNumberProperty("idx")?.toInt()==7}
                                        if(hit&&!panned){
                                            panned=true;priorX=pixel.x
                                            map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(shifted).zoom(17.0).build()))
                                        }else if(hit&&panned&&kotlin.math.abs(pixel.x-priorX)>10f){ready.countDown();return}
                                        main.postDelayed(this,200)
                                    }catch(t:Throwable){failure.set(t);ready.countDown()}
                                }
                            }
                            main.postDelayed(poll,300)
                        }catch(t:Throwable){failure.set(t);ready.countDown()}
                    }
                }
            }
            assertTrue("Native stop must remain queryable after moving the map",ready.await(25,TimeUnit.SECONDS))
            failure.get()?.let{throw AssertionError("Native map pin failed",it)}
        }finally{
            ready.countDown()
            scenario.onActivity{view?.onPause();view?.onStop();view?.onDestroy()}
            scenario.close()
        }
    }
}
