package fr.matournee.alpha

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

internal enum class MapStatus { LOADING, READY, FAILED }
internal object DeliveryStyle {
    fun hideSymbol(id: String, sourceLayer: String): Boolean {
        val n = id.lowercase(); val source = sourceLayer.lowercase()
        val clutter = Regex("^(poi|points?_of_interest|aerodrome|airport|transit|public_transport|railway|rail_station|bus_stop|bus_station|ferry_terminal|transport_stop|mountain_peak|peak|natural_point|attraction)(_|$)")
        val named = Regex("(^|[-_])(airport|aerodrome|bus[-_](stop|station)|rail(way)?[-_]station|train[-_]station|transit[-_]stop|public[-_]transport|ferry[-_]terminal)([-_]|$)")
        return clutter.containsMatchIn(n) || clutter.containsMatchIn(source) || named.containsMatchIn(n)
    }
}
internal class PlannerMap(
    private val activity: Activity,
    restored: Bundle?,
    private val onPoint: (GeoPoint) -> Unit,
    private val onStop: (Long) -> Unit,
    private val onGesture: () -> Unit,
    private val onAlternative: (Int) -> Unit,
    private val onZonePoint: (GeoPoint)->Unit,
    private val onZoneMove:(Int,GeoPoint)->Unit={_,_->},
    private val onPostal:(String)->Unit={}
) {
    companion object {
        private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""
        private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    }
    private val handler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var style: Style? = null
    private var palette=HentPalette.HENT
    private var map: MapLibreMap? = null
    private var stopList: List<StopEntity> = emptyList()
    private var selected: Long? = null
    private var showProcessed=true
    private var labels="auto"
    private var pending: GeoPoint? = null
    private var fix: GpsFix? = null
    private var displayPoint: GeoPoint? = null
    private var displayBearing: Float? = null
    private var navigation = false
    private var manualGesture=false
    private var nativePinsReady=false
    private val nativePinImages=HashSet<String>()
    private var activeRoute: RoadRoute? = null
    private var navigationRoutes: List<RoadRoute> = emptyList()
    private var activeIndex = -1
    private var startPoint: GeoPoint? = null
    private var endPoint: GeoPoint? = null
    private val motion=NavigationMotion()
    private var following=false
    private var cameraFramePending=false
    private var lastCameraFrame=0L
    private var forceCamera=false
    private var maxRenderFps=0
    private var restricted=false
    private var lastPowerCheck=0L
    private val power by lazy{activity.getSystemService(android.os.PowerManager::class.java)}
    private fun updateRenderBudget(now:Long,force:Boolean=false){
        if(!force&&now-lastPowerCheck<5000L)return
        lastPowerCheck=now
        restricted=power?.isPowerSaveMode==true||(android.os.Build.VERSION.SDK_INT>=29&&
            (power?.currentThermalStatus?:0)>=android.os.PowerManager.THERMAL_STATUS_MODERATE)
        val severe=android.os.Build.VERSION.SDK_INT>=29&&
            (power?.currentThermalStatus?:0)>=android.os.PowerManager.THERMAL_STATUS_SEVERE
        val cap=DrivingCamera.renderFps(navigation,fix?.speed,restricted,severe,manualGesture)
        if(cap!=maxRenderFps){maxRenderFps=cap;mapView.setMaximumFps(cap);overlay.setFrameInterval((1000L+cap-1)/cap)}
    }
    private fun frameInterval()=maxOf(DrivingCamera.frameIntervalMs(fix?.speed,restricted),
        (1000L+maxRenderFps.coerceAtLeast(1)-1)/maxRenderFps.coerceAtLeast(1))
    private fun routeWidth(outline:Boolean=false,alternative:Boolean=false):Expression{
        val extra=if(outline)2.0 else 0.0
        val factor=if(alternative).76 else 1.0
        fun w(v:Double)=(v*factor+extra)
        return Expression.interpolate(Expression.linear(),Expression.zoom(),
            Expression.stop(7,w(if(navigation)3.0 else 1.6)),
            Expression.stop(11,w(if(navigation)4.0 else 2.4)),
            Expression.stop(14,w(if(navigation)5.2 else 3.6)),
            Expression.stop(17,w(if(navigation)7.0 else 5.0)),
            Expression.stop(20,w(if(navigation)8.0 else 5.8)))
    }
    private fun applyRouteWidths(){
        val s=style?:return
        for((id,width) in listOf("hent-beta-active-outline" to routeWidth(outline=true),"hent-beta-active-line" to routeWidth(),
            "hent-beta-alt-line" to routeWidth(alternative=true),"hent-traffic-line" to routeWidth(alternative=true))){
            s.getLayerAs<org.maplibre.android.style.layers.LineLayer>(id)?.setProperties(lineWidth(width))
        }
    }
    private fun applyMapPitch(m:MapLibreMap){
        val pitch=DrivingCamera.pitch(navigation,_flat.value)
        m.setMaxPitchPreference(if(navigation&&!_flat.value)50.0 else 0.0)
        val current=m.cameraPosition
        if(kotlin.math.abs(current.tilt-pitch)>.1)m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(current).tilt(pitch).build()))
    }
    private var lastPose:NavigationPose?=null
    private var resumed=false
    private val cameraFrame=object:Runnable{
        override fun run(){
            cameraFramePending=false
            if(destroyed||!resumed||!navigation)return
            val now=android.os.SystemClock.uptimeMillis()
            updateRenderBudget(now)
            if(!forceCamera&&now-lastCameraFrame<frameInterval()){scheduleFrame();return}
            lastCameraFrame=now
            val pose=motion.pose(now)?:return
            val m=map
            if(following&&m!=null&&(pose!=lastPose||forceCamera)){
                // One camera/vehicle pose, applied in the same frame.
                val top=DrivingCamera.paddingTop(view.height,viewportBottom).toDouble()
                m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                    .target(LatLng(pose.point.latitude,pose.point.longitude)).zoom(pose.zoom)
                    .bearing(pose.bearing?:m.cameraPosition.bearing)
                    .tilt(DrivingCamera.pitch(navigation,_flat.value)).padding(0.0,top,0.0,viewportBottom.toDouble()).build()))
            }
            if(pose!=lastPose)overlay.setVehicleFrame(LatLng(pose.point.latitude,pose.point.longitude),pose.bearing?.toFloat(),true)
            lastPose=pose;forceCamera=false
            if(motion.moving(now))scheduleFrame()
        }
    }
    private fun scheduleFrame(){
        if(!cameraFramePending&&!destroyed&&resumed&&navigation){
            cameraFramePending=true
            val wait=if(forceCamera)0L else (lastCameraFrame+frameInterval()-android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)
            if(wait==0L)view.postOnAnimation(cameraFrame)else view.postDelayed(cameraFrame,wait)
        }
    }
    private fun stopMotion(){view.removeCallbacks(cameraFrame);cameraFramePending=false;motion.reset();lastPose=null;following=false;forceCamera=false}
    fun resumeFollow(){if(navigation){following=true;forceCamera=true;scheduleFrame()}}
    private var zones:List<List<GeoPoint>> = emptyList()
    private var drawing:List<GeoPoint>? = null
    private var postal=emptyList<PostalEntry>()
    private var postalSelected=emptySet<String>()
    private var gestureVertex=-1
    private var gestureLast:android.graphics.PointF?=null
    private var gestureMoved=false
    private val _satellite=MutableStateFlow(false)
    val satellite=_satellite.asStateFlow()
    private val _flat=MutableStateFlow(true)
    val flat=_flat.asStateFlow()
    private var deferredCenter: GeoPoint? = null
    private var generation = 0
    private val _status = MutableStateFlow(MapStatus.LOADING)
    val status = _status.asStateFlow()
    val view = FrameLayout(activity).apply { setBackgroundColor(Color.rgb(237, 241, 238)) }
    private val mapView: MapView
    private val overlay: NativeStopOverlay
    init {
        MapLibre.getInstance(activity)
        mapView = MapView(activity, MapLibreMapOptions().textureMode(true).compassEnabled(false).logoEnabled(false).attributionEnabled(true))
        overlay = NativeStopOverlay(activity) { map }
        view.addView(mapView, FrameLayout.LayoutParams(-1, -1))
        view.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        mapView.onCreate(restored?.getBundle("map"))
        mapView.addOnDidFailLoadingMapListener { if (_status.value == MapStatus.LOADING) _status.value = MapStatus.FAILED }
        mapView.addOnDidFinishRenderingMapListener { fully ->
            if (fully && style != null && !destroyed && _status.value == MapStatus.LOADING) _status.value = MapStatus.READY
        }
        mapView.getMapAsync { m ->
            if (destroyed) return@getMapAsync
            map = m
            if(viewportBottom>0)m.setPadding(0,0,0,viewportBottom)
            m.setMaxZoomPreference(19.0)
            m.setMaxPitchPreference(if(navigation&&!_flat.value)50.0 else 0.0)
            val lat = restored?.getDouble("lat", 48.58) ?: 48.58
            val lon = restored?.getDouble("lon", -3.83) ?: -3.83
            val zoom = restored?.getDouble("zoom", 11.5) ?: 11.5
            m.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).tilt(DrivingCamera.pitch(navigation,_flat.value)).bearing(0.0).build()
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    following=false;onGesture();manualGesture=true
                    updateRenderBudget(android.os.SystemClock.uptimeMillis(),true)
                }
            }
            m.addOnCameraMoveListener { if(navigation||!nativePinsReady)overlay.frame() }
            m.addOnCameraIdleListener {
                if(manualGesture){manualGesture=false;updateRenderBudget(android.os.SystemClock.uptimeMillis(),true)}
                overlay.invalidate()
            }
            m.addOnMapClickListener { p ->
                if(drawing!=null){onZonePoint(GeoPoint(p.latitude,p.longitude));return@addOnMapClickListener true}
                val pixel = m.projection.toScreenLocation(p)
                if(postal.isNotEmpty()){
                    val feature=m.queryRenderedFeatures(pixel,"hent-postal-dot","hent-postal-label","hent-postal-fill").firstOrNull()
                    feature?.getStringProperty("code")?.let{onPostal(it);return@addOnMapClickListener true}
                }
                if(navigationRoutes.isNotEmpty())overlay.hitAlternative(pixel.x,pixel.y)?.let{idx->
                    onAlternative(idx);return@addOnMapClickListener true
                }
                val nativeIndices=if(nativePinsReady)m.queryRenderedFeatures(pixel,"hent-native-stop-icons","hent-native-stop-names")
                    .mapNotNull{it.getNumberProperty("idx")?.toInt()}.distinct()else emptyList()
                // If many clients share a single position, tapping again cycles them.
                val selectedIndex=nativeIndices.indexOfFirst{stopList.getOrNull(it)?.id==selected}
                val index=if(nativeIndices.isNotEmpty())nativeIndices[(selectedIndex+1)%nativeIndices.size]else overlay.hit(pixel.x,pixel.y)
                val stop = index?.let { stopList.getOrNull(it) }
                if (stop != null) { onStop(stop.id); true }
                else if (navigationRoutes.isNotEmpty()) {
                    if (m.queryRenderedFeatures(pixel, "hent-beta-active-line").isNotEmpty()) false
                    else {
                        val hit=m.queryRenderedFeatures(pixel,"hent-beta-alt-line").firstOrNull()
                        val idx=hit?.getNumberProperty("idx")?.toInt()
                        if(idx!=null){onAlternative(idx);true}else false
                    }
                } else false
            }
            m.addOnMapLongClickListener { p ->
                val point = GeoPoint(p.latitude, p.longitude)
                if (drawing!=null&&point.valid){onZonePoint(point);true}else if (point.valid && _status.value == MapStatus.READY) { onPoint(point); true } else false
            }
            mapView.setOnTouchListener{_,event->
                val draft=drawing?:return@setOnTouchListener false
                val point=m.projection.fromScreenLocation(android.graphics.PointF(event.x,event.y)).let{GeoPoint(it.latitude,it.longitude)}
                val density=activity.resources.displayMetrics.density
                val pos=android.graphics.PointF(event.x,event.y)
                when(event.actionMasked){
                    android.view.MotionEvent.ACTION_DOWN->{
                        gestureLast=pos;gestureMoved=false
                        gestureVertex=draft.indices.minByOrNull{i->val p=m.projection.toScreenLocation(LatLng(draft[i].latitude,draft[i].longitude));kotlin.math.hypot(p.x-pos.x,p.y-pos.y)}?.takeIf{i->val p=m.projection.toScreenLocation(LatLng(draft[i].latitude,draft[i].longitude));kotlin.math.hypot(p.x-pos.x,p.y-pos.y)<20*density}?:-1
                        if(gestureVertex<0)onZonePoint(point)
                    }
                    android.view.MotionEvent.ACTION_MOVE->{
                        val last=gestureLast
                        if(event.pointerCount==1&&last!=null&&kotlin.math.hypot(pos.x-last.x,pos.y-last.y)>8*density){
                            gestureMoved=true;gestureLast=pos
                            if(gestureVertex>=0)onZoneMove(gestureVertex,point)else onZonePoint(point)
                        }
                    }
                    android.view.MotionEvent.ACTION_UP->{
                        if(gestureVertex>=0&&gestureMoved)onZoneMove(gestureVertex,point)
                        else if(gestureVertex<0&&gestureMoved)onZonePoint(point)
                        gestureLast=null;gestureVertex=-1
                    }
                    android.view.MotionEvent.ACTION_CANCEL->{gestureLast=null;gestureVertex=-1}
                }
                true
            }
            loadStyle()
            if(navigation)scheduleFrame()
            deferredCenter?.let { center(it); deferredCenter = null }
        }
    }

    private fun loadStyle() {
        val m = map ?: return
        val token = ++generation
        style = null
        nativePinsReady=false;nativePinImages.clear();overlay.setNativeStops(false)
        _status.value = MapStatus.LOADING
        val builder=if(_satellite.value)Style.Builder().fromJson(orthophotoStyle())else Style.Builder().fromUri(STYLE_URL)
        m.setStyle(builder) { s ->
            if (destroyed || generation != token) return@setStyle
            try {
                for (layer in s.layers.filterIsInstance<SymbolLayer>()) {
                    if (DeliveryStyle.hideSymbol(layer.id, layer.sourceLayer ?: "")) layer.setProperties(visibility(Property.NONE))
                }
                if(!_satellite.value)applyPalette(s)
                // MapLibre owns tile rendering, not a browser.
                s.addSource(GeoJsonSource("hent-beta-zones", EMPTY))
                s.addLayer(org.maplibre.android.style.layers.FillLayer("hent-beta-zones-fill","hent-beta-zones").withProperties(fillColor("#168D5C"),fillOpacity(.16f)))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-beta-zones-line","hent-beta-zones").withProperties(lineColor("#168D5C"),lineWidth(3f)))
                s.addSource(GeoJsonSource("hent-zone-vertices", EMPTY))
                s.addLayer(CircleLayer("hent-zone-vertex","hent-zone-vertices").withProperties(circleRadius(6f),circleColor("#168D5C"),circleStrokeColor("#FFFFFF"),circleStrokeWidth(2f)))
                s.addSource(GeoJsonSource("hent-zone-labels", EMPTY))
                s.addLayer(SymbolLayer("hent-zone-number","hent-zone-labels").withProperties(textField(org.maplibre.android.style.expressions.Expression.get("label")),textSize(16f),textColor("#168D5C"),textHaloColor("#FFFFFF"),textHaloWidth(2f),textAllowOverlap(true)))
                s.addSource(GeoJsonSource("hent-postal-area", EMPTY))
                s.addLayer(org.maplibre.android.style.layers.FillLayer("hent-postal-fill","hent-postal-area").withProperties(fillColor(org.maplibre.android.style.expressions.Expression.get("color")),fillOpacity(.42f)))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-postal-border","hent-postal-area").withProperties(lineColor("#426B5A"),lineWidth(1f)))
                s.addSource(GeoJsonSource("hent-postal", EMPTY))
                s.addLayer(CircleLayer("hent-postal-dot","hent-postal").withProperties(circleRadius(7f),circleColor(org.maplibre.android.style.expressions.Expression.get("color")),circleStrokeColor("#FFFFFF"),circleStrokeWidth(1.5f)))
                s.addLayer(SymbolLayer("hent-postal-label","hent-postal").withProperties(textField(org.maplibre.android.style.expressions.Expression.get("code")),textSize(11f),textOffset(arrayOf(0f,1.3f)),textColor("#17392D"),textHaloColor("#FFFFFF"),textHaloWidth(1.4f)))
                s.addSource(GeoJsonSource("hent-beta-route", EMPTY))
                s.addSource(GeoJsonSource("hent-beta-alt", EMPTY))
                s.addSource(GeoJsonSource("hent-beta-anchors", EMPTY))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-beta-alt-line", "hent-beta-alt").withProperties(lineColor("#6FA8D8"),lineWidth(routeWidth(alternative=true)),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-beta-active-outline", "hent-beta-route").withProperties(lineColor("#F7FAFF"),lineWidth(routeWidth(outline=true)),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-beta-active-line", "hent-beta-route").withProperties(lineColor("#1067C9"),lineWidth(routeWidth()),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                s.addLayer(CircleLayer("hent-beta-anchor", "hent-beta-anchors").withProperties(circleRadius(8f),circleColor(org.maplibre.android.style.expressions.Expression.get("color")),circleStrokeColor("#FFFFFF"),circleStrokeWidth(3f)))
                s.addSource(GeoJsonSource("hent-traffic", EMPTY))
                s.addLayer(org.maplibre.android.style.layers.LineLayer("hent-traffic-line","hent-traffic").withProperties(
                    lineColor(org.maplibre.android.style.expressions.Expression.get("color")),lineWidth(routeWidth(alternative=true)),lineCap(Property.LINE_CAP_ROUND),lineJoin(Property.LINE_JOIN_ROUND)))
                s.addSource(GeoJsonSource("hent-alpha-gps", EMPTY))
                s.addSource(GeoJsonSource("hent-alpha-preview", EMPTY))
                s.addLayer(CircleLayer("hent-alpha-gps-dot", "hent-alpha-gps").withProperties(
                    circleRadius(7f), circleColor("#2278D4"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
                s.addLayer(CircleLayer("hent-alpha-preview-dot", "hent-alpha-preview").withProperties(
                    circleRadius(10f), circleColor("#218556"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
                style = s
                nativePinsReady=runCatching{
                    NativePinStyle.install(s)
                    true
                }.getOrElse{android.util.Log.w("HentMat","Native stop layer unavailable; retaining local overlay.",it);false}
                overlay.setNativeStops(nativePinsReady)
                drawNativeStops()
                lastDrawnGps=null;lastDrawnPreview=null
                drawPoints(true)
                drawRoutes()
                drawZones()
                drawPostal()
                drawAnchors()
                overlay.invalidate()
                _status.value=MapStatus.READY
            } catch (_: Exception) { _status.value = MapStatus.FAILED }
        }
        handler.postDelayed({ if (!destroyed && generation == token && _status.value == MapStatus.LOADING) _status.value = MapStatus.FAILED }, 16000)
    }

    fun setPalette(value:HentPalette){
        if(palette==value)return
        palette=value
        view.setBackgroundColor(Color.parseColor(value.land))
        if(!_satellite.value)style?.let{applyPalette(it)}
        overlay.setDark(value.dark)
    }
    /** Repaint the native vector style without recreating the map, route, or camera. */
    private fun applyPalette(s:Style){
        val p=palette
        for(layer in s.layers){
            val id=layer.id.lowercase()
            if(id.startsWith("hent-"))continue
            // A provider style can change independently; a missing/unsupported paint property
            // must never prevent the map or routing overlays from loading.
            runCatching{
                when(layer){
                    is org.maplibre.android.style.layers.BackgroundLayer -> layer.setProperties(backgroundColor(p.land))
                    is org.maplibre.android.style.layers.FillLayer -> {
                        val source=layer.sourceLayer.orEmpty()
                        val color=when{
                            source=="building"||id=="building"->p.building
                            id=="water"||source=="water"->p.water
                            id=="park"->p.park
                            id.contains("wood")||id.contains("forest")->p.wood
                            id.contains("grass")||id.contains("wetland")||id.contains("cemetery")||id.contains("pitch")->p.grass
                            navigation&&!p.dark&&(id.contains("farmland")||id.contains("agriculture")||id.contains("meadow"))->"#E7EADB"
                            navigation&&!p.dark&&(id.contains("residential")||id.contains("suburb"))->"#F5F3EE"
                            id.startsWith("landuse")||id.startsWith("landcover")||id.contains("farmland")->if(navigation&&!p.dark&&id.contains("landcover"))"#E7ECDE"else p.land
                            else->null
                        }
                        if(color!=null)layer.setProperties(fillColor(color),fillOutlineColor(if(source=="building"||id=="building")p.roadEdge else color))
                    }
                    is org.maplibre.android.style.layers.LineLayer -> {
                        if(id.startsWith("road_")||id.startsWith("bridge_")||id.startsWith("tunnel_")||layer.sourceLayer=="transportation"){
                            if(!id.contains("rail")&&!id.contains("path")&&!id.contains("track")){
                                val major=id.contains("motorway")||id.contains("trunk")||id.contains("primary")||id.contains("secondary")||id.contains("tertiary")
                                val edge=id.contains("casing")
                                layer.setProperties(lineColor(if(major){if(edge)p.roadEdge else p.road}else{if(edge)p.minorEdge else if(navigation&&!p.dark)"#FFFFFF"else p.minor}))
                            }
                        }else if(id.startsWith("waterway"))layer.setProperties(lineColor(p.water))
                    }
                    is SymbolLayer -> {
                        val source=layer.sourceLayer.orEmpty()
                        if(source in listOf("place","transportation_name","housenumber","water_name")&&!id.contains("shield"))
                            layer.setProperties(textColor(p.mapText),textHaloColor(p.land),textHaloWidth(1.3f))
                    }
                }
            }
        }
    }

    private fun orthophotoStyle() = """{"version":8,"sources":{"ign":{"type":"raster","tiles":["https://data.geopf.fr/wmts?SERVICE=WMTS&VERSION=1.0.0&REQUEST=GetTile&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&FORMAT=image/jpeg"],"tileSize":256,"minzoom":0,"maxzoom":19,"attribution":"© IGN"}},"layers":[{"id":"ign-image","type":"raster","source":"ign"}]}"""
    fun toggleSatellite(){_satellite.value=!_satellite.value;loadStyle()}
    fun toggleFlat()=setFlat(!_flat.value)
    fun setFlat(value:Boolean){
        if(_flat.value==value)return
        _flat.value=value;val m=map?:return
        applyMapPitch(m)
        if(navigation&&following){forceCamera=true;scheduleFrame()}
    }
    private fun drawZones(){
        val features=JSONArray()
        fun add(poly:List<GeoPoint>,closed:Boolean){
            if(poly.size<2)return
            val coords=JSONArray();poly.forEach{coords.put(JSONArray().put(it.longitude).put(it.latitude))}
            val type=if(closed&&poly.size>=3)"Polygon"else"LineString"
            val geometry=if(type=="Polygon"){coords.put(JSONArray().put(poly.first().longitude).put(poly.first().latitude));JSONArray().put(coords)}else coords
            features.put(JSONObject().put("type","Feature").put("properties",JSONObject()).put("geometry",JSONObject().put("type",type).put("coordinates",geometry)))
        }
        zones.forEach{add(it,true)};drawing?.let{add(it,it.size>=3)}
        val vertices=JSONArray();drawing.orEmpty().forEach{vertices.put(geoFeature(it,JSONObject()))}
        style?.getSourceAs<GeoJsonSource>("hent-zone-vertices")?.setGeoJson(collection(vertices))
        val labels=JSONArray();zones.forEachIndexed{i,poly->if(poly.isNotEmpty())labels.put(geoFeature(GeoPoint(poly.map{it.latitude}.average(),poly.map{it.longitude}.average()),JSONObject().put("label","Zone ${i+1}")))}
        style?.getSourceAs<GeoJsonSource>("hent-zone-labels")?.setGeoJson(collection(labels))
        style?.getSourceAs<GeoJsonSource>("hent-beta-zones")?.setGeoJson(collection(features))
    }
    fun setZones(value:List<List<GeoPoint>>,draft:List<GeoPoint>?){if(zones!=value||drawing!=draft){zones=value;drawing=draft;drawZones()}}
    private fun geoFeature(p:GeoPoint,properties:JSONObject)=JSONObject().put("type","Feature").put("properties",properties)
        .put("geometry",JSONObject().put("type","Point").put("coordinates",JSONArray().put(p.longitude).put(p.latitude)))
    private fun drawPostal(){
        val features=JSONArray();val polygons=JSONArray()
        postal.forEach{
            val properties=JSONObject().put("code",it.code).put("color",if(it.code in postalSelected)"#168D5C"else"#9EACB5")
            if(it.geometry!=null)runCatching{polygons.put(JSONObject().put("type","Feature").put("properties",properties).put("geometry",JSONObject(it.geometry)))}
            // Point centres only for missing boundaries; all codes remain available in the list.
            if(it.geometry==null||it.code in postalSelected)features.put(geoFeature(it.point,properties))
        }
        style?.getSourceAs<GeoJsonSource>("hent-postal-area")?.setGeoJson(collection(polygons))
        style?.getSourceAs<GeoJsonSource>("hent-postal")?.setGeoJson(collection(features))
    }
    fun setPostal(entries:List<PostalEntry>,selected:Set<String>){if(postal!=entries||postalSelected!=selected){postal=entries;postalSelected=selected;drawPostal()}}
    fun postalOverview(){
        val m=map?:return
        if(postal.size==1){center(postal.first().point);return}
        if(postal.size<2)return
        val b=LatLngBounds.Builder();postal.forEach{b.include(LatLng(it.point.latitude,it.point.longitude))}
        runCatching{m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(),35),300)}
    }
    fun retry() { if (!destroyed && map != null) loadStyle() }
    fun setStops(items: List<StopEntity>, selectedId: Long?,processed:Boolean=true,labelMode:String="auto") {
        if (items == stopList && selectedId == selected && processed==showProcessed && labelMode==labels) return
        stopList = items; selected = selectedId;showProcessed=processed;labels=labelMode
        val data = JSONArray()
        for ((i, stop) in items.withIndex()) if(processed||stop.status=="pending") data.put(JSONObject().put("idx", i).put("lat", stop.latitude)
            .put("lon", stop.longitude).put("name", stop.label).put("color", stop.mapColor)
            .put("priority", stop.priority).put("active", stop.id == selectedId).put("processed", stop.status != "pending"))
        overlay.setStops(data, labels)
        drawNativeStops()
    }
    private fun drawNativeStops(){
        if(!nativePinsReady)return
        val s=style?:return
        runCatching{
            val offsets=NativePinLayout.offsets(stopList)
            val features=JSONArray()
            for((i,stop)in stopList.withIndex()){
                val processed=stop.status!="pending"
                if(processed&&!showProcessed)continue
                val color=if(processed)"#8D969B"else stop.mapColor
                val priority=if(processed)"auto"else stop.priority.takeIf{it=="first"||it=="last"}?:"auto"
                val active=stop.id==selected&&!processed
                val key="hent-pin-${color.removePrefix("#")}-$priority-$active"
                if(nativePinImages.add(key))s.addImage(key,NativePinGlyph.bitmap(Color.parseColor(color),priority,active))
                val offset=offsets[stop.id]?:NativePinOffset(0f,0f)
                val name=if(navigation||labels=="numbers-only"||processed)""else stop.label.take(60)
                features.put(geoFeature(stop.point,JSONObject().put("idx",i).put("icon",key).put("name",name)
                    .put("offset",JSONArray().put(offset.x.toDouble()).put(offset.y.toDouble()))))
            }
            s.getLayerAs<SymbolLayer>("hent-native-stop-names")?.setMinZoom(if(labels=="names")15f else 16f)
            s.getSourceAs<GeoJsonSource>("hent-native-stop-source")?.setGeoJson(collection(features))
        }.onFailure{
            nativePinsReady=false;overlay.setNativeStops(false)
            s.getLayerAs<SymbolLayer>("hent-native-stop-icons")?.setProperties(visibility(Property.NONE))
            s.getLayerAs<SymbolLayer>("hent-native-stop-names")?.setProperties(visibility(Property.NONE))
            android.util.Log.w("HentMat","Native stop data unavailable; retaining local overlay.",it)
        }
    }
    fun setPreview(point: GeoPoint?) { if (pending == point) return; pending = point; drawPoints() }
    fun setFix(value: GpsFix?, guidance: Guidance?) {
        val nav=guidance!=null
        val point=value?.let{ if(nav)DisplayLocation.roadPoint(it,guidance?.progress)else it.point }
        val bearing=if(nav)value?.bearing?:displayBearing else null
        val changedMode=navigation!=nav
        if(value==fix&&point==displayPoint&&bearing==displayBearing&&!changedMode)return
        fix=value;displayPoint=point;displayBearing=bearing;navigation=nav
        if(changedMode){
            drawNativeStops()
            applyRouteWidths()
            if(!_satellite.value)style?.let{applyPalette(it)}
            if(!nav){stopMotion();map?.let{m->m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).tilt(0.0).padding(0.0,0.0,0.0,viewportBottom.toDouble()).build()))}}
            map?.let(::applyMapPitch)
            updateRenderBudget(android.os.SystemClock.uptimeMillis(),true)
            forceCamera=nav
        }
        if(nav&&value!=null&&point!=null&&value.accuracy<=65){
            motion.accept(value,point,guidance?.progress,android.os.SystemClock.uptimeMillis())
            scheduleFrame()
        }else{
            if(value==null||!nav||value.accuracy>65){motion.reset();lastPose=null}
            overlay.setVehicleFrame(point?.let{LatLng(it.latitude,it.longitude)},bearing,nav)
        }
        if(changedMode||!nav)drawPoints()
    }
    private fun pointJson(p: GeoPoint?): String = if (p == null || !p.valid) EMPTY else
        JSONObject().put("type", "FeatureCollection").put("features", JSONArray().put(
            JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
                JSONObject().put("type", "Point").put("coordinates", JSONArray().put(p.longitude).put(p.latitude))))).toString()
    private var lastDrawnGps:GeoPoint?=null
    private var lastDrawnPreview:GeoPoint?=null
    private fun drawPoints(force:Boolean=false) {
        val s=style?:return
        val gps=if(navigation)null else displayPoint
        val old=lastDrawnGps
        if(force||(old==null)!=(gps==null)||(old!=null&&gps!=null&&distanceMeters(old,gps)>=3)){
            s.getSourceAs<GeoJsonSource>("hent-alpha-gps")?.setGeoJson(pointJson(gps))
            lastDrawnGps=gps
        }
        if(force||lastDrawnPreview!=pending){
            s.getSourceAs<GeoJsonSource>("hent-alpha-preview")?.setGeoJson(pointJson(pending));lastDrawnPreview=pending
        }
    }
    private fun lineFeature(route: RoadRoute, index: Int): JSONObject {
        val coords=JSONArray()
        route.points.forEach{coords.put(JSONArray().put(it.longitude).put(it.latitude))}
        return JSONObject().put("type","Feature").put("properties",JSONObject().put("idx",index))
            .put("geometry",JSONObject().put("type","LineString").put("coordinates",coords))
    }
    private fun collection(features: JSONArray) = JSONObject().put("type","FeatureCollection").put("features",features).toString()
    private fun drawRoutes(){
        val a=JSONArray();activeRoute?.let{a.put(lineFeature(it,activeIndex))}
        val b=JSONArray();navigationRoutes.forEachIndexed{i,r->if(i!=activeIndex)b.put(lineFeature(r,i))}
        overlay.setRouteBadges(AlternativeBadges.badges(navigationRoutes,activeIndex))
        style?.getSourceAs<GeoJsonSource>("hent-beta-route")?.setGeoJson(collection(a))
        style?.getSourceAs<GeoJsonSource>("hent-beta-alt")?.setGeoJson(collection(b))
        val traffic=JSONArray()
        activeRoute?.let{r->r.trafficSections.forEach{incident->
            val coords=JSONArray()
            r.points.subList(incident.first,incident.last+1).forEach{coords.put(JSONArray().put(it.longitude).put(it.latitude))}
            traffic.put(JSONObject().put("type","Feature").put("properties",JSONObject().put("color",if(incident.severity>=2)"#D02C34"else"#E89018"))
                .put("geometry",JSONObject().put("type","LineString").put("coordinates",coords)))
        }}
        style?.getSourceAs<GeoJsonSource>("hent-traffic")?.setGeoJson(collection(traffic))
    }
    private fun drawAnchors(){
        val a=JSONArray()
        for((point,color) in listOf(startPoint to "#008753",endPoint to "#D94242"))if(point!=null)a.put(JSONObject().put("type","Feature")
            .put("properties",JSONObject().put("color",color)).put("geometry",JSONObject().put("type","Point").put("coordinates",JSONArray().put(point.longitude).put(point.latitude))))
        style?.getSourceAs<GeoJsonSource>("hent-beta-anchors")?.setGeoJson(collection(a))
    }
    fun setArchiveRoute(route:RoadRoute?){if(activeRoute!==route){activeRoute=route;activeIndex=-1;navigationRoutes=emptyList();drawRoutes()}}
    fun setRoutes(plan:PlannedTour?,guidance:Guidance?,start:GeoPoint?,end:GeoPoint?){
        val next=if(guidance!=null)guidance.route else plan?.route
        val alternatives=guidance?.routes.orEmpty();val idx=guidance?.selected?:-1
        if(next!==activeRoute||alternatives!==navigationRoutes||idx!=activeIndex){
            activeRoute=next;navigationRoutes=alternatives;activeIndex=idx;drawRoutes()
        }
        if(startPoint!=start||endPoint!=end){startPoint=start;endPoint=end;drawAnchors()}
        if(guidance==null)following=false
    }
    fun followFix(fix:GpsFix?,guidance:Guidance?){
        val next=guidance?.following==true
        if(next!=following){following=next;if(next){forceCamera=true;scheduleFrame()}}
    }
    fun setRouteBadgeHeight(height:Int){overlay.setRouteBadgeHeight(height)}
    private var viewportBottom=0
    fun setViewportPadding(bottom:Int){
        if(viewportBottom==bottom)return
        viewportBottom=bottom.coerceAtLeast(0)
        if(navigation&&following){forceCamera=true;scheduleFrame()}else map?.setPadding(0,0,0,viewportBottom)
    }
    fun camera(): GeoPoint? = map?.cameraPosition?.target?.let { GeoPoint(it.latitude, it.longitude) }
    fun center(point: GeoPoint) {
        if (!point.valid) return
        val m = map
        if (m == null) { deferredCenter = point; return }
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.latitude, point.longitude), 16.0), 350)
    }
    fun overview() {
        val m = map ?: return
        val pts = stopList.map { it.point }.filter { it.valid }
        if (pts.isEmpty()) return
        if (pts.size == 1 || pts.distinct().size == 1) { center(pts.first()); return }
        val builder = LatLngBounds.Builder()
        pts.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
        try { m.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), (56 * activity.resources.displayMetrics.density).toInt()), 350) } catch (_: Exception) {}
    }
    fun start() = mapView.onStart()
    fun resume(){mapView.onResume();resumed=true;forceCamera=true;updateRenderBudget(android.os.SystemClock.uptimeMillis(),true);scheduleFrame()}
    fun pause(){resumed=false;view.removeCallbacks(cameraFrame);cameraFramePending=false;mapView.onPause()}
    fun stop() = mapView.onStop()
    fun lowMemory() = mapView.onLowMemory()
    fun save(out: Bundle) {
        val c = map?.cameraPosition
        if (c != null) { c.target?.let { out.putDouble("lat", it.latitude); out.putDouble("lon", it.longitude) }; out.putDouble("zoom", c.zoom) }
        val bundle = Bundle(); mapView.onSaveInstanceState(bundle); out.putBundle("map", bundle)
    }
    fun destroy() { destroyed = true;stopMotion(); ++generation; handler.removeCallbacksAndMessages(null); mapView.onDestroy() }
}

