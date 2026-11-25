import { buildServiceWorker } from '../utils/sw-source'

/**
 * D-41: GET /sw.js, generated per build. A new build changes the cache name, so the old cache is
 * dropped on activate. no-store: the browser must always see the newest worker.
 */
const startedAt = Date.now().toString(36)

const buildId = (): string => {
  const configured = useRuntimeConfig().app?.buildId
  return typeof configured === 'string' && configured.length > 0 ? configured : startedAt
}

export default defineEventHandler((event) => {
  setResponseHeader(event, 'Content-Type', 'application/javascript; charset=utf-8')
  setResponseHeader(event, 'Cache-Control', 'no-cache, no-store')
  return buildServiceWorker(buildId())
})
