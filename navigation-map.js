/* Carte de conduite facultative : vue inclinée MapLibre, repli sur la carte Leaflet. */
(function(root){
  const CDN='https://unpkg.com/maplibre-gl@4.7.1/dist/';
  const carSVG='<svg viewBox="0 0 48 48" xmlns="http://www.w3.org/2000/svg"><path d="M24 4 41 39 24 31 7 39Z" fill="#2777ed" stroke="white" stroke-width="3.5" stroke-linejoin="round"/></svg>';
  root.HentCarSVG=carSVG;
  let loadPromise;
  function load(){if(root.maplibregl)return Promise.resolve(root.maplibregl);if(loadPromise)return loadPromise;
    loadPromise=new Promise((resolve,reject)=>{const css=document.createElement('link'),script=document.createElement('script');css.rel='stylesheet';css.href=CDN+'maplibre-gl.css';document.head.append(css);script.src=CDN+'maplibre-gl.js';script.onload=()=>root.maplibregl?resolve(root.maplibregl):reject(Error('Carte indisponible'));script.onerror=()=>reject(Error('Carte indisponible'));document.head.append(script)});
    return loadPromise;
  }
  class NavMap{
    constructor(container,onFree,onReady){this.container=container;this.onFree=onFree;this.onReady=onReady;this.map=null;this.ready=false;this.dead=false;this.positions=[];this.route=null;this.pos=null;this.markers=[];this.follow=true;this.bearing=0;this.zoom=16.5;this.start()}
    async start(){try{const lib=await Promise.race([load(),new Promise((_,no)=>setTimeout(()=>no(Error('Carte indisponible')),10000))]);if(this.dead)return;
      if(typeof lib.supported==='function'&&!lib.supported())throw Error('WebGL indisponible');this.lib=lib;this.container.style.display='block';
      this.map=new lib.Map({container:this.container,style:'https://tiles.openfreemap.org/styles/liberty',center:this.pos?[this.pos.lon,this.pos.lat]:[-3.57,48.275],zoom:this.zoom,pitch:44,bearing:0,maxPitch:55,attributionControl:{compact:false}});
      this.map.on('dragstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('zoomstart',e=>{if(e.originalEvent)this.onFree()});this.map.on('rotatestart',e=>{if(e.originalEvent)this.onFree()});
      this.map.on('error',()=>{if(!this.ready)this.fail()});this.timer=setTimeout(()=>{if(!this.ready)this.fail()},12000);
      this.map.once('load',()=>{if(this.dead)return;clearTimeout(this.timer);this.map.addSource('hent-route',{type:'geojson',data:{type:'FeatureCollection',features:[]}});
        this.map.addLayer({id:'hent-route-outline',type:'line',source:'hent-route',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#ffffff','line-width':12,'line-opacity':.95}});
        this.map.addLayer({id:'hent-route-line',type:'line',source:'hent-route',layout:{'line-join':'round','line-cap':'round'},paint:{'line-color':'#2474ed','line-width':8}});
        this.ready=true;this.onReady(true);this.map.resize();this.setRoute(this.route);this.setStops(this.positions);if(this.pos)this.update(this.pos,this.bearing,this.zoom,this.follow);});
    }catch(e){this.fail()}}
    fail(){if(this.dead)return;this.destroy();this.onReady(false)}
    setRoute(geo){this.route=geo;if(this.ready)this.map.getSource('hent-route').setData(geo?{type:'Feature',properties:{},geometry:geo}:{type:'FeatureCollection',features:[]})}
    setStops(stops){this.positions=stops;if(!this.ready)return;this.markers.forEach(m=>m.remove());this.markers=[];
      // Pendant la conduite, seul l'arrêt courant et les prochains arrêts sont mis en évidence.
      stops.slice(0,20).forEach((s,i)=>{const el=document.createElement('div');el.className='nav-stop-marker'+(i===0?' active':'');el.textContent=String(i+1);el.title=s.address||s.name||'';this.markers.push(new this.lib.Marker({element:el,anchor:'center'}).setLngLat([s.point.lon,s.point.lat]).addTo(this.map))})}
    update(p,heading,zoom,follow=true){this.pos=p;this.bearing=heading??this.bearing;this.zoom=zoom;this.follow=follow;if(!this.ready)return;
      if(!this.car){const el=document.createElement('div');el.className='nav-car';el.innerHTML=carSVG;this.car=new this.lib.Marker({element:el,rotationAlignment:'map',pitchAlignment:'viewport',anchor:'center'}).setLngLat([p.lon,p.lat]).addTo(this.map)}
      this.car.setLngLat([p.lon,p.lat]);this.car.setRotation(this.bearing);
      if(follow){const sheet=document.getElementById('tour').offsetHeight,top=document.getElementById('navHud').offsetHeight;const offset=Math.max(0,(top-sheet)/2);this.map.easeTo({center:[p.lon,p.lat],bearing:this.bearing,zoom,pitch:44,offset:[0,offset],duration:450,essential:true});}}
    destroy(){this.dead=true;this.ready=false;clearTimeout(this.timer);if(this.map){try{this.map.remove()}catch(e){}this.map=null}this.container.style.display='none'}
  }
  root.HentNavMap=NavMap;
})(window);
