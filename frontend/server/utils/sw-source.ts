import { swStrategy } from '../../app/utils/sw-routing'

/**
 * D-41: source of the service worker. Pure (no Nitro globals) so a test can parse it.
 * Caches static files only; never /api/** or HTML pages (decision in app/utils/sw-routing.ts).
 */
export const buildServiceWorker = (id: string): string => `'use strict'
const CACHE = ${JSON.stringify(`optibuy-static-${id}`)}
const OFFLINE_URL = '/offline.html'
const swStrategy = ${swStrategy.toString()}

self.addEventListener('install', (event) => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.add(OFFLINE_URL)).then(() => self.skipWaiting()))
})

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then(names => Promise.all(names.filter(name => name.indexOf('optibuy-') === 0 && name !== CACHE).map(name => caches.delete(name))))
      .then(() => self.clients.claim()),
  )
})

self.addEventListener('fetch', (event) => {
  const request = event.request
  const url = new URL(request.url)
  const strategy = swStrategy(url.pathname, request.method, request.mode, url.origin === self.location.origin)
  if (strategy === 'network') {
    return
  }
  if (strategy === 'navigate') {
    // The page itself always comes from the network; only the offline page is ever served from cache.
    event.respondWith(fetch(request).catch(() => caches.match(OFFLINE_URL)))
    return
  }
  if (strategy === 'cache-first') {
    event.respondWith(caches.match(request).then(hit => hit || fetchAndStore(request)))
    return
  }
  // stale-while-revalidate
  event.respondWith(caches.match(request).then((hit) => {
    const fresh = fetchAndStore(request).catch(() => hit)
    if (hit) {
      event.waitUntil(fresh)
      return hit
    }
    return fresh
  }))
})

function fetchAndStore(request) {
  return fetch(request).then((response) => {
    if (response.ok && response.type === 'basic') {
      const copy = response.clone()
      caches.open(CACHE).then(cache => cache.put(request, copy))
    }
    return response
  })
}
`
