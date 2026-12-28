const CACHE='hentmat-gps-v21';
const FILES=['./','./index.html','./navigation.css?v=21','./navigation.js?v=21','./navigation-map.js?v=21','./search-zone.js?v=21','./bretagne-postal.json','./bretagne-postal-zones.geojson','./tour-engine.js?v=21','./tour-tools.js?v=21','./firebase-config.js','./account.js?v=21','./leaflet-maplibre-gl.js','./manifest.webmanifest','./logo-hent-mat.png','./icon-192.png','./icon-512.png','https://unpkg.com/leaflet@1.9.4/dist/leaflet.css','https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'];
self.addEventListener('install',e=>{self.skipWaiting();e.waitUntil(caches.open(CACHE).then(c=>c.addAll(FILES)))});
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n!==CACHE).map(n=>caches.delete(n)))).then(()=>self.clients.claim())));
// Réseau d'abord (mises à jour), cache si hors connexion
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);if(e.request.method!=='GET'||(u.origin!==location.origin&&u.hostname!=='unpkg.com'))return;
e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(CACHE).then(c=>c.put(e.request,copy)).catch(()=>{})}return r}).catch(async()=>await caches.match(e.request)||new Response("Hors connexion",{status:503})))});
