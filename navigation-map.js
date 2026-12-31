/* Hent Mat – carte vectorielle claire, préparation en 2D et navigation en perspective. */
(function(root){
  'use strict';
  const CDN='https://unpkg.com/maplibre-gl@4.7.1/dist/';
  const STYLE='https://tiles.openfreemap.org/styles/liberty';
  const ATTR='© <a href="https://openfreemap.org/" target="_blank" rel="noopener">OpenFreeMap</a> © <a href="https://openmaptiles.org/" target="_blank" rel="noopener">OpenMapTiles</a> · <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a>';
  const baseColors={water:'#b2d8ec',land:'#edf0f3',park:'#cde8d1',wood:'#bcdcc4',grass:'#d8ebd9',road:'#b5bec8',roadDark:'#a6b0bd',roadEdge:'#8997a7',minor:'#fcfdfe',minorEdge:'#c4ccd4',building:'#dce2e8',text:'#394957'};
  // Original delivery-vehicle position symbol. Its front points in the direction of travel.
  const carSVG='<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><ellipse cx="33" cy="37" rx="19" ry="24" fill="#18314b" opacity=".15"/><path d="M32 2 38 11H26Z" fill="#2668d8" stroke="#fff" stroke-width="1.3"/><g class="nav-wheel-front"><rect x="16" y="17" width="5" height="12" rx="2" fill="#243747"/></g><g class="nav-wheel-front"><rect x="43" y="17" width="5" height="12" rx="2" fill="#243747"/></g><rect x="16" y="44" width="5" height="11" rx="2" fill="#243747"/><rect x="43" y="44" width="5" height="11" rx="2" fill="#243747"/><g class="nav-car-body"><path d="M24 13H40Q45 13 45 21V53Q45 59 39 59H25Q19 59 19 53V21Q19 13 24 13Z" fill="#fff" stroke="#243747" stroke-width="2.2"/><path d="M23 20Q23 17 26 17H38Q41 17 41 20L40 26H24Z" fill="#516a82"/><rect x="23" y="29" width="18" height="22" rx="3" fill="#edf2f5" stroke="#cfdae2" stroke-width="1"/><path d="M24 49H40" stroke="#2e975f" stroke-width="3" stroke-linecap="round"/><path d="M25 54H29M35 54H39" stroke="#dc695c" stroke-width="2.4" stroke-linecap="round"/></g></svg>';
  const arrowSVG='<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><circle cx="32" cy="33" r="25" fill="#e9f2ff" opacity=".8" stroke="#fff" stroke-width="2"/><g class="nav-car-body"><path d="M32 6 55 54 32 43 9 54Z" fill="#143a80" opacity=".18" transform="translate(0 2)"/><path d="M32 5 54 53 32 42 10 53Z" fill="#286bd6" stroke="#fff" stroke-width="3.5" stroke-linejoin="round"/><path d="M32 9 32 39 13 49Z" fill="#78a8ff" opacity=".6"/></g></svg>';
  const vanSVG='<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><ellipse cx="33" cy="34" rx="18" ry="27" fill="#18314b" opacity=".15"/><g class="nav-wheel-front"><rect x="14" y="12" width="6" height="13" rx="3" fill="#263544"/></g><g class="nav-wheel-front"><rect x="44" y="12" width="6" height="13" rx="3" fill="#263544"/></g><rect x="14" y="44" width="6" height="13" rx="3" fill="#263544"/><rect x="44" y="44" width="6" height="13" rx="3" fill="#263544"/><g class="nav-car-body"><rect x="18" y="3" width="28" height="58" rx="9" fill="#fff" stroke="#214b3a" stroke-width="2.4"/><path d="M22 13 Q22 9 27 9H37Q42 9 42 13L40 20H24Z" fill="#55839a"/><rect x="22" y="24" width="20" height="30" rx="3" fill="#e0eee6" stroke="#b3c9b9"/><path d="M24 39Q32 29 40 39L32 45Z" fill="#238456"/><path d="M32 51V58" stroke="#aac0b2" stroke-width="1.5"/><path d="M20 53H24M40 53H44" stroke="#c94747" stroke-width="3" stroke-linecap="round"/></g></svg>';
  const truckSVG='<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><ellipse cx="33" cy="34" rx="20" ry="27" fill="#18314b" opacity=".15"/><g class="nav-wheel-front"><rect x="13" y="9" width="7" height="13" rx="3" fill="#243747"/></g><g class="nav-wheel-front"><rect x="44" y="9" width="7" height="13" rx="3" fill="#243747"/></g><path d="M13 41H20V56H13ZM44 41H51V56H44Z" fill="#243747"/><g class="nav-car-body"><rect x="18" y="3" width="28" height="23" rx="6" fill="#286bd6" stroke="#17396d" stroke-width="2"/><path d="M23 8H41L40 15H24Z" fill="#b9ddf5"/><rect x="16" y="24" width="32" height="37" rx="4" fill="#fff" stroke="#243747" stroke-width="2.2"/><path d="M20 30H44M20 35H44" stroke="#d8e4eb" stroke-width="1.6"/><path d="M23 53H41" stroke="#9bb7ca" stroke-width="2"/><path d="M19 58H24M40 58H45" stroke="#dc4f4f" stroke-width="3" stroke-linecap="round"/></g></svg>';
  const vehicles={arrow:{name:'Flèche',svg:arrowSVG},car:{name:'Voiture',svg:carSVG},van:{name:'Fourgon',svg:vanSVG},truck:{name:'Camion',svg:truckSVG}};
  const vehicleId=id=>Object.prototype.hasOwnProperty.call(vehicles,id)?id:'arrow';
  root.HentVehicleId=vehicleId;
  root.HentVehicleSVG=id=>id==='dot'?'<svg viewBox="0 0 64 64" xmlns="http://www.w3.org/2000/svg"><circle cx="32" cy="32" r="24" fill="#d9e8ff" opacity=".8"/><circle cx="32" cy="32" r="12" fill="#286bd6" stroke="#fff" stroke-width="4"/></svg>':vehicles[vehicleId(id)].svg;
  root.HentCarSVG=carSVG;
  root.HentVehiclePicker=function(container,selected,change){
    if(!container)return;
    const current=vehicleId(selected);container.replaceChildren();
    for(const [id,v] of Object.entries(vehicles)){
      const b=document.createElement('button');b.type='button';b.dataset.vehicle=id;b.className='vehicle-choice';b.setAttribute('aria-pressed',String(id===current));
      const preview=document.createElement('span');preview.className='vehicle-preview';preview.setAttribute('aria-hidden','true');preview.innerHTML=v.svg;
      const label=document.createElement('span');label.textContent=v.name;b.append(preview,label);
      b.onclick=()=>{for(const child of container.children)child.setAttribute('aria-pressed',String(child===b));change(id)};container.append(b)
    }
  };
  // The marker transform is owned by MapLibre/Leaflet; only animate its SVG
  // internals. Applying tilt to the marker itself would move/rotate the anchor.
  function paintCarMotion(el,p){
    if(!el)return;const svg=el.querySelector('svg');if(!svg)return;
    const steer=(p.steer||0).toFixed(1)+'deg',bank=(p.bank||0).toFixed(1)+'deg';
    if(svg.style.getPropertyValue('--car-steer')!==steer)svg.style.setProperty('--car-steer',steer);
    if(svg.style.getPropertyValue('--car-bank')!==bank)svg.style.setProperty('--car-bank',bank);
  }
  root.HentPaintCarMotion=paintCarMotion;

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
    const st=JSON.parse(JSON.stringify(base));const theme=root.HentTheme||'hent';st.name='Hent Mat · '+theme;
    const palettes={
      hent:{land:'#f4f3ef',water:'#afd5e5',park:'#dce9d8',wood:'#d8e2d4',grass:'#eeefe9',road:'#aab5bf',roadDark:'#9aa9b5',roadEdge:'#8495a0',minor:'#fdfdfb',minorEdge:'#bbc5ca',building:'#c5c9ca',text:'#354857'},
      glacier:{land:'#edf2f8',water:'#b8dbee',park:'#d0e7dc',wood:'#bddecf',grass:'#dcece3',road:'#b1bfce',roadDark:'#9aaebe',roadEdge:'#8398ad',minor:'#fff',minorEdge:'#c5d0de',building:'#d6e0ec',text:'#324e68'},
      sand:{land:'#f4ecdf',water:'#b8d6dd',park:'#d9e3be',wood:'#cad8b6',grass:'#e4e9cf',road:'#c6b5a1',roadDark:'#a99883',roadEdge:'#978771',minor:'#fffaf0',minorEdge:'#d3c3af',building:'#e3d8c6',text:'#544737'}
    };
    const colors={...baseColors,...(palettes[theme]||{})};
    const nav=mode==='nav';
    // Pale building footprints; road outlines explicitly stand apart from the terrain.
    const soften=(a,b,t)=>'#'+[1,3,5].map(i=>Math.round(parseInt(a.slice(i,i+2),16)*(1-t)+parseInt(b.slice(i,i+2),16)*t).toString(16).padStart(2,'0')).join('');
    const buildingColor=nav?soften(colors.building,colors.land,.35):colors.building;
    const buildingPaint={'fill-color':buildingColor,'fill-outline-color':nav?soften(buildingColor,colors.roadEdge,.16):'#9da7ab',
      'fill-opacity':nav?['interpolate',['linear'],['zoom'],14,.1,15.5,.4,17,.75]:['interpolate',['linear'],['zoom'],14,.25,15.5,.85,17,1]};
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
    paint('landcover_sand',{'fill-color':'#ebe5d7'});for(const l of st.layers){if(l.type==='fill'&&/farmland|farmyard|agricultur|orchard/.test(l.id))Object.assign(l.paint??={}, {'fill-color':colors.land,'fill-opacity':.6});}
    const area=byId('road_area_pattern');if(area){delete area.paint['fill-pattern'];Object.assign(area.paint,{'fill-color':'#e8ebee','fill-opacity':.85})}
    for(const l of st.layers){
      if(l.type==='fill'&&(l['source-layer']==='building'||l.id==='building')){
        l.minzoom=14;delete l.maxzoom;delete l.filter;Object.assign(l.layout??={}, {visibility:'visible'});
        Object.assign(l.paint??={}, buildingPaint);
      }
      if(l.type==='symbol'&&l['source-layer']==='housenumber'){l.minzoom=nav?18:16.5;delete l.maxzoom;Object.assign(l.layout??={}, {visibility:'visible'});Object.assign(l.paint??={}, {'text-color':colors.text,'text-halo-color':'#f8fafb','text-halo-width':1.2});}
    }
    // Liberty's style may change: add a flat building layer if none exists.
    const buildingSource=st.layers.find(l=>l['source-layer']==='building')?.source||Object.keys(st.sources).find(k=>st.sources[k].type==='vector'&&/openmaptiles/i.test(k));
    if(buildingSource&&!st.layers.some(l=>l.type==='fill'&&l['source-layer']==='building')){
      const layer={id:'hent-buildings',type:'fill',source:buildingSource,'source-layer':'building',minzoom:14,paint:{...buildingPaint}};
      const index=st.layers.findIndex(l=>l['source-layer']==='transportation'||l.type==='symbol');st.layers.splice(index<0?st.layers.length:index,0,layer);
    }
    // Extrusions only at street level in navigation, using provider heights.
    for(const l of st.layers)if(l.type==='fill-extrusion'&&l['source-layer']==='building')hide(l.id);
    if(buildingSource&&mode==='nav'){
      const l={id:'hent-building-relief',type:'fill-extrusion',source:buildingSource,'source-layer':'building',minzoom:17.5,
        filter:['all',['has','render_height'],['>', ['get','render_height'],0]],
        layout:{visibility:root.HentBuildings3d===false?'none':'visible'},
        paint:{'fill-extrusion-color':buildingColor,
          'fill-extrusion-height':['*',['min',['get','render_height'],24],.28],
          'fill-extrusion-base':['*',['min',['coalesce',['get','render_min_height'],0],24],.28],
          'fill-extrusion-opacity':.56}};
      // Put relief below road strokes, not directly above the roads.
      const i=st.layers.findIndex(x=>x.type==='line'&&x['source-layer']==='transportation');const j=st.layers.findIndex(x=>x.type==='symbol'&&x['source-layer']==='transportation_name');
      st.layers.splice(i>=0?i:j>=0?j:st.layers.length,0,l);
    }
    // Gray road hierarchy, wider contrast on primary/secondary axes. Keep all filters, direction arrows and road names from the open style.
    for(const l of st.layers){
      const id=l.id;if(l.type==='line'&&/^(road|bridge|tunnel)_/.test(id)){
        const p=l.paint??={};
        if(/rail/.test(id)){p['line-color']=/hatching/.test(id)?'#9da8b5':'#b0bac4';continue}
        if(/path_pedestrian/.test(id)){p['line-color']='#d1d8dd';continue}
        const major=/motorway|trunk_primary|secondary_tertiary|(^|_)link(_|$)/.test(id),isCasing=id.endsWith('_casing');
        if(major){p['line-color']=isCasing?colors.roadEdge:/motorway|trunk_primary/.test(id)?colors.roadDark:colors.road;}
        else{p['line-color']=isCasing?(nav?soften(colors.minorEdge,colors.roadEdge,.55):colors.minorEdge):colors.minor;}
        const original=p['line-width'];if(Array.isArray(original)&&original[0]==='interpolate'){const copy=original.slice();for(let i=4;i<copy.length;i+=2){if(typeof copy[i]==='number')copy[i]*=major?1.12:nav?1.30:1.04;}p['line-width']=copy;}
        if(nav&&!major&&!/path|track/.test(id)){
          // Keep the existing source geometry and filter. Make local/side
          // streets legible earlier without drawing extra nonexistent roads.
          l.minzoom=Math.min(l.minzoom??0,13);
          if(typeof original==='number')p['line-width']=original*1.30;
        }
        if(id.startsWith('tunnel_'))p['line-opacity']=.72;
      }else if(l.type==='symbol'&&l['source-layer']==='transportation_name'&&l.layout?.['text-field']){
        Object.assign(l.paint??={}, {'text-color':colors.text,'text-halo-color':'#f8fafc','text-halo-width':1.4,'text-halo-blur':.1});
        if(/path/.test(id))Object.assign(l.paint,{'text-color':'#76838e'});
      }else if(l.type==='symbol'&&l['source-layer']==='place'){
        Object.assign(l.paint??={}, {'text-color':'#354c60','text-halo-color':'#f8fafb','text-halo-width':1.4,'text-halo-blur':.1,'text-opacity':['step',['zoom'],['match',['get','class'],['hamlet','isolated_dwelling','locality'],0,1],nav?15:13.5,1]});
      }
    }
    // Delivery-first map: hide preprinted POI/transport symbols and their labels,
    // but keep the vector source itself for professional address discovery.
    // Preserve road shields, street/place names, house numbers and road geometry.
    for(const l of st.layers){
      if(l.type!=='symbol')continue;
      const source=String(l['source-layer']||'').toLowerCase(),id=String(l.id||'').toLowerCase();
      const poi=/^(poi|points?_of_interest)(_|$)/.test(source)||/^(poi|points?_of_interest)(_|$)/.test(id);
      const transport=/^(aerodrome|airport|transit|public_transport|railway|rail_station|bus_stop|bus_station|ferry_terminal|transport_stop)(_|$)/.test(source)||/(^|[-_])(airport|aerodrome|bus[-_](stop|station)|rail(way)?[-_]station|train[-_]station|transit[-_]stop|public[-_]transport|ferry[-_]terminal)([-_]|$)/.test(id);
      const decorative=/^(mountain_peak|peak|natural_point|attraction)(_|$)/.test(source)||/^(mountain_peak|peak|attraction)(_|$)/.test(id);
      if(poi||transport||decorative){hide(l.id);continue;}
      // For remaining non-road symbol layers, retain useful geographic text
      // (e.g. park/water names), not arbitrary sprite pictograms.
      if(l.layout?.['icon-image']!=null&&!['transportation','transportation_name'].includes(source)&&!/(^|[-_])(road|highway|motorway|shield|oneway)([-_]|$)/.test(id)){
        if(l.layout['text-field']!=null)delete l.layout['icon-image'];
        else hide(l.id);
      }
    }
    if(root.HentDark){const dark=v=>{if(typeof v==='string'&&/^#[0-9a-f]{6}$/i.test(v)){const r=parseInt(v.slice(1,3),16),g=parseInt(v.slice(3,5),16),b=parseInt(v.slice(5,7),16),l=(r+g+b)/3;return '#'+[r,g,b].map(c=>Math.round(Math.max(0,Math.min(255,235-l*.78+(c-l)*.65)))).map(n=>n.toString(16).padStart(2,'0')).join('')}return Array.isArray(v)?v.map(dark):v};for(const l of st.layers){for(const k of Object.keys(l.paint||{}))if(k.endsWith('-color'))l.paint[k]=dark(l.paint[k])}}
    if(theme==='contrast'){for(const l of st.layers){if(l.type==='symbol'&&l.layout?.['text-field'])Object.assign(l.paint??={}, {'text-color':'#f1f3f5','text-halo-color':'#171e24','text-halo-width':1.4});if(l.id==='background')Object.assign(l.paint??={}, {'background-color':'#23292e'})}}
    return st;
  }
  // IGN orthophotography (France) using the public Géoplateforme WMTS, tile matrix PM.
  const ORTHO_URL='https://data.geopf.fr/wmts?SERVICE=WMTS&VERSION=1.0.0&REQUEST=GetTile&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&FORMAT=image/jpeg';
  const ORTHO_ATTR='© <a href="https://www.ign.fr/">IGN – BD ORTHO®</a>';
  function orthoStyle(st){
    const backgrounds=st.layers.filter(l=>['background','fill','fill-extrusion','hillshade','raster'].includes(l.type)).map(l=>({id:l.id,visibility:l.layout?.visibility==='none'?'none':'visible'}));
    st.sources['hent-ortho']={type:'raster',tiles:[ORTHO_URL],tileSize:256,maxzoom:19,attribution:ORTHO_ATTR};
    st.layers.unshift({id:'hent-ortho',type:'raster',source:'hent-ortho',layout:{visibility:'none'},paint:{'raster-fade-duration':0}});
    st.metadata={...(st.metadata||{}),hentOrthoLayers:backgrounds};return st;
  }
  function toggleOrtho(gl,on){
    if(!gl?.getLayer('hent-ortho'))return;
    const layers=gl.getStyle()?.metadata?.hentOrthoLayers||[];
    for(const l of layers){if(gl.getLayer(l.id))gl.setLayoutProperty(l.id,'visibility',on?'none':l.visibility)}
    gl.setLayoutProperty('hent-ortho','visibility',on?'visible':'none');
  }
  root.HentOrthoStyle=orthoStyle;root.HentOrthoToggle=toggleOrtho;
  root.HentOrthoRaster=(L)=>L.tileLayer(ORTHO_URL,{maxNativeZoom:19,maxZoom:19,attribution:ORTHO_ATTR});
  async function getStyle(mode){if(!stylePromise){const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),9000);stylePromise=fetch(STYLE,{signal:controller.signal}).then(r=>{if(!r.ok)throw Error('Style indisponible');return r.json()}).then(st=>{if(!Array.isArray(st.layers)||!st.sources)throw Error('Style invalide');return st;}).finally(()=>clearTimeout(timer)).catch(e=>{stylePromise=null;throw e})}return orthoStyle(makeStyle(await stylePromise,mode));}
  root.HentMapStyle=makeStyle;
  // Keep credits visible on display, then make them collapsible. The native
  // Leaflet attribution control continues updating when the provider changes.
  root.HentCompactAttribution=function(L,map){
    if(map._hentCredits)return map._hentCredits;
    const container=map.getContainer(),control=L.control({position:'bottomright'});let button,timer;
    function set(open){container.classList.toggle('hent-credits-collapsed',!open);button?.setAttribute('aria-expanded',String(open))}
    function show(){clearTimeout(timer);set(true);timer=setTimeout(()=>set(false),5000)}
    control.onAdd=()=>{button=L.DomUtil.create('button','hent-credit-button');button.type='button';button.textContent='ⓘ';button.title='Sources de la carte';button.setAttribute('aria-label','Afficher ou masquer les sources de la carte');L.DomEvent.disableClickPropagation(button);button.onclick=()=>{clearTimeout(timer);set(container.classList.contains('hent-credits-collapsed'))};return button};
    control.addTo(map);show();map.on('unload',()=>clearTimeout(timer));map._hentCredits={show};return map._hentCredits;
  };
  // Keep the existing Leaflet planner and its numbered/animated markers; replace only its background.
  class PlanMap{
    constructor(L,map,raster){this.L=L;this.map=map;this.raster=raster;this.satellite=false;this.ortho=root.HentOrthoRaster(L);this.layer=null;this.pending=false;this.paused=false;this.generation=0;this.initialReady=new Promise(r=>this.resolveInitial=r);this.resume()}
    pois(){const gl=this.layer?.getMaplibreMap?.();if(!gl||this.pending)return [];const result=[];for(const [id,src] of Object.entries(gl.getStyle()?.sources||{})){if(src.type!=='vector')continue;try{for(const f of gl.querySourceFeatures(id,{sourceLayer:'poi'})){const c=f.geometry?.coordinates,p=f.properties||{};if(f.geometry?.type==='Point'&&p.name&&Array.isArray(c)&&c.every(Number.isFinite))result.push({name:p.name,point:{lat:c[1],lon:c[0]},category:p.class||p.subclass||''})}}catch{}}return result}
    ensureRaster(){const active=this.satellite?this.ortho:this.raster,other=this.satellite?this.raster:this.ortho;if(this.map.hasLayer(other))this.map.removeLayer(other);if(!this.map.hasLayer(active))active.addTo(this.map)}
    setSatellite(on){this.satellite=!!on;if(this.layer&&!this.pending){toggleOrtho(this.layer.getMaplibreMap(),this.satellite);this.map._hentCredits?.show();}else if(!this.paused)this.ensureRaster()}
    async resume(){this.paused=false;if(this.layer&&!this.pending)return;this.ensureRaster();if(this.layer||this.pending)return;const gen=++this.generation;this.pending=true;this.startupTimer=setTimeout(()=>this.fallback(gen),10000);
      try{const [,style]=await Promise.all([load(),getStyle('plan')]);if(this.paused||gen!==this.generation)return;await loadAdapter();if(this.paused||gen!==this.generation)return;
        let pane=this.map.getPane('hentVectorPane');if(!pane){pane=this.map.createPane('hentVectorPane');pane.style.zIndex='201';pane.style.pointerEvents='none'}pane.style.opacity='0';
        const layer=this.L.maplibreGL({style,pane:'hentVectorPane',interactive:false,attribution:ATTR,padding:.08,maxPitch:0,maxZoom:18});this.layer=layer;layer.addTo(this.map);const gl=layer.getMaplibreMap();
        const fail=()=>{if(gen!==this.generation)return;this.fallback(gen)};
        this.timer=setTimeout(fail,15000);gl.once('load',()=>{if(gen!==this.generation||this.paused)return;clearTimeout(this.timer);clearTimeout(this.startupTimer);pane.style.opacity='1';this.pending=false;toggleOrtho(gl,this.satellite);this.map.getContainer().classList.add('hent-vector-ready');for(const tile of [this.raster,this.ortho])if(this.map.hasLayer(tile))this.map.removeLayer(tile);this.map._hentCredits?.show();this.resolveInitial?.();});
        gl.on('error',()=>{if(this.pending)fail()});gl.on('webglcontextlost',fail);
      }catch(e){if(gen===this.generation)this.fallback(gen)}}
    fallback(gen){if(gen!==this.generation)return;this.suspend();this.paused=false;this.ensureRaster();this.resolveInitial?.()}
    suspend(){this.paused=true;this.generation++;this.pending=false;clearTimeout(this.timer);clearTimeout(this.startupTimer);this.resolveInitial?.();if(this.layer){try{if(this.map.hasLayer(this.layer))this.map.removeLayer(this.layer)}catch(e){/* raster below remains usable */}this.layer=null}this.map.getContainer().classList.remove('hent-vector-ready');const pane=this.map.getPane('hentVectorPane');if(pane)pane.style.opacity='0'}
  }
  // The marker and native camera receive the same target and interpolation duration.
  // Draw smoothly at display cadence (up to ~60 fps), only between real GPS fixes.
  class MotionPlayer{
    constructor(paint,camera){this.motion=new root.HentNav.Motion();this.paint=paint;this.camera=camera;this.raf=0;this.lastDraw=-Infinity;this.dead=false;this.motion.reduced=!!root.matchMedia?.("(prefers-reduced-motion: reduce)").matches}
    update(p,heading,follow,force=false){
      if(this.dead)return;
      const now=performance.now(),t=this.motion.push(p,heading,now);
      if(!t&&!force)return;
      if(t){this.cancelFrame();this.paint(this.motion.sample(now));this.lastDraw=now;if(t.duration)this.raf=requestAnimationFrame(this.tick)}
      const active=this.motion.transition;
      if(follow&&active){const remaining=Math.max(0,active.at+active.duration-now);this.camera(active.to,this.motion.reduced?0:force?Math.max(remaining,300):remaining,!t&&force,t?.duration===0)}
    }
    orient(heading,follow){if(this.dead)return;const now=performance.now(),t=this.motion.orient(heading,now);if(!t)return;this.cancelFrame();this.paint(this.motion.sample(now));this.lastDraw=now;if(t.duration)this.raf=requestAnimationFrame(this.tick);if(follow)this.camera(t.to,t.duration,false,false)}
    tick=(now)=>{this.raf=0;if(this.dead)return;const sample=this.motion.sample(now);if(!sample)return;
      if(sample.done||now-this.lastDraw>=15){this.paint(sample);this.lastDraw=now}if(!sample.done)this.raf=requestAnimationFrame(this.tick)}
    cancelFrame(){if(this.raf)cancelAnimationFrame(this.raf);this.raf=0}
    destroy(){this.dead=true;this.cancelFrame()}
  }
  root.HentMotionPlayer=MotionPlayer;
  class NavMap{
    constructor(container,onFree,onReady,flat=false,initial={lat:46.6,lon:2.4},vehicle='arrow'){this.satellite=false;this.vehicle=vehicle==="dot"?"dot":vehicleId(vehicle);this.initial=initial;this.container=container;this.onFree=onFree;this.onReady=onReady;this.map=null;this.ready=false;this.dead=false;this.positions=[];this.route=null;this.future=null;this.past=null;this.alternatives=null;this.altMarkers=[];this.pos=null;this.markers=[];this.follow=true;this.bearing=0;this.zoom=17;this.flat=flat;this.cameraStarted=false;this.initialReady=new Promise(r=>this.resolveInitial=r);this.initialTimer=setTimeout(()=>{if(!this.ready)this.fail()},10000);this.start()}
    async start(){try{const [lib,style]=await Promise.all([load(),getStyle('nav')]);if(this.dead)return;
      if(typeof lib.supported==='function'&&!lib.supported())throw Error('WebGL indisponible');this.lib=lib;this.container.style.display='block';
      this.map=new lib.Map({container:this.container,style,center:this.pos?[this.pos.lon,this.pos.lat]:[this.initial.lon,this.initial.lat],zoom:this.pos?this.zoom:12,pitch:this.flat?0:30,bearing:0,maxPitch:55,maxZoom:18.5,attributionControl:{compact:true},fadeDuration:0});
      this.map.on('dragstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('zoomstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('rotatestart',e=>{if(e.originalEvent)this.onFree()});
      this.map.on('error',()=>{if(!this.ready)this.fail()});this.map.on('webglcontextlost',()=>this.fail());this.timer=setTimeout(()=>{if(!this.ready)this.fail()},15000);
      this.map.once('load',()=>{if(this.dead)return;clearTimeout(this.timer);clearTimeout(this.initialTimer);this.map.addSource('hent-route',{type:'geojson',data:{type:'FeatureCollection',features:[]}});this.map.addSource('hent-future',{type:'geojson',data:{type:'FeatureCollection',features:[]}});this.map.addSource('hent-past',{type:'geojson',data:{type:'FeatureCollection',features:[]}});this.map.addSource('hent-alt-lines',{type:'geojson',data:{type:'FeatureCollection',features:[]}});
        const before=this.map.getStyle().layers.find(l=>l.id==='highway-name-minor')?.id;
        const line=(id,color,width,opacity)=>this.map.addLayer({id,type:'line',source:'hent-route',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':color,'line-width':width,'line-opacity':opacity}},before);
        this.map.addSource('hent-arrival',{type:'geojson',data:{type:'FeatureCollection',features:[]}});
        this.map.addLayer({id:'hent-arrival-building',type:'fill',source:'hent-arrival',filter:['==',['geometry-type'],'Polygon'],paint:{'fill-color':'#159463','fill-opacity':.23,'fill-outline-color':'#008653'}});
        this.map.addLayer({id:'hent-arrival-access',type:'circle',source:'hent-arrival',filter:['==',['geometry-type'],'Point'],paint:{'circle-radius':16,'circle-color':'#5fd49b','circle-opacity':.22,'circle-stroke-width':2,'circle-stroke-color':'#218556'}});
        this.map.addLayer({id:'hent-future-line',type:'line',source:'hent-future',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#92c4fa','line-width':6,'line-opacity':.88}},before);
        this.map.addLayer({id:'hent-past-line',type:'line',source:'hent-past',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#858e96','line-width':6,'line-opacity':.85}},before);
        this.map.addLayer({id:'hent-alt-halo',type:'line',source:'hent-alt-lines',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#f1f8ff','line-width':9,'line-opacity':.95}},before);
        this.map.addLayer({id:'hent-alt-line',type:'line',source:'hent-alt-lines',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#70aef4','line-width':6,'line-opacity':.96}},before);
        line('hent-route-halo','#f8fbff',11.5,.98);line('hent-route-outline','#133a82',9,1);line('hent-route-line','#245cc0',6.5,1);
        this.map.on('click','hent-alt-line',e=>{if(this.map.queryRenderedFeatures(e.point,{layers:['hent-route-line']}).length)return;const f=e.features?.[0];if(f)root.HentChooseAlternative?.(Number(f.properties.idx),Number(f.properties.rev))});
        this.player=new MotionPlayer(p=>this.paintCar(p),(p,d,force,initial)=>this.moveCamera(p,d,force,initial));
        this.ready=true;toggleOrtho(this.map,this.satellite);this.map.resize();
        const credits=this.container.querySelector('.maplibregl-ctrl-attrib');if(credits){credits.classList.add('maplibregl-compact-show');const button=credits.querySelector('summary');button?.setAttribute('aria-label','Sources de la carte');if(button)button.title='Sources de la carte';let touched=false;button?.addEventListener('click',()=>{touched=true},{once:true});this.creditsTimer=setTimeout(()=>{if(!touched){credits.classList.remove('maplibregl-compact-show');credits.setAttribute('open','')}},5000)}
        this.setRoute(this.route);this.setFuture(this.future);this.setPast(this.past);this.setAlternatives(this.alternatives);this.setStops(this.positions);this.map.on("moveend",()=>{this.renderStops();this.drawArrivalFocus()});this.map.on("resize",()=>this.renderStops());this.map.on("idle",()=>{if(this.arrivalPoint&&!this.arrivalBuilding)this.drawArrivalFocus()});this.drawArrivalFocus();this.map.on("zoom",()=>this.scaleVehicle());this.onReady(true);if(this.pos)this.update(this.pos,this.bearing,this.follow);this.resolveInitial?.();});
    }catch(e){this.fail()}}
    fail(){if(this.dead)return;this.destroy();this.onReady(false)}
    setSatellite(on){this.satellite=!!on;if(this.ready)toggleOrtho(this.map,this.satellite)}
    setArrivalFocus(point){this.arrivalPoint=point;this.arrivalBuilding=false;this.arrivalData="";this.drawArrivalFocus()}
    drawArrivalFocus(){
      if(!this.ready||this.dead||!this.map?.getSource('hent-arrival'))return;
      const p=this.arrivalPoint,features=[];
      if(p){features.push({type:'Feature',properties:{},geometry:{type:'Point',coordinates:[p.lon,p.lat]}});
        try{const layers=this.map.getStyle().layers.filter(l=>l['source-layer']==='building'&&(l.type==='fill'||l.type==='fill-extrusion')).map(l=>l.id);
          const f=this.map.getPitch()<5&&layers.length&&this.map.queryRenderedFeatures(this.map.project([p.lon,p.lat]),{layers}).find(x=>['Polygon','MultiPolygon'].includes(x.geometry?.type));
          if(f){features.push({type:'Feature',properties:{},geometry:f.geometry});this.arrivalBuilding=true}
        }catch{}
      }
      const data={type:'FeatureCollection',features},key=JSON.stringify(data);if(key!==this.arrivalData){this.arrivalData=key;this.map.getSource('hent-arrival').setData(data)}
    }
    setRoute(geo){this.route=geo;if(this.ready)this.map.getSource('hent-route').setData(geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setFuture(geo){this.future=geo;if(this.ready)this.map.getSource('hent-future').setData(geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setPast(geo){this.past=geo;if(this.ready)this.map.getSource('hent-past').setData(geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setAlternatives(data){
      this.alternatives=data;if(!this.ready||this.dead)return;
      this.map.getSource('hent-alt-lines').setData(data?.lines||{type:'FeatureCollection',features:[]});
      this.altMarkers.forEach(m=>m.remove());this.altMarkers=[];
      for(const f of data?.labels?.features||[]){const el=document.createElement('button');el.type='button';el.className='nav-alt-label';el.textContent=f.properties.label;el.setAttribute('aria-label','Choisir cet itinéraire : '+f.properties.label);el.addEventListener('click',e=>{e.stopPropagation();root.HentChooseAlternative?.(f.properties.idx,f.properties.rev)});this.altMarkers.push(new this.lib.Marker({element:el,anchor:'center'}).setLngLat(f.geometry.coordinates).addTo(this.map))}
    }
    scaleVehicle(){if(this.car)this.car.getElement().style.setProperty('--vehicle-scale',root.HentNav.vehicleScale(this.map.getZoom()))}
    setStops(stops){this.positions=stops;this.stopRenderKey=null;this.renderStops()}
    renderStops(){
      if(!this.ready||this.dead)return;
      const c=this.map.getCenter(),zoom=this.map.getZoom(),top=document.getElementById('navHud')?.offsetHeight||0,bottom=this.container.clientHeight-(document.getElementById('tour')?.offsetHeight||0),width=this.container.clientWidth;
      const mode=root.HentStopLabels||'auto',key=[c.lng,c.lat,zoom,this.map.getBearing(),this.map.getPitch(),width,this.container.clientHeight,top,bottom].map(x=>Number(x).toFixed(6)).join('|')+'|'+mode;
      if(this.stopRenderKey===key)return;this.stopRenderKey=key;
      const show=mode!=='numbers-only'&&zoom>=(mode==='names'?15:16);
      const short=s=>String(root.HentStopTitle?.(s)||s.address||'').slice(0,60);
      const items=this.positions.slice(0,300).map((s,i)=>{if(!s.point)return null;const p=this.map.project([s.point.lon,s.point.lat]),label=short(s);return {x:p.x,y:p.y,s,i,status:s._processed,active:i===0&&!s._processed,label,labelWidth:Math.min(188,18+label.length*6)}}).filter(Boolean);
      // Keep badges outside the viewport-mounted boundary out of the DOM; the
      // margin avoids flickering and the underlying stop list is never filtered.
      const old=this.stopMarkersCache||new Map(),next=new Map();
      for(const pin of root.HentNav.plannerPins(items,zoom,{left:0,right:width,top,bottom},show)){
        if(!pin.visible)continue;
        const {s,dx,dy,size,height}=pin,color=s._processed?'#8d969b':root.HentStopColor?.(s)||'#218556',priority=s._processed?'auto':s.priority||'auto',id=s._ref||s;
        let e=old.get(id);
        if(!e){
          const el=document.createElement('div');el.className='hent-nav-stop-wrap';
          const visual=document.createElement('span');visual.className='hent-plan-pin';
          const line=document.createElement('span');line.className='hent-pin-line';const anchor=document.createElement('span');anchor.className='hent-pin-anchor';
          const body=document.createElement('span');body.className='hent-pin-body';const badge=document.createElement('button');badge.type='button';badge.className='hent-pin-badge';
          const glyph=document.createElement('span');glyph.className='hent-ermine-glyph';glyph.setAttribute('aria-hidden','true');badge.append(glyph);body.append(badge);
          const label=document.createElement('span');label.className='hent-pin-label';body.append(label);
          visual.append(line,anchor,body);el.append(visual);
          e={visual,badge,label,s,marker:new this.lib.Marker({element:el,anchor:'center'}).setLngLat([s.point.lon,s.point.lat]).addTo(this.map)};
          const entry=e;body.addEventListener('click',event=>{event.stopPropagation();root.HentOpenPoint?.(entry.s._ref||entry.s,entry.s._processed||null)});
        }
        // Keep the real DOM marker across camera moves to avoid churn and lost taps.
        e.s=s;const n=s.point,prev=e.marker.getLngLat();if(prev.lng!==n.lon||prev.lat!==n.lat)e.marker.setLngLat([n.lon,n.lat]);
        const label=short(s),labelShift=pin.label?.dx??0,sig=JSON.stringify([color,priority,!!s._processed,!!pin.active,dx,dy,size,height,label,!!pin.label,labelShift]);
        if(e.sig!==sig){
          e.sig=sig;e.visual.classList.toggle('processed',!!s._processed);e.visual.dataset.priority=priority;e.visual.dataset.active=String(pin.active);
          for(const [k,v] of Object.entries({'--pin-color':color,'--pin-size':size+'px','--pin-height':height+'px','--pin-x':dx+'px','--pin-y':dy+'px','--pin-length':Math.hypot(dx,dy)+'px','--pin-angle':Math.atan2(dy,dx)+'rad'}))e.visual.style.setProperty(k,v);
          e.badge.setAttribute('aria-label',label+(s._processed?' · Traité':priority==='first'?' · Premier':priority==='last'?' · Dernier':''));e.badge.style.padding=priority==='first'?'4px 0 0':priority==='last'?'0 0 4px':'0';
          e.label.textContent=label;e.label.classList.toggle('shown',!!pin.label);e.label.style.setProperty('--label-shift',labelShift+'px');
        }
        next.set(id,e);
      }
      for(const [id,e] of old)if(!next.has(id))e.marker.remove();
      this.stopMarkersCache=next;this.markers=[...next.values()].map(e=>e.marker)
    }
    paintCar(p){if(!this.ready)return;
      if(!this.car){const el=document.createElement('div');el.className='nav-car';el.dataset.vehicle=this.vehicle;el.innerHTML=root.HentVehicleSVG(this.vehicle);this.car=new this.lib.Marker({element:el,rotationAlignment:'map',pitchAlignment:'viewport',anchor:'center'}).setLngLat([p.lon,p.lat]).addTo(this.map)}
      this.car.setLngLat([p.lon,p.lat]);this.scaleVehicle();paintCarMotion(this.car.getElement(),p);if(this.drawHeading===undefined||Math.abs(root.HentNav.angleDelta(this.drawHeading,p.heading))>=.15||p.done){this.car.setRotation(p.heading);this.drawHeading=p.heading}
    }
    moveCamera(p,duration,force,initial){if(!this.ready||!this.follow)return;
      const sheet=document.getElementById('tour').offsetHeight,top=document.getElementById('navHud').offsetHeight,
        visible=Math.max(30,this.container.clientHeight-top-sheet),
        padding={top:Math.max(0,top+(this.arrivalPoint?0:visible*.32)),bottom:Math.max(0,sheet),left:0,right:0};
      // Stable zoom and shortest rotation across north. Native camera easing, one call per useful fix.
      const flat=this.flat||!!this.arrivalPoint,center=this.arrivalPoint?[(p.lon+this.arrivalPoint.lon)/2,(p.lat+this.arrivalPoint.lat)/2]:[p.lon,p.lat];const options={center,bearing:flat?0:p.heading,zoom:this.arrivalPoint?18.5:this.zoom,pitch:flat?0:this.zoom>=17.8?24:30,padding};
      if(!this.cameraStarted||initial){this.cameraStarted=true;this.map.jumpTo(options)}
      else if(duration<=0)this.map.jumpTo(options);else this.map.easeTo({...options,duration:Math.round(duration),easing:root.HentNav.motionEase,essential:true});
    }
    update(p,heading,follow=true,force=false){this.pos=p;this.bearing=heading??this.bearing;this.follow=follow;if(this.ready)this.player.update(p,this.bearing,follow,force)}
    clearPosition(){this.pos=null;this.bearing=0;this.cameraStarted=false;this.map?.stop();this.car?.remove();this.car=null;if(this.ready){this.player?.destroy();this.player=new MotionPlayer(p=>this.paintCar(p),(p,d,force,initial)=>this.moveCamera(p,d,force,initial))}}
    orient(heading){this.bearing=heading;if(this.ready)this.player.orient(heading,this.follow)}
    approach(meters,speed,maneuver){if(!this.arrivalPoint)this.zoom=root.HentNav.cameraZoom(speed,maneuver,meters,this.zoom)}
    release(){this.follow=false;this.map?.stop()}
    setVehicle(id){this.vehicle=id==="dot"?"dot":vehicleId(id);if(this.car){const el=this.car.getElement();el.dataset.vehicle=this.vehicle;el.innerHTML=root.HentVehicleSVG(this.vehicle)}}
    async refreshTheme(){if(!this.ready||this.dead)return;const seq=(this.themeSeq||0)+1;this.themeSeq=seq;try{const style=await getStyle('nav');if(this.dead||!this.ready||seq!==this.themeSeq)return;for(const layer of style.layers){if(!this.map.getLayer(layer.id))continue;for(const [k,v] of Object.entries(layer.paint||{}))this.map.setPaintProperty(layer.id,k,v);for(const [k,v] of Object.entries(layer.layout||{}))if(k==='visibility')this.map.setLayoutProperty(layer.id,k,v)}}catch(e){/* Retain current map and route on style error. */}}
    setFlat(flat){this.flat=flat;if(!this.ready)return;if(this.follow&&this.pos)this.update(this.pos,this.bearing,true,true);
      else this.map.easeTo({pitch:flat?0:30,bearing:flat?0:this.map.getBearing(),duration:350})}
    destroy(){this.dead=true;this.ready=false;this.player?.destroy();clearTimeout(this.timer);clearTimeout(this.initialTimer);clearTimeout(this.creditsTimer);this.resolveInitial?.();if(this.map){try{this.map.remove()}catch(e){}this.map=null}this.stopMarkersCache?.clear();this.markers=[];this.container.style.display='none'}
  }
  // V28.4 pilot: MapLibre Native is a renderer, never a second route/validation engine.
  // The existing WebView renderer stays available instantly if Android cannot open the native map.
  const nativeCapable=()=>{try{return root.Android?.nativeMapAvailable?.()===true}catch{return false}};
  function prefersNative(){try{return nativeCapable()&&localStorage.getItem('mt_native_gps')!=='web'}catch{return false}}
  root.HentNativeGpsAvailable=nativeCapable;root.HentPrefersNativeGps=prefersNative;
  let nativeInstance=null;
  root.HentNativeMapEvent=(id,type,data)=>{if(nativeInstance?.id===id)nativeInstance.event(type,data)};
  let nativeCreditsTimer=null;
  function setNativeCredits(open){
    clearTimeout(nativeCreditsTimer);nativeCreditsTimer=null;
    const t=document.getElementById('navCreditsText'),b=document.getElementById('navCreditsToggle');
    if(t)t.hidden=!open;
    if(b)b.setAttribute('aria-expanded',String(open));
  }
  function engineLabel(mode){
    const labels={native:'Carte native',loading:'Carte native…',web:'Carte web',fallback:'Carte web · secours',raster:'Carte 2D · secours'};
    const e=document.getElementById('navEngine');if(e){e.hidden=!mode;e.textContent=labels[mode]||'';e.dataset.engine=mode;e.title=mode==='native'?'MapLibre Native (Android)':'Moteur de cartographie : '+(labels[mode]||'')}
    const c=document.getElementById('navNativeCredits'),b=document.getElementById('navCreditsToggle'),t=document.getElementById('navCreditsText');
    if(c)c.hidden=mode!=='native';
    setNativeCredits(mode==='native');
    if(mode==='native'&&b&&t){
      b.onclick=()=>setNativeCredits(t.hidden);
      nativeCreditsTimer=setTimeout(()=>setNativeCredits(false),5000);
    }
  }
  class NativeNavMap{
    constructor(container,onFree,onReady,flat=false,initial={lat:46.6,lon:2.4},vehicle='arrow'){
      this.container=container;this.onFree=onFree;this.onReady=onReady;this.satellite=false;this.orthoLayers=[];this.flat=flat;this.initial=initial;this.vehicle=vehicle==="dot"?"dot":vehicleId(vehicle);
      this.id=globalThis.crypto?.randomUUID?.()||'map-'+Date.now()+'-'+Math.random().toString(36).slice(2);
      this.ready=false;this.dead=false;this.mode='loading';this.follow=true;this.bearing=0;this.zoom=17;this.positions=[];this.route=null;this.future=null;this.past=null;this.alternatives=null;this.pos=null;
      this.rev=0;this.map={resize:()=>{if(this.delegate?.ready)this.delegate.map?.resize();else this.layout()}};
      this.initialReady=new Promise(r=>this.resolveInitial=r);nativeInstance=this;
      engineLabel('loading');this.timer=setTimeout(()=>this.fallback(),15000);
      // Start in a microtask so the caller has assigned navMap before any event.
      Promise.resolve().then(()=>this.open());
    }
    send(name,value=''){
      if(this.dead&&name!=='close')return;
      try{root.Android.nativeMapCommand(this.id,name,typeof value==='string'?value:JSON.stringify(value))}
      catch{if(name!=='close')this.fallback()}
    }
    async open(){
      try{
        const style=await getStyle('nav');if(this.dead||this.mode!=='loading')return;this.orthoLayers=style.metadata?.hentOrthoLayers||[];
        root.Android.nativeMapOpen(this.id,JSON.stringify({...this.initial,heading:0,flat:this.flat,vehicle:this.vehicle,style:JSON.stringify(style)}));
        this.opened=true;
        if(this.satellite)this.setSatellite(true);
        this.setRoute(this.route);this.setFuture(this.future);this.setPast(this.past);this.setAlternatives(this.alternatives);this.setStops(this.positions);if(this.arrivalPoint)this.setArrivalFocus(this.arrivalPoint);
        if(this.pos)this.update(this.pos,this.bearing,this.follow,true);
      }catch{this.fallback()}
    }
    event(type,data){
      if(this.dead||this.mode==='web')return;
      if(type==='failed'){this.fallback();return}
      if(type==='ready'&&this.mode==='loading'){
        clearTimeout(this.timer);this.mode='native';this.ready=true;this.container.style.display='block';
        document.documentElement.classList.add('hent-native-map');document.body.classList.add('hent-native-map');
        this.send('show');engineLabel('native');if(this.satellite)this.setSatellite(true);
        this.onReady(true);this.layout();
        this.layoutTimer=setInterval(()=>this.layout(),250);
        this.layoutObserver=typeof MutationObserver==='function'?new MutationObserver(()=>{if(!this.layoutPending){this.layoutPending=true;requestAnimationFrame(()=>{this.layoutPending=false;this.layout()})}}):null;
        this.layoutObserver?.observe(document.body,{subtree:true,attributes:true,attributeFilter:['hidden','class']});
        this.resolveInitial?.();
      }else if(type==='alternative'&&this.mode==='native'){try{const p=JSON.parse(data);if(Number.isInteger(p.idx)&&Number.isInteger(p.rev))root.HentChooseAlternative?.(p.idx,p.rev)}catch{}
      }else if(type==='group'&&this.mode==='native'){try{const p=JSON.parse(data);if(p.rev===this.rev&&Array.isArray(p.items))root.HentOpenStopGroup?.(p.items.map(i=>this.positions[i]).filter(Boolean))}catch{}
      }else if(type==='free'&&this.mode==='native'){this.follow=false;this.onFree()}
      else if(type==='stop'&&this.mode==='native'){
        try{const p=JSON.parse(data),s=this.positions[p.i];if(p.rev===this.rev&&s)root.HentOpenPoint?.(s._ref||s,s._processed||null)}catch{}
      }
    }
    clearNative(){
      clearTimeout(this.timer);clearInterval(this.layoutTimer);this.layoutObserver?.disconnect();this.opened=false;
      this.send('close');document.documentElement.classList.remove('hent-native-map');document.body.classList.remove('hent-native-map');
      if(!this.delegate)this.container.style.display='none';
    }
    fallback(){
      if(this.dead||this.mode==='web')return;
      this.mode='web';this.ready=false;this.clearNative();engineLabel('fallback');document.body.classList.remove('map3d');
      this.delegate=new NavMap(this.container,()=>{this.follow=false;this.onFree()},ok=>{
        if(this.dead)return;this.ready=ok;
        this.onReady(ok);this.resolveInitial?.();if(!ok){engineLabel('raster');this.dead=true;if(nativeInstance===this)nativeInstance=null;}
      },this.flat,this.initial,this.vehicle);
      this.delegate.setSatellite?.(this.satellite);this.delegate.setRoute(this.route);this.delegate.setFuture(this.future);this.delegate.setPast?.(this.past);this.delegate.setAlternatives?.(this.alternatives);this.delegate.zoom=this.zoom;this.delegate.setStops(this.positions);this.delegate.setArrivalFocus?.(this.arrivalPoint||null);
      if(this.pos)this.delegate.update(this.pos,this.bearing,this.follow,true);
      if(!this.follow)this.delegate.release();
    }
    setSatellite(on){
      this.satellite=!!on;
      if(this.delegate){this.delegate.setSatellite?.(this.satellite);return}
      if(!this.opened)return;
      if(this.satellite&&!root.Android?.nativeSatelliteAvailable?.()){this.fallback();return}
      if(root.Android?.nativeSatelliteAvailable?.())this.send('satellite',{on:this.satellite,layers:this.orthoLayers});
      const ign=document.getElementById('navIgnCredits');if(ign)ign.hidden=!this.satellite;
    }
    setArrivalFocus(point){this.arrivalPoint=point;if(this.delegate)this.delegate.setArrivalFocus?.(point);else if(this.opened)this.send('arrival',point||null)}
    setRoute(geo){this.route=geo;if(this.delegate)this.delegate.setRoute(geo);else if(this.opened)this.send('route',geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setFuture(geo){this.future=geo;if(this.delegate)this.delegate.setFuture(geo);else if(this.opened)this.send('future',geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setPast(geo){this.past=geo;if(this.delegate)this.delegate.setPast?.(geo);else if(this.opened)this.send('past',geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setAlternatives(data){this.alternatives=data;if(this.delegate)this.delegate.setAlternatives(data);else if(this.opened)this.send('alternatives',data||{lines:{type:'FeatureCollection',features:[]},labels:{type:'FeatureCollection',features:[]}})}
    setStops(stops){
      this.positions=stops;this.rev++;
      if(this.delegate)this.delegate.setStops(stops);else if(this.opened){
        // Local Android bridge receives only map-display metadata, never customer notes.
        const mode=root.HentStopLabels||'numbers-only';
        const items=stops.slice(0,300).map((s,idx)=>({idx,lat:s.point?.lat,lon:s.point?.lon,active:idx===0&&!s._processed,processed:!!s._processed,label:'•',color:s._processed?'#8d969b':root.HentStopColor?.(s)||'#218556',priority:s._processed?'auto':s.priority==='first'||s.priority==='last'?s.priority:'auto',name:mode==='names'||mode==='auto'?String(root.HentStopTitle?.(s)||s.address||'').slice(0,60):''})).filter(s=>Number.isFinite(s.lat)&&Number.isFinite(s.lon));
        this.send('stops',{rev:this.rev,mode,items});
      }
    }
    update(p,heading,follow=true,force=false){this.pos=p;this.bearing=heading??this.bearing;this.follow=follow;
      if(this.delegate)this.delegate.update(p,this.bearing,follow,force);
      else if(this.opened)this.send('position',{lat:p.lat,lon:p.lon,heading:this.bearing,follow,force,zoom:this.arrivalPoint?18.5:this.zoom,speed:Number.isFinite(p.speed)?p.speed:null,accuracy:Number.isFinite(p.accuracy)?p.accuracy:null,timestamp:Number.isFinite(p.timestamp)?p.timestamp:0});
    }
    clearPosition(){this.pos=null;this.bearing=0;if(this.delegate)this.delegate.clearPosition();else if(this.opened)this.send("clearPosition")}
    orient(heading){this.bearing=heading;if(this.delegate)this.delegate.orient(heading);else if(this.pos)this.update(this.pos,heading,this.follow,false)}
    approach(meters,speed,maneuver){
      if(this.delegate){this.delegate.approach(meters,speed,maneuver);return}
      if(!root.HentNav||this.arrivalPoint)return;
      const desired=root.HentNav.cameraZoom(speed,maneuver,meters,this.zoom);
      if(desired===this.zoom){this.zoomCandidate=null;this.zoomHits=0;return}
      if(this.zoomCandidate!==desired){this.zoomCandidate=desired;this.zoomHits=0}
      // Zoom in promptly for a maneuver/client; wait for stable speed before zooming out.
      if(meters<140||Number.isFinite(maneuver)&&maneuver<Math.max(70,(speed||0)*6)||++this.zoomHits>=3){
        this.zoom=desired;this.zoomCandidate=null;this.zoomHits=0;
      }
    }
    release(){const was=this.follow;this.follow=false;if(this.delegate)this.delegate.release();else if(this.opened&&was)this.send('release')}
    setVehicle(id){this.vehicle=id==="dot"?"dot":vehicleId(id);if(this.delegate)this.delegate.setVehicle(id);else if(this.opened)this.send('vehicle',this.vehicle)}
    setFlat(flat){this.flat=flat;if(this.delegate)this.delegate.setFlat(flat);else if(this.opened)this.send('flat',flat)}
    async refreshTheme(){if(this.delegate){this.delegate.refreshTheme();return}const seq=(this.themeSeq||0)+1;this.themeSeq=seq;
      try{const style=await getStyle('nav');if(!this.dead&&this.opened&&this.mode!=='web'&&seq===this.themeSeq)this.send('theme',JSON.stringify(style))}catch{}}
    layout(){
      if(this.dead||this.mode!=='native')return;
      const w=root.innerWidth,h=root.innerHeight;if(!w||!h)return;
      const rect=e=>{const r=e?.getBoundingClientRect();return r&&r.width>0&&r.height>0?r:null};
      const visible=e=>!!e&&!!rect(e)&&getComputedStyle(e).visibility!=='hidden'&&getComputedStyle(e).display!=='none';
      const hud=rect(document.getElementById('navHud')),sheet=rect(document.getElementById('tour'));
      if(!hud||!sheet)return;
      const top=Math.max(0,hud.bottom),bottom=Math.min(h,sheet.top),space=Math.max(0,bottom-top);
      const blocked=[...document.querySelectorAll('#navSpeed,#navLimit,#navView,#navSatellite,#recenter,#navNativeCredits,#navCreditsText,#navIgnCredits')].filter(visible).map(e=>{const r=rect(e);return [r.left/w,r.top/h,r.right/w,r.bottom/h]});
      // Every dialog keeps WebView control, including a stop detail opened from a native marker.
      const modal=[...document.querySelectorAll('[role="dialog"],#pointDialog,#homeModal')].some(visible)||document.body.classList.contains('menu');
      const o={enabled:!modal&&!document.hidden&&space>20,area:[0,top/h,1,bottom/h],blocked,top:(top+(this.arrivalPoint?0:space*.32))/h,bottom:(h-bottom)/h};
      const key=JSON.stringify(o);if(key!==this.lastLayout){this.lastLayout=key;this.send('layout',o)}
    }
    destroy(){if(this.dead)return;this.clearNative();this.dead=true;this.ready=false;this.delegate?.destroy();this.delegate=null;
      if(nativeInstance===this)nativeInstance=null;engineLabel('');this.resolveInitial?.();}
  }
  root.HentCreateNavMap=function(...args){
    if(prefersNative())return new NativeNavMap(...args);
    engineLabel('web');
    const [container,onFree,onReady,...options]=args;
    return new NavMap(container,onFree,ok=>{engineLabel(ok?'web':'raster');onReady(ok)},...options);
  };

  root.HentPlanMap=PlanMap;root.HentNavMap=NavMap;
})(window);
