/**
 * Same-origin proxy: /api/** → backend (NUXT_API_PROXY_TARGET at runtime).
 * Keeps the session cookie first-party, so the backend needs no permissive CORS.
 *
 * X-Forwarded-For is replaced, never passed on: it becomes the address of the connection this proxy received,
 * the only address the client cannot choose. The backend believes the header only from addresses listed in
 * TRUSTED_PROXIES (B0-08, docs/development/tasks/B0-08.md). A load balancer in front of this proxy would need
 * its own trusted hop here (B0-12).
 *
 * The body is streamed rather than read into memory first; the backend bounds its size (413 PAYLOAD_TOO_LARGE).
 */
export default defineEventHandler((event) => {
  const { apiProxyTarget } = useRuntimeConfig(event)
  const target = new URL(event.path, apiProxyTarget)
  return proxyRequest(event, target.toString(), {
    streamRequest: true,
    headers: { 'x-forwarded-for': event.node.req.socket.remoteAddress ?? '' },
  })
})
