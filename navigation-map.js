/* Hent Mat – carte vectorielle claire, préparation en 2D et navigation en perspective. */
(function(root){
  'use strict';
  const CDN='https://unpkg.com/maplibre-gl@4.7.1/dist/';
  const STYLE='https://tiles.openfreemap.org/styles/liberty';
  const ATTR='© <a href="https://openfreemap.org/" target="_blank" rel="noopener">OpenFreeMap</a> © <a href="https://openmaptiles.org/" target="_blank" rel="noopener">OpenMapTiles</a> · <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a>';
  const colors={water:'#b2d8ec',land:'#edf0f3',park:'#cde8d1',wood:'#bcdcc4',grass:'#d8ebd9',road:'#b5bec8',roadDark:'#a6b0bd',roadEdge:'#8997a7',minor:'#fcfdfe',minorEdge:'#c4ccd4',building:'#dce2e8',text:'#394957'};
  // Original delivery-vehicle position symbol. Its front points in the direction of travel.
  const carSVG='<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><ellipse cx="33" cy="37" rx="19" ry="24" fill="#18314b" opacity=".15"/><path d="M32 2 38 11H26Z" fill="#2668d8" stroke="#fff" stroke-width="1.3"/><rect x="16" y="17" width="5" height="12" rx="2" fill="#243747"/><rect x="43" y="17" width="5" height="12" rx="2" fill="#243747"/><rect x="16" y="44" width="5" height="11" rx="2" fill="#243747"/><rect x="43" y="44" width="5" height="11" rx="2" fill="#243747"/><path d="M24 13H40Q45 13 45 21V53Q45 59 39 59H25Q19 59 19 53V21Q19 13 24 13Z" fill="#fff" stroke="#243747" stroke-width="2.2"/><path d="M23 20Q23 17 26 17H38Q41 17 41 20L40 26H24Z" fill="#516a82"/><rect x="23" y="29" width="18" height="22" rx="3" fill="#edf2f5" stroke="#cfdae2" stroke-width="1"/><path d="M24 49H40" stroke="#2e975f" stroke-width="3" stroke-linecap="round"/><path d="M25 54H29M35 54H39" stroke="#dc695c" stroke-width="2.4" stroke-linecap="round"/></svg>';
  root.HentCarSVG=carSVG;
  let loadPromise,stylePromise,adapterPromise;
  function timeout(p,ms){let timer;return Promise.race([p,new Promise((_,no)=>timer=setTimeout(()=>no(Error('Carte indisponible')),ms))]).finally(()=>clearTimeout(timer))}
  function load(){if(root.maplibregl)return Promise.resolve(root.maplibregl);if(loadPromise)return loadPromise;
    loadPromise=timeout(new Promise((resolve,reject)=>{if(!document.querySelector('link[data-hent-maplibre]')){const css=document.createElement('link');css.rel='stylesheet';css.href=CDN+'maplibre-gl.css';css.dataset.hentMaplibre='1';document.head.append(css)}const script=document.createElement('script');script.src=CDN+'maplibre-gl.js';script.onload=()=>root.maplibregl?resolve(root.maplibregl):reject(Error('Carte indisponible'));script.onerror=()=>{script.remove();reject(Error('Carte indisponible'))};document.head.append(script)}),10000).catch(e=>{loadPromise=null;throw e});
    return loadPromise;
  }
  function loadAdapter(){if(root.L?.maplibreGL)return Promise.resolve();if(adapterPromise)return adapterPromise;
    adapterPromise=timeout(new Promise((resolve,reject)=>{const script=document.createElement('script');script.src='leaflet-maplibre-gl.js';script.onload=()=>root.L?.maplibreGL?resolve():reject(Error('Adaptateur carte indisponible'));script.onerror=()=>{script.remove();reject(Error('Adaptateur carte indisponible'))};document.head.append(script)}),8000).catch(e=>{adapterPromise=null;throw e});return adapterPromise;
  }
  function makeStyle(base,mode){
    const st=JSON.parse(JSON.stringify(base));st.name='Hent Mat · Clair';
    const byId=(id)=>st.layers.find(l=>l.id===id);
    function paint(id,values){const l=byId(id);if(l)Object.assign(l.paint??={},values)}
    function hide(id){const l=byId(id);if(l)Object.assign(l.layout??={},{visibility:'none'})}
    paint('background',{'background-color':colors.land});
    paint('landuse_residential',{'fill-color':['interpolate',['linear'],['zoom'],9,'#e3e7ec',13,'#e9edf0'],'fill-opacity':.88});
    paint('park',{'fill-color':colors.park,'fill-opacity':.95,'fill-outline-color':colors.park});hide('park_outline');
    paint('landcover_wood',{'fill-color':colors.wood,'fill-opacity':.86});paint('landcover_grass',{'fill-color':colors.grass,'fill-opacity':.82});
    const wet=byId('landcover_wetland');if(wet){delete wet.paint['fill-pattern'];Object.assign(wet.paint,{'fill-color':'#c6e4da','fill-opacity':.75})}
    ['landuse_pitch','landuse_track','landuse_cemetery'].forEach(id=>paint(id,{'fill-color':'#d8e6d5'}));
    ['landuse_hospital','landuse_school'].forEach(id=>paint(id,{'fill-color':'#e2e8ee'}));
    paint('water',{'fill-color':colors.water});['waterway_tunnel','waterway_river','waterway_other'].forEach(id=>paint(id,{'line-color':'#a6cfe7'}));
    paint('landcover_sand',{'fill-color':'#ebe5d7'});
    const area=byId('road_area_pattern');if(area){delete area.paint['fill-pattern'];Object.assign(area.paint,{'fill-color':'#e8ebee','fill-opacity':.85})}
    paint('building',{'fill-color':colors.building,'fill-outline-color':'#ccd5de','fill-opacity':.88});
    paint('building-3d',{'fill-extrusion-color':'#d7e0e7','fill-extrusion-opacity':.72});if(mode==='plan')hide('building-3d');
    // Gray road hierarchy, wider contrast on primary/secondary axes. Keep all filters, direction arrows and road names from the open style.
    for(const l of st.layers){
      const id=l.id;if(l.type==='line'&&/^(road|bridge|tunnel)_/.test(id)){
        const p=l.paint??={};
        if(/rail/.test(id)){p['line-color']=/hatching/.test(id)?'#9da8b5':'#b0bac4';continue}
        if(/path_pedestrian/.test(id)){p['line-color']='#d1d8dd';continue}
        const major=/motorway|trunk_primary|secondary_tertiary|(^|_)link(_|$)/.test(id),isCasing=id.endsWith('_casing');
        if(major){p['line-color']=isCasing?colors.roadEdge:/motorway|trunk_primary/.test(id)?colors.roadDark:colors.road;}
        else{p['line-color']=isCasing?colors.minorEdge:colors.minor;}
        const original=p['line-width'];if(Array.isArray(original)&&original[0]==='interpolate'){const copy=original.slice();for(let i=4;i<copy.length;i+=2){if(typeof copy[i]==='number')copy[i]*=major?1.12:1.04;}p['line-width']=copy;}
        if(id.startsWith('tunnel_'))p['line-opacity']=.72;
      }else if(l.type==='symbol'&&l['source-layer']==='transportation_name'&&l.layout?.['text-field']){
        Object.assign(l.paint??={}, {'text-color':colors.text,'text-halo-color':'#f8fafc','text-halo-width':1.4,'text-halo-blur':.1});
        if(/path/.test(id))Object.assign(l.paint,{'text-color':'#76838e'});
      }else if(l.type==='symbol'&&l['source-layer']==='place'){
        Object.assign(l.paint??={}, {'text-color':'#354c60','text-halo-color':'#f8fafb','text-halo-width':1.4,'text-halo-blur':.1});
      }
    }
    // Hide low-priority points of interest, keeping higher priority transport landmarks and all place/street names.
    hide('poi_r20');hide('poi_r7');if(mode==='nav')hide('poi_r1');
    return st;
  }
  async function getStyle(mode){if(!stylePromise){const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),9000);stylePromise=fetch(STYLE,{signal:controller.signal}).then(r=>{if(!r.ok)throw Error('Style indisponible');return r.json()}).then(st=>{if(!Array.isArray(st.layers)||!st.sources)throw Error('Style invalide');return st;}).finally(()=>clearTimeout(timer)).catch(e=>{stylePromise=null;throw e})}return makeStyle(await stylePromise,mode);}
  root.HentMapStyle=makeStyle;
  // Keep the existing Leaflet planner and its numbered/animated markers; replace only its background.
  class PlanMap{
    constructor(L,map,raster){this.L=L;this.map=map;this.raster=raster;this.layer=null;this.pending=false;this.paused=false;this.generation=0;this.resume()}
    ensureRaster(){if(!this.map.hasLayer(this.raster))this.raster.addTo(this.map)}
    async resume(){this.paused=false;if(this.layer&&!this.pending)return;this.ensureRaster();if(this.layer||this.pending)return;const gen=++this.generation;this.pending=true;
      try{await load();if(this.paused||gen!==this.generation)return;const style=await getStyle('plan');await loadAdapter();if(this.paused||gen!==this.generation)return;
        let pane=this.map.getPane('hentVectorPane');if(!pane){pane=this.map.createPane('hentVectorPane');pane.style.zIndex='201';pane.style.pointerEvents='none'}pane.style.opacity='0';
        const layer=this.L.maplibreGL({style,pane:'hentVectorPane',interactive:false,attribution:ATTR,padding:.08,maxPitch:0});this.layer=layer;layer.addTo(this.map);const gl=layer.getMaplibreMap();
        const fail=()=>{if(gen!==this.generation)return;this.fallback(gen)};
        this.timer=setTimeout(fail,15000);gl.once('load',()=>{if(gen!==this.generation||this.paused)return;clearTimeout(this.timer);pane.style.opacity='1';this.pending=false;this.map.getContainer().classList.add('hent-vector-ready');if(this.map.hasLayer(this.raster))this.map.removeLayer(this.raster)});
        gl.on('error',()=>{if(this.pending)fail()});gl.on('webglcontextlost',fail);
      }catch(e){if(gen===this.generation)this.fallback(gen)}}
    fallback(gen){if(gen!==this.generation)return;this.suspend();this.paused=false;this.ensureRaster()}
    suspend(){this.paused=true;this.generation++;this.pending=false;clearTimeout(this.timer);if(this.layer){try{if(this.map.hasLayer(this.layer))this.map.removeLayer(this.layer)}catch(e){/* raster below remains usable */}this.layer=null}this.map.getContainer().classList.remove('hent-vector-ready');const pane=this.map.getPane('hentVectorPane');if(pane)pane.style.opacity='0'}
  }
  class NavMap{
    constructor(container,onFree,onReady){this.container=container;this.onFree=onFree;this.onReady=onReady;this.map=null;this.ready=false;this.dead=false;this.positions=[];this.route=null;this.pos=null;this.markers=[];this.follow=true;this.bearing=0;this.zoom=16.5;this.start()}
    async start(){try{const [lib,style]=await Promise.all([load(),getStyle('nav')]);if(this.dead)return;
      if(typeof lib.supported==='function'&&!lib.supported())throw Error('WebGL indisponible');this.lib=lib;this.container.style.display='block';
      this.map=new lib.Map({container:this.container,style,center:this.pos?[this.pos.lon,this.pos.lat]:[-3.57,48.275],zoom:this.zoom,pitch:49,bearing:0,maxPitch:58,attributionControl:{compact:false}});
      this.map.on('dragstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('zoomstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('rotatestart',e=>{if(e.originalEvent)this.onFree()});
      this.map.on('error',()=>{if(!this.ready)this.fail()});this.map.on('webglcontextlost',()=>this.fail());this.timer=setTimeout(()=>{if(!this.ready)this.fail()},15000);
      this.map.once('load',()=>{if(this.dead)return;clearTimeout(this.timer);this.map.addSource('hent-route',{type:'geojson',data:{type:'FeatureCollection',features:[]}});
        const before=this.map.getStyle().layers.find(l=>l.id==='highway-name-minor')?.id;
        const line=(id,color,width,opacity)=>this.map.addLayer({id,type:'line',source:'hent-route',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':color,'line-width':width,'line-opacity':opacity}},before);
        line('hent-route-halo','#f8fbff',14,.98);line('hent-route-outline','#2052ad',10.5,1);line('hent-route-line','#3478e8',7.5,1);
        this.ready=true;this.onReady(true);this.map.resize();this.setRoute(this.route);this.setStops(this.positions);if(this.pos)this.update(this.pos,this.bearing,this.zoom,this.follow);});
    }catch(e){this.fail()}}
    fail(){if(this.dead)return;this.destroy();this.onReady(false)}
    setRoute(geo){this.route=geo;if(this.ready)this.map.getSource('hent-route').setData(geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setStops(stops){this.positions=stops;if(!this.ready)return;this.markers.forEach(m=>m.remove());this.markers=[];
      stops.slice(0,20).forEach((s,i)=>{const el=document.createElement('div');el.className='nav-stop-marker'+(i===0?' active':'');el.textContent=String(i+1);el.title=s.address||s.name||'';this.markers.push(new this.lib.Marker({element:el,anchor:'center'}).setLngLat([s.point.lon,s.point.lat]).addTo(this.map))})}
    update(p,heading,zoom,follow=true){this.pos=p;this.bearing=heading??this.bearing;this.zoom=zoom;this.follow=follow;if(!this.ready)return;
      if(!this.car){const el=document.createElement('div');el.className='nav-car';el.innerHTML=carSVG;this.car=new this.lib.Marker({element:el,rotationAlignment:'map',pitchAlignment:'viewport',anchor:'center'}).setLngLat([p.lon,p.lat]).addTo(this.map)}
      this.car.setLngLat([p.lon,p.lat]);this.car.setRotation(this.bearing);
      if(follow){const sheet=document.getElementById('tour').offsetHeight,top=document.getElementById('navHud').offsetHeight,visible=Math.max(50,this.container.clientHeight-top-sheet),offset=top+visible*.72-this.container.clientHeight/2;this.map.easeTo({center:[p.lon,p.lat],bearing:this.bearing,zoom,pitch:49,offset:[0,offset],duration:450,essential:true});}}
    destroy(){this.dead=true;this.ready=false;clearTimeout(this.timer);if(this.map){try{this.map.remove()}catch(e){}this.map=null}this.container.style.display='none'}
  }
  root.HentPlanMap=PlanMap;root.HentNavMap=NavMap;
})(window);
