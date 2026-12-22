const version='seatrush-offline-v1'
self.addEventListener('install', event=>event.waitUntil(caches.open(version).then(cache=>cache.addAll(['/offline.html','/offline.js']))))
self.addEventListener('activate', event=>event.waitUntil(self.clients.claim()))
self.addEventListener('fetch', event=>{
  const url=new URL(event.request.url)
  if(url.origin!==self.location.origin || event.request.method!=='GET') return
  if(url.pathname==='/offline.js' || url.pathname==='/offline.html' || (event.request.mode==='navigate' && url.pathname==='/bookings')) {
    event.respondWith(fetch(event.request).catch(async()=>{
      const cache=await caches.open(version)
      return cache.match(url.pathname==='/offline.js'?'/offline.js':'/offline.html')
    }))
  }
})
