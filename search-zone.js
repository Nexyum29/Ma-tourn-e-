/* Hent Mat – sélection locale par polygones postaux de Bretagne. */
(function(root){
  'use strict';
  const VALID=/^(22|29|35|56)\d{3}$/;
  const QF_CODES=Object.freeze(['22310','22780','29241','29250','29252','29253','29400','29410','29420','29600','29610','29620','29630','29640','29650','29660','29670','29680']);
  const normalize=zone=>({name:'Bretagne',enabled:zone?.enabled===true,codes:[...new Set((Array.isArray(zone?.codes)?zone.codes:[]).map(String).filter(c=>VALID.test(c)))].sort()});
  const postal=(value,label='')=>{const code=String(value??'').trim();return /^\d{5}$/.test(code)?code:(String(label).match(/\b(\d{5})(?=\s+\p{L})/u)||[])[1]||''};
  const allows=(zone,code)=>!zone.enabled||zone.codes.includes(String(code));
  const chunks=arr=>Array.from({length:Math.ceil(arr.length/50)},(_,i)=>arr.slice(i*50,i*50+50));
  const isQf=zone=>zone.codes.length===QF_CODES.length&&QF_CODES.every(c=>zone.codes.includes(c));
  const summary=zone=>zone.enabled?('Bretagne · '+(isQf(zone)?'Secteur QF DPD · ':'')+zone.codes.length+(zone.codes.length!==1?' codes postaux':' code postal')):'Toute la France · filtre désactivé';
  // Le nom postal de référence est fourni par le jeu de contours. Retrouver
  // l'orthographe complète de la commune dans la liste des communes associées.
  const townKey=name=>String(name||'').replace(/\([^)]*\)/g,'').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toUpperCase().replace(/Œ/g,'OE').replace(/\bSTE\b/g,'SAINTE').replace(/\bST\b/g,'SAINT').replace(/[^A-Z0-9]/g,'');
  const townAliases=Object.freeze({'22160':'Callac','22460':'Uzel','29242':'Ouessant','29460':'Hôpital-Camfrout'});
  const mainTown=e=>townAliases[e.code]||(e.places||[]).find(p=>townKey(p)===townKey(e.name))||((e.places||[]).length===1?e.places[0]:'');
  root.HentZone={normalize,postal,allows,chunks,summary,isQf,QF_CODES,mainTown};
  root.HentZonePicker=function({get,save,open,close,summary}){
    const $=id=>document.getElementById(id);
    let draft=null,map=null,shapes=null,labels=null,departments=null,catalog=[],geo=null,loading=null,session=0,labelFrame=0;
    const variants=()=>document.body.classList.contains('pref-dark')?{line:'#8bb9d2',fill:'#263645',selected:'#2e9466',selectedLine:'#6be5a0',outline:'#c8dfe8',muted:'#29313a'}:{line:'#7cadce',fill:'#fcfdfe',selected:'#83d5a5',selectedLine:'#16794d',outline:'#526a7c',muted:'#e8edf0'};
    const styleFor=e=>{const c=variants(),active=draft.codes.includes(e.code),match=matches(e);return {color:active?c.selectedLine:c.line,weight:active?2:1,fillColor:active?c.selected:match?c.fill:c.muted,fillOpacity:active?.94:match?1:.75,opacity:match||active?1:.5,interactive:true}};
    const matches=e=>{const filter=$('zoneFilter').value.trim().toLocaleLowerCase('fr'),dept=$('zoneDept').value;return (!dept||e.code.startsWith(dept))&&(!filter||e.code.includes(filter)||e.places.some(p=>p.toLocaleLowerCase('fr').includes(filter)))};
    function updateSummary(){summary.textContent=root.HentZone.summary(get())}
    function toggle(code){if(!draft||!VALID.test(code))return;const i=draft.codes.indexOf(code);if(i<0)draft.codes.push(code);else draft.codes.splice(i,1);draft.codes.sort();draft.enabled=draft.codes.length>0;render()}
    function codeLabel(e,active,city,width,height){
      const el=document.createElement('span');el.className='postal-code-label'+(active?' selected':'')+(city?' with-city':'');
      const code=document.createElement('span');code.className='postal-code-number';code.textContent=e.code;el.append(code);
      if(city){const name=document.createElement('span');name.className='postal-city-name';name.textContent=city;el.append(name)}
      el.title=[e.code,mainTown(e)].filter(Boolean).join(' ');
      return L.divIcon({className:'postal-code-icon',html:el,iconSize:[width,height],iconAnchor:[width/2,height/2]});
    }
    function refreshLabels(){
      if(!map||!labels||!draft||!geo)return;labels.clearLayers();
      // Éviter les chevauchements avec des rectangles de taille réelle : en
      // vue régionale les codes restent lisibles ; les villes suivent au zoom.
      const bounds=map.getBounds(),size=map.getSize(),used=[],zoom=map.getZoom(),filter=$('zoneFilter').value.trim(),filtered=!!(filter||$('zoneDept').value);
      const ranked=catalog.filter(e=>e.label&&(matches(e)||draft.codes.includes(e.code))).sort((a,b)=>(filtered?Number(matches(b))-Number(matches(a)):0)||Number(draft.codes.includes(b.code))-Number(draft.codes.includes(a.code))||b.area-a.area);
      const ctx=document.createElement('canvas').getContext('2d');if(ctx)ctx.font='650 10px system-ui, sans-serif';
      function fits(p,w,h){
        if(p.x<w/2+2||p.x>size.x-w/2-2||p.y<h/2+2||p.y>size.y-h/2-2)return false;
        // Réserver l'espace des contrôles de carte en haut et du compteur/attribution en bas.
        if(p.y-h/2<47&&(p.x-w/2<44||p.x+w/2>size.x-119))return false;
        if(p.y+h/2>size.y-46)return false;
        return !used.some(o=>Math.abs(p.x-o.x)<(w+o.w)/2+4&&Math.abs(p.y-o.y)<(h+o.h)/2+4);
      }
      for(const e of ranked){
        const [lon,lat]=e.label,p=map.latLngToContainerPoint([lat,lon]),active=draft.codes.includes(e.code);
        if(!bounds.contains([lat,lon]))continue;
        const city=mainTown(e),cityWidth=city?Math.ceil((ctx?ctx.measureText(city).width:city.length*6)+10):0;
        const canShowCity=!!city&&(zoom>=9||(zoom>=8&&active)||(filter&&matches(e)));
        let name=canShowCity?city:'',w=name?Math.max(42,cityWidth):40,h=name?30:17;
        if(name&&!fits(p,w,h)){name='';w=40;h=17}
        if(!fits(p,w,h))continue;
        used.push({x:p.x,y:p.y,w,h});
        labels.addLayer(L.marker([lat,lon],{icon:codeLabel(e,active,name,w,h),interactive:false,keyboard:false,zIndexOffset:active?100:0}));
      }
    }
    function queueLabels(){cancelAnimationFrame(labelFrame);labelFrame=requestAnimationFrame(refreshLabels)}
    function render(){
      if(!draft)return;
      $('zoneEnabled').checked=draft.enabled;
      const qfActive=isQf(draft);$('zoneQfPreset').setAttribute('aria-pressed',String(qfActive&&draft.enabled));$('zoneQfPreset').querySelector('.zone-preset-mark').textContent=qfActive&&draft.enabled?'✓':'+';
      $('zoneCount').textContent=draft.codes.length+' code'+(draft.codes.length!==1?'s':'')+' sélectionné'+(draft.codes.length!==1?'s':'');
      $('zoneMapCount').textContent=draft.codes.length+' sélectionné'+(draft.codes.length!==1?'s':'');
      $('zoneSave').disabled=draft.enabled&&!draft.codes.length;
      const selected=$('zoneSelected');selected.replaceChildren();
      for(const code of draft.codes){const b=document.createElement('button');b.type='button';b.textContent=code+' ×';b.setAttribute('aria-label','Retirer '+code);b.onclick=()=>toggle(code);selected.append(b)}
      const found=catalog.filter(matches),list=$('zoneList');list.replaceChildren();
      for(const e of found){const b=document.createElement('button');b.type='button';b.className='zone-row';b.setAttribute('aria-pressed',String(draft.codes.includes(e.code)));const tick=document.createElement('span');tick.className='zone-tick';tick.textContent=draft.codes.includes(e.code)?'✓':'+';const tx=document.createElement('span'),strong=document.createElement('strong'),small=document.createElement('small');strong.textContent=e.code;small.textContent=e.places.join(', ');tx.append(strong,small);b.append(tick,tx);b.onclick=()=>toggle(e.code);list.append(b)}
      if(!found.length&&catalog.length)list.textContent='Aucun code correspondant.';
      if(shapes){const byCode=new Map(catalog.map(e=>[e.code,e]));shapes.eachLayer(l=>{const e=byCode.get(l.feature.properties.code);if(e)l.setStyle(styleFor(e))});queueLabels()}
    }
    function installGeometry(){
      if(!map||!geo||shapes)return;
      const area=f=>{const fn=r=>Math.abs(r.reduce((a,p,i)=>i?a+r[i-1][0]*p[1]-p[0]*r[i-1][1]:a,0))/2;const p=f.geometry.type==='Polygon'?[f.geometry.coordinates]:f.geometry.coordinates;return p.reduce((a,poly)=>a+fn(poly[0]),0)};
      catalog=geo.features.map(f=>({...f.properties,area:area(f)})).sort((a,b)=>a.code.localeCompare(b.code));
      const byCode=new Map(catalog.map(e=>[e.code,e]));
      shapes=L.geoJSON(geo,{style:f=>styleFor(byCode.get(f.properties.code)),onEachFeature:(f,l)=>{
        const e=byCode.get(f.properties.code);l.on('click',()=>toggle(e.code));const el=document.createElement('span');el.textContent=[e.code,mainTown(e)].filter(Boolean).join(' ');l.bindTooltip(el,{sticky:true,direction:'top'});
        l.on('add',()=>{const p=l.getElement?.();if(p){p.setAttribute('aria-label',e.code+' '+e.places.join(', '));p.setAttribute('role','button')}});
      }}).addTo(map);
      if(geo.departments)departments=L.geoJSON(geo.departments,{interactive:false,style:{color:variants().outline,weight:1.55,fill:false,opacity:.8}}).addTo(map);
      labels=L.layerGroup().addTo(map);
      render();map.fitBounds(shapes.getBounds(),{padding:[12,12]});
    }
    async function catalogLoad(mine){
      if(geo){if(mine===session){installGeometry();render();$('zoneStatus').textContent='Zoomez pour afficher les villes et les codes postaux, puis touchez les secteurs à retenir.';$('zoneRetry').hidden=true}return}
      $('zoneStatus').textContent='Chargement des secteurs…';
      if(!loading)loading=(async()=>{const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),15000);try{const r=await fetch('./bretagne-postal-zones.geojson',{signal:controller.signal});if(!r.ok)throw Error();const v=await r.json();if(v.type!=='FeatureCollection'||!Array.isArray(v.features)||!v.features.length)throw Error();geo=v;}finally{clearTimeout(timer)}})().finally(()=>loading=null);
      try{await loading;if(mine!==session||!draft)return;installGeometry();$('zoneStatus').textContent='Zoomez pour afficher les villes et les codes postaux, puis touchez les secteurs à retenir.';$('zoneRetry').hidden=true;render()}
      catch{if(mine!==session)return;$('zoneStatus').textContent='Carte indisponible. Ajoutez vos codes manuellement ou réessayez.';$('zoneRetry').hidden=false;
        if(!catalog.length)try{const r=await fetch('./bretagne-postal.json');if(r.ok){const data=await r.json();if(mine===session&&draft&&Array.isArray(data)){catalog=data;render()}}}catch{}
      }
    }
    function fitVisible(){
      if(!shapes||!map)return;
      const visible=shapes.getLayers().filter(l=>matches(l.feature.properties));
      if(!visible.length)return;
      const b=L.latLngBounds([]);visible.forEach(l=>b.extend(l.getBounds()));map.fitBounds(b,{padding:[22,22],maxZoom:12});
    }
    function expand(on){$('zoneScreen').classList.toggle('zone-map-expanded',on);$('zoneExpand').textContent=on?'Réduire':'Agrandir';$('zoneExpand').setAttribute('aria-pressed',String(on));requestAnimationFrame(()=>{map?.invalidateSize();queueLabels()})}
    function show(){
      draft=normalize(get());const mine=++session;open();$('zoneScreen').hidden=false;$('zoneFilter').value='';$('zoneDept').value='';$('zoneManual').value='';$('zoneError').textContent='';$('zoneRetry').hidden=true;
      if(!map){map=L.map('zoneMap',{zoomControl:true,minZoom:6,maxZoom:16,attributionControl:true}).fitBounds([[47.2,-5.15],[48.95,-.85]]);map.attributionControl.setPrefix(false);map.attributionControl.addAttribution('<a href="https://www.data.gouv.fr/datasets/contours-des-codes-postaux-france-code-officiel-geographique-2026" target="_blank" rel="noopener">Contours estimés : TempoGéo · ODbL</a>');map.on('zoomend moveend resize',queueLabels)}
      expand(false);requestAnimationFrame(()=>{if(mine!==session)return;map.invalidateSize();if(shapes)map.fitBounds(shapes.getBounds(),{padding:[12,12]});else map.fitBounds([[47.2,-5.15],[48.95,-.85]],{padding:[5,5]})});render();catalogLoad(mine);
    }
    function dismiss(){session++;draft=null;cancelAnimationFrame(labelFrame);$('zoneScreen').hidden=true;close()}
    $('zoneOpen').onclick=show;$('zoneBack').onclick=dismiss;$('zoneRetry').onclick=()=>catalogLoad(session);
    $('zoneFilter').oninput=render;$('zoneDept').onchange=()=>{render();fitVisible()};$('zoneFit').onclick=fitVisible;$('zoneExpand').onclick=()=>expand(!$('zoneScreen').classList.contains('zone-map-expanded'));
    $('zoneEnabled').onchange=e=>{draft.enabled=e.target.checked;render()};
    $('zoneQfPreset').onclick=()=>{if(!draft)return;draft.codes=[...QF_CODES];draft.enabled=true;$('zoneFilter').value='';$('zoneDept').value='';$('zoneError').textContent='';render();if(shapes&&map){const b=L.latLngBounds([]);for(const l of shapes.getLayers())if(draft.codes.includes(l.feature.properties.code))b.extend(l.getBounds());if(b.isValid())map.fitBounds(b,{padding:[22,22],maxZoom:12})}};

    $('zoneClear').onclick=()=>{draft.codes=[];draft.enabled=false;render()};
    $('zoneAdd').onclick=()=>{const s=$('zoneManual').value.trim();if(!VALID.test(s)||(catalog.length&&!catalog.some(e=>e.code===s))){$('zoneError').textContent='Saisis un code postal breton à 5 chiffres (22, 29, 35, 56).';return}$('zoneError').textContent='';if(!draft.codes.includes(s))toggle(s);$('zoneManual').value=''};
    $('zoneSave').onclick=()=>{if(draft.enabled&&!draft.codes.length)return;save(normalize(draft));updateSummary();dismiss()};
    const escape=e=>{if(e.key==='Escape'&&draft){e.stopImmediatePropagation();dismiss()}};
    document.addEventListener('keydown',escape,true);updateSummary();
    return {show,dismiss,destroy(){session++;draft=null;cancelAnimationFrame(labelFrame);document.removeEventListener('keydown',escape,true);map?.remove();map=null;$('zoneScreen').hidden=true}};
  }
})(window);
