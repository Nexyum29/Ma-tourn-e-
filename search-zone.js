/* Hent Mat – zone postale locale, sélection sur les communes de Bretagne. */
(function(root){
  'use strict';
  const VALID=/^(22|29|35|56)\d{3}$/;
  const normalize=zone=>({name:'DPD Carhaix',enabled:zone?.enabled===true,codes:[...new Set((Array.isArray(zone?.codes)?zone.codes:[]).map(String).filter(c=>VALID.test(c)))].sort()});
  const postal=(value,label='')=>{const code=String(value??'').trim();return /^\d{5}$/.test(code)?code:(String(label).match(/\b(\d{5})(?=\s+\p{L})/u)||[])[1]||''};
  const allows=(zone,code)=>!zone.enabled||zone.codes.includes(String(code));
  const chunks=arr=>Array.from({length:Math.ceil(arr.length/50)},(_,i)=>arr.slice(i*50,i*50+50));
  root.HentZone={normalize,postal,allows,chunks};
  root.HentZonePicker=function({get,save,open,close,summary}){
    const $=id=>document.getElementById(id);
    let draft=null, map=null, markers=null, catalog=[], loading=null, mapBase=null, session=0;
    const cacheKey='mt_bretagne_postal_centres_v1';
    function makeCatalog(data){
      const codes=new Map();
      for(const c of data){const xy=c.centre?.coordinates;if(!Array.isArray(xy)||!Number.isFinite(xy[0])||!Number.isFinite(xy[1]))continue;
        for(const code of c.codesPostaux||[]){if(!VALID.test(code))continue;let e=codes.get(code);if(!e)codes.set(code,e={code,places:[],lat:0,lon:0});e.places.push(c.nom);e.lon+=xy[0];e.lat+=xy[1];}
      }
      return [...codes.values()].map(e=>({...e,lat:e.lat/e.places.length,lon:e.lon/e.places.length})).sort((a,b)=>a.code.localeCompare(b.code));
    }
    function updateSummary(){const z=get();summary.textContent=z.enabled?'DPD Carhaix · '+z.codes.length+(z.codes.length!==1?' codes postaux':' code postal'):'Toute la France · filtre désactivé'}
    function toggle(code){if(!draft||!VALID.test(code))return;const i=draft.codes.indexOf(code);if(i<0)draft.codes.push(code);else draft.codes.splice(i,1);draft.codes.sort();if(draft.codes.length)draft.enabled=true;else draft.enabled=false;render()}
    function render(){
      const filter=$('zoneFilter').value.trim().toLocaleLowerCase('fr');$('zoneEnabled').checked=draft.enabled;
      $('zoneCount').textContent=draft.codes.length+' code'+(draft.codes.length!==1?'s':'')+' sélectionné'+(draft.codes.length!==1?'s':'');
      $('zoneSave').disabled=draft.enabled&&!draft.codes.length;
      const selected=$('zoneSelected');selected.replaceChildren();
      for(const code of draft.codes){const b=document.createElement('button');b.type='button';b.textContent=code+' ×';b.setAttribute('aria-label','Retirer '+code);b.onclick=()=>toggle(code);selected.append(b)}
      const dept=$('zoneDept').value,match=e=>(!dept||e.code.startsWith(dept))&&(!filter||e.code.includes(filter)||e.places.some(p=>p.toLocaleLowerCase('fr').includes(filter)));
      const found=catalog.filter(match), list=$('zoneList');list.replaceChildren();
      for(const e of found){const b=document.createElement('button');b.type='button';b.className='zone-row';b.setAttribute('aria-pressed',String(draft.codes.includes(e.code)));const tick=document.createElement('span');tick.className='zone-tick';tick.textContent=draft.codes.includes(e.code)?'✓':'+';const tx=document.createElement('span'),strong=document.createElement('strong'),small=document.createElement('small');strong.textContent=e.code;small.textContent=e.places.join(', ');tx.append(strong,small);b.append(tick,tx);b.onclick=()=>toggle(e.code);list.append(b)}
      if(!found.length&&catalog.length)list.textContent='Aucun code correspondant.';
      if(!map)return;markers.clearLayers();
      for(const e of found){const active=draft.codes.includes(e.code);const m=L.circleMarker([e.lat,e.lon],{radius:active?9:5,color:active?'#fff':'#456b66',weight:active?2:1,fillColor:active?'#16794d':'#fff',fillOpacity:active?1:.8});const label=document.createElement('span');label.textContent=e.code+' · '+e.places.join(', ');m.bindTooltip(label);m.on('click',()=>toggle(e.code));markers.addLayer(m)}
    }
    async function catalogLoad(mine){
      if(!catalog.length){try{const c=JSON.parse(localStorage.getItem(cacheKey)||'null');if(Array.isArray(c?.data)&&Date.now()-c.date<30*86400000)catalog=c.data}catch{}}
      if(!catalog.length){try{const r=await fetch('./bretagne-postal.json');if(r.ok){const data=await r.json();if(Array.isArray(data)&&data.length)catalog=data}}catch{}}
      if(catalog.length){if(mine===session){$('zoneStatus').textContent='Zoomez puis touchez un repère, ou choisissez dans la liste. Les repères sont des centres approximatifs.';render()}return}
      $('zoneStatus').textContent='Chargement des communes…';
      if(!loading)loading=(async()=>{const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),15000);try{const r=await fetch('https://geo.api.gouv.fr/communes?codeRegion=53&fields=nom,codesPostaux,centre&format=json',{signal:controller.signal});if(!r.ok)throw Error();const data=makeCatalog(await r.json());if(!data.length)throw Error();catalog=data;try{localStorage.setItem(cacheKey,JSON.stringify({date:Date.now(),data}))}catch{} }finally{clearTimeout(timer)}})().finally(()=>loading=null);
      try{await loading;if(mine!==session)return;$('zoneStatus').textContent='Zoomez puis touchez un repère, ou choisissez dans la liste. Les repères sont des centres approximatifs.';$('zoneRetry').hidden=true;render()}
      catch{if(mine!==session)return;$('zoneStatus').textContent='Carte postale indisponible. Ajoutez vos codes manuellement ou réessayez.';$('zoneRetry').hidden=false}
    }
    function show(){
      draft=normalize(get());const mine=++session;open();$('zoneScreen').hidden=false;$('zoneFilter').value='';$('zoneDept').value='';$('zoneManual').value='';$('zoneError').textContent='';$('zoneRetry').hidden=true;
      if(!map){map=L.map('zoneMap',{zoomControl:true}).fitBounds([[47.2,-5.15],[48.95,-.85]]);const raster=L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);mapBase=new HentPlanMap(L,map,raster);markers=L.layerGroup().addTo(map)}else mapBase.resume();
      requestAnimationFrame(()=>{map.invalidateSize();map.fitBounds([[47.2,-5.15],[48.95,-.85]],{padding:[5,5]})});render();catalogLoad(mine);
    }
    function dismiss(){session++;draft=null;$('zoneScreen').hidden=true;mapBase?.suspend();close()}
    $('zoneOpen').onclick=show;$('zoneBack').onclick=dismiss;$('zoneRetry').onclick=()=>catalogLoad(session);
    $('zoneFilter').oninput=render;$('zoneDept').onchange=render;
    $('zoneEnabled').onchange=e=>{draft.enabled=e.target.checked;render()};
    $('zoneClear').onclick=()=>{draft.codes=[];draft.enabled=false;render()};
    $('zoneAdd').onclick=()=>{const s=$('zoneManual').value.trim();if(!VALID.test(s)||(catalog.length&&!catalog.some(e=>e.code===s))){$('zoneError').textContent='Saisis un code postal breton à 5 chiffres (22, 29, 35, 56).';return}$('zoneError').textContent='';if(!draft.codes.includes(s))toggle(s);$('zoneManual').value=''};
    $('zoneSave').onclick=()=>{if(draft.enabled&&!draft.codes.length)return;save(normalize(draft));updateSummary();dismiss()};
    document.addEventListener('keydown',e=>{if(e.key==='Escape'&&draft){e.stopImmediatePropagation();dismiss() }},true);updateSummary();
  }
})(window);
