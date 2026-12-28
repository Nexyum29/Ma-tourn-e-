const CACHE='hentmat-gps-v20';
const FILES=['./','./index.html','./navigation.css?v=20','./navigation.js?v=20','./navigation-map.js?v=20','./search-zone.js?v=20','./bretagne-postal.json','./tour-engine.js?v=20','./firebase-config.js','./account.js?v=20','./leaflet-maplibre-gl.js','./manifest.webmanifest','./logo-hent-mat.png','./icon-192.png','./icon-512.png','https://unpkg.com/leaflet@1.9.4/dist/leaflet.css','https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'];
self.addEventListener('install',e=>{self.skipWaiting();e.waitUntil(caches.open(CACHE).then(c=>c.addAll(FILES)))});
self.addEventListener('activate',e=>e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n!==CACHE).map(n=>caches.delete(n)))).then(()=>self.clients.claim())));
// Réseau d'abord (mises à jour), cache si hors connexion
self.addEventListener('fetch',e=>{const u=new URL(e.request.url);if(e.request.method!=='GET'||(u.origin!==location.origin&&u.hostname!=='unpkg.com'))return;
e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(CACHE).then(c=>c.put(e.request,copy))}return r}).catch(()=>caches.match(e.request)))});
