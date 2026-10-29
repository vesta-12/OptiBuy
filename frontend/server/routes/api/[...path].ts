/**
 * Same-origin proxy: /api/** → backend (NUXT_API_PROXY_TARGET at runtime).
 * Keeps the session cookie first-party, so the backend needs no permissive CORS.
 */
export default defineEventHandler((event) => {
  const { apiProxyTarget } = useRuntimeConfig(event)
  const target = new URL(event.path, apiProxyTarget)
  return proxyRequest(event, target.toString())
})
