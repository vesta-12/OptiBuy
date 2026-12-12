import { parseAppMode } from '../utils/app-mode'

/**
 * D-42, admin mode. Runs in Nitro's `request` hook, before static files are served:
 * no landing files and no PWA manifest or worker, a noindex header on every answer and a disallow-all robots.txt.
 */
const HIDDEN = ['/landing', '/manifest.webmanifest', '/sw.js', '/offline.html', '/welcome/']

export default defineNitroPlugin((nitroApp) => {
  nitroApp.hooks.hook('request', (event) => {
    const mode = parseAppMode(useRuntimeConfig(event).public.appMode)
    if (mode !== 'admin') return
    setResponseHeader(event, 'X-Robots-Tag', 'noindex, nofollow')
    const path = event.path.split(/[?#]/)[0]!.toLowerCase()
    if (path === '/robots.txt') {
      setResponseHeader(event, 'Content-Type', 'text/plain; charset=utf-8')
      event.node.res.end('User-agent: *\nDisallow: /\n')
      return
    }
    if (HIDDEN.some(prefix => path === prefix || path.startsWith(prefix.endsWith('/') ? prefix : `${prefix}/`))) {
      event.node.res.statusCode = 404
      event.node.res.setHeader('Content-Type', 'text/plain; charset=utf-8')
      event.node.res.end('Not found')
    }
  })
})
