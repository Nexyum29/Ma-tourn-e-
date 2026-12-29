const CACHE='hentmat-gps-v23';
const FILES=['./','./index.html','./privacy.html','./navigation.css?v=23','./navigation.js?v=23','./navigation-map.js?v=23','./search-zone.js?v=23','./bretagne-postal.json','./bretagne-postal-zones.geojson','./tour-engine.js?v=23','./tour-tools.js?v=23','./firebase-config.js','./account.js?v=23','./leaflet-maplibre-gl.js','./manifest.webmanifest','./logo-hent-mat.png','./icon-192.png','./icon-512.png','https://unpkg.com/leaflet@1.9.4/dist/leaflet.css','https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'];
self.addEventListener('install',e=>{self.skipWaiting();e.waitUntil(caches.open(CACHE).then(c=>c.addAll(FILES)))});
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n!==CACHE).map(n=>caches.delete(n)))).then(()=>self.clients.claim())));
// Réseau d'abord (mises à jour), cache si hors connexion
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);const sdk=u.origin==='https://www.gstatic.com'&&u.pathname.startsWith('/firebasejs/10.14.1/')&&u.pathname.endsWith('.js')&&!u.search;
if(e.request.method!=='GET'||(u.origin!==location.origin&&u.hostname!=='unpkg.com'&&!sdk))return;
e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(CACHE).then(c=>c.put(e.request,copy)).catch(()=>{})}return r}).catch(async()=>await caches.match(e.request)||new Response("Hors connexion",{status:503})))});
