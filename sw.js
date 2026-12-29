const CACHE='hentmat-gps-v28.3-shell';
const FILES=['./','./index.html','./privacy.html','./navigation.css?v=28.3','./navigation.js?v=28.3','./navigation-map.js?v=28.3','./search-zone.js?v=28.3','./poi-index.js?v=28.3','./bretagne-postal.json','./bretagne-postal-zones.geojson','./tour-engine.js?v=28.3','./tour-tools.js?v=28.3','./firebase-config.js','./stats-collector.js?v=28.3','./account.js?v=28.3','./leaflet-maplibre-gl.js','./manifest.webmanifest','./logo-hent-mat.png','./icon-192.png','./icon-512.png','https://unpkg.com/leaflet@1.9.4/dist/leaflet.css','https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'];
const SDK='https://www.gstatic.com/firebasejs/10.14.1/';
const OPTIONAL=[SDK+'firebase-app.js',SDK+'firebase-auth.js',SDK+'firebase-firestore.js','https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css','https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js'];
const absolute=p=>new URL(p,self.registration.scope).href;
const core=new Set(FILES.map(absolute)),optional=new Set(OPTIONAL);
self.addEventListener('install',e=>e.waitUntil((async()=>{
 const c=await caches.open(CACHE);
 // Only a complete app shell may replace the previous worker.
 await c.addAll(FILES.map(p=>new Request(absolute(p),{cache:'reload'})));
 // Public JS/CSS only; failure of optional libraries must not invalidate the shell.
 await Promise.allSettled(OPTIONAL.map(async p=>{const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),7000);try{const r=await fetch(p,{signal:controller.signal,cache:'reload'});if(r.ok)await c.put(p,r)}finally{clearTimeout(timer)}}));
 await self.skipWaiting();
})()));
self.addEventListener('activate',e=>e.waitUntil((async()=>{
 // GitHub Pages shares an origin between repositories. Never clear another app's cache.
 await Promise.all((await caches.keys()).filter(k=>k!==CACHE&&/^hentmat-gps-v\d+(?:\.\d+)?(?:-shell)?$/.test(k)).map(k=>caches.delete(k)));
 await self.clients.claim();
})()));
self.addEventListener('fetch',e=>{
 const q=e.request,u=new URL(q.url),scope=new URL(self.registration.scope);
 if(q.method!=='GET')return;
 const nav=q.mode==='navigate'&&u.origin===scope.origin&&u.pathname.startsWith(scope.pathname);
 const sdk=u.origin==='https://www.gstatic.com'&&u.pathname.startsWith('/firebasejs/10.14.1/')&&u.pathname.endsWith('.js')&&!u.search;
 if(!nav&&!core.has(u.href)&&!optional.has(u.href)&&!sdk)return;
 // No address searches, routes, map tiles, Google authentication responses, or customer data in Cache Storage.
 e.respondWith((async()=>{
  const c=await caches.open(CACHE);
  if(nav){const path=u.pathname===scope.pathname||u.pathname===scope.pathname+'index.html'?absolute('./index.html'):u.origin+u.pathname;
   const hit=core.has(path)?await c.match(path):null;if(hit)return hit;
  }else{const hit=await c.match(q);if(hit)return hit}
  try{const r=await fetch(q);if(r.ok&&!nav){await c.put(q,r.clone()).catch(()=>{})}return r}
  catch{return new Response('Hent Mat : connexion nécessaire pour cette ressource.',{status:503,headers:{'Content-Type':'text/plain; charset=utf-8'}})}
 })());
});
