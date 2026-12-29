/* Hent Mat V26 – catalogue régional de lieux professionnels OpenStreetMap.
 * © les contributeurs OpenStreetMap, données sous ODbL : https://osm.org/copyright
 * Un extrait géographique borné par secteur, pas de requête par frappe. Aucun texte
 * de recherche ni position précise de l'utilisateur envoyé au service Overpass.
 */
(function(root){
 'use strict';
 const CACHE='hent_poi_public_v1',DAY=86400000,TTL=30*DAY,BAD=new Set(['parking','bench','waste_basket','toilets','drinking_water','vending_machine','recycling','bicycle_parking','shelter','hunting_stand','viewpoint','picnic_site','artwork','wayside_shrine','clock','fountain','yes','no']);
 const num=v=>typeof v==='number'&&Number.isFinite(v),round=v=>Math.round(v*1e5)/1e5;
 const normalize=s=>root.HentTools?.searchText(s)||String(s||'').toLowerCase();
 function area(rows,center){
  const points=rows.filter(x=>num(x.lat)&&num(x.lon));if(!points.length)return null;
  const ys=points.map(x=>x.lat),xs=points.map(x=>x.lon),box=[Math.floor((Math.min(...ys)-.065)*20)/20,Math.floor((Math.min(...xs)-.10)*20)/20,Math.ceil((Math.max(...ys)+.065)*20)/20,Math.ceil((Math.max(...xs)+.10)*20)/20];
  if(box[2]-box[0]>.95||box[3]-box[1]>1.45)return null;
  return {box,key:box.join(','),codes:rows.map(x=>x.code)};
 }
 function query(box){const b=box.join(',');return `[out:json][timeout:35];(nwr["name"]["shop"](${b});nwr["brand"]["shop"](${b});nwr["name"]["office"](${b});nwr["name"]["craft"](${b});nwr["name"]["amenity"](${b});nwr["name"]["tourism"](${b});nwr["name"]["healthcare"](${b});nwr["name"]["industrial"](${b}););out center;`;}
 function compact(data){if(!Array.isArray(data?.elements)||data.remark)throw Error('Catalogue incomplet');const retained=[],seen=new Set();for(const e of data.elements){const t=e.tags||{},lat=e.lat??e.center?.lat,lon=e.lon??e.center?.lon,category=[t.shop,t.office,t.craft,t.amenity,t.tourism,t.healthcare,t.industrial].find(v=>v&&!BAD.has(v)),name=t.name||t.brand;if(!name||!category||!num(lat)||!num(lon)||typeof name!=='string')continue;const code=String(t['addr:postcode']||''),city=String(t['addr:city']||''),street=[t['addr:housenumber'],t['addr:street']].filter(Boolean).join(' '),aliases=[t.brand,t.operator,t.official_name,t.short_name].filter(x=>typeof x==='string'&&x&&x!==name).join(' '),key=normalize(name)+'|'+round(lat)+'|'+round(lon);if(seen.has(key))continue;seen.add(key);retained.push({name:name.slice(0,140),aliases:aliases.slice(0,220),point:{lat:round(lat),lon:round(lon)},postal:/^\d{5}$/.test(code)?code:'',city:city.slice(0,80),street:street.slice(0,140),category:String(category).slice(0,40),approximate:e.type!=='node',osm:e.type+'/'+e.id});if(retained.length>22000)throw Error('Catalogue trop volumineux');}if(!retained.length)throw Error('Catalogue vide');return retained;}
 const inFlight=new Map(),memory=new Map(),lastTry=new Map();let storageLoaded=false,dbPromise;
 function read(){if(storageLoaded)return;storageLoaded=true;try{const rows=JSON.parse(root.localStorage.getItem(CACHE)||'[]');for(const v of rows)if(v&&typeof v.key==='string'&&Array.isArray(v.rows)&&v.rows.length<=22000&&Number.isFinite(v.at))memory.set(v.key,v)}catch{}}
 function db(){if(!root.indexedDB)return Promise.resolve(null);if(!dbPromise)dbPromise=new Promise(resolve=>{try{const r=root.indexedDB.open('hent_public_poi',1);r.onupgradeneeded=()=>r.result.createObjectStore('regions',{keyPath:'key'});r.onsuccess=()=>resolve(r.result);r.onerror=r.onblocked=()=>resolve(null)}catch{resolve(null)}});return dbPromise}
 async function diskRead(key){const d=await db();if(!d)return null;return new Promise(resolve=>{try{const r=d.transaction('regions','readonly').objectStore('regions').get(key);r.onsuccess=()=>resolve(r.result||null);r.onerror=()=>resolve(null)}catch{resolve(null)}})}
 async function save(record){const d=await db();if(d){try{const tx=d.transaction('regions','readwrite'),st=tx.objectStore('regions');st.put(record);const req=st.getAll();req.onsuccess=()=>{const records=req.result.sort((a,b)=>b.at-a.at);for(const r of records.slice(3))st.delete(r.key)};await new Promise(resolve=>{tx.oncomplete=tx.onabort=tx.onerror=resolve});return}catch{}}
  try{const records=[...memory.values()].sort((a,b)=>b.at-a.at).slice(0,2);while(records.length&&JSON.stringify(records).length>1200000)records.pop();if(records.length)root.localStorage.setItem(CACHE,JSON.stringify(records));}catch{/* Cache public facultatif : ne jamais toucher aux tournées. */}}
 function cached(spec){read();return memory.get(spec.key)?.rows||[];}
 async function get(spec){read();const mem=memory.get(spec.key);if(mem&&Date.now()-mem.at<TTL)return mem.rows;if(inFlight.has(spec.key))return inFlight.get(spec.key);
  const promise=(async()=>{let old=mem;try{const disk=await diskRead(spec.key);if(disk&&Array.isArray(disk.rows)&&Number.isFinite(disk.at)&&(!old||disk.at>old.at)){old=disk;memory.set(spec.key,disk)}if(old&&Date.now()-old.at<TTL)return old.rows;
   if(Date.now()-(lastTry.get(spec.key)||0)<DAY)return old?.rows||[];
   // At most two bounded public requests per day, once per zone. The stored
   // items are public postal polygons' bounding boxes, never user queries.
   try{const stamp=JSON.parse(root.localStorage.getItem(CACHE+'_attempts')||'[]').filter(x=>Date.now()-x.at<DAY);if(stamp.length>=2||stamp.some(x=>x.key===spec.key))return old?.rows||[];stamp.push({key:spec.key,at:Date.now()});root.localStorage.setItem(CACHE+'_attempts',JSON.stringify(stamp))}catch{}
   lastTry.set(spec.key,Date.now());const ctl=new AbortController(),timer=setTimeout(()=>ctl.abort(),42000);
   try{const url='https://overpass-api.de/api/interpreter?data='+encodeURIComponent(query(spec.box));const r=await fetch(url,{signal:ctl.signal});if(!r.ok)throw Error('Catalogue régional indisponible');const rows=compact(await r.json()),record={key:spec.key,at:Date.now(),rows};memory.set(spec.key,record);while(memory.size>3)memory.delete(memory.keys().next().value);void save(record);return rows}finally{clearTimeout(timer)}
  }catch{return old?.rows||[]}finally{inFlight.delete(spec.key)}})();inFlight.set(spec.key,promise);return promise;
 }
 const score=(q,row)=>Math.max(root.HentTools.searchScore(q,row.name),root.HentTools.searchScore(q,row.aliases),root.HentTools.searchScore(q,[row.name,row.aliases,row.city,row.postal].join(' ')));
 function find(rows,q,c,km,limit=15){return rows.map(row=>({row,score:score(q,row),d:km(c,row.point)})).filter(v=>v.score>=.60).sort((a,b)=>b.score-a.score||a.d-b.d).slice(0,limit);}
 root.HentPoiIndex={area,query,compact,get,cached,find};
})(typeof window!=='undefined'?window:globalThis);
