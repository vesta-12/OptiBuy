import { backendHeaders, DEFAULT_API_MAX_BODY_BYTES, isBoundedBody, payloadTooLarge, readAtMost, requestId } from '../../utils/api-proxy'

/**
 * Same-origin proxy: /api/** → backend (NUXT_API_PROXY_TARGET at runtime).
 * Keeps the session cookie first-party, so the backend needs no permissive CORS.
 *
 * B0-08 (docs/development/tasks/B0-08.md):
 * - X-Forwarded-For is replaced, never passed on: it becomes the address of the connection this proxy received. The
 *   backend believes it only from TRUSTED_PROXIES. A load balancer in front of this proxy would need its own trusted
 *   hop here (B0-12).
 * - A body other than multipart is read here, at most NUXT_API_MAX_BODY_BYTES (1 MB, equal to the backend's
 *   MAX_REQUEST_BODY_SIZE). A longer one gets 413 PAYLOAD_TOO_LARGE from here and is not read further. Multipart keeps
 *   streaming; its limits come with the files (B0-11).
 *
 * B0-10 (D-24): X-Request-Id is chosen here by the backend's rule (the client's plain token or a new UUID) and sent
 * on, so the backend logs under the same id and the 413 of this proxy carries one too.
 */
export default defineEventHandler(async (event) => {
  const { apiProxyTarget, apiMaxBodyBytes } = useRuntimeConfig(event)
  const target = new URL(event.path, apiProxyTarget).toString()
  const clientAddress = event.node.req.socket.remoteAddress
  const incoming = event.node.req.headers as Record<string, string | undefined>
  const id = requestId(incoming['x-request-id'])
  // before proxying: the proxy's own error (502 when the backend is down) carries the id too; the backend's answer
  // sets the same value
  setResponseHeader(event, 'x-request-id', id)

  if (!isBoundedBody(event.method, incoming['content-type'])) {
    return proxyRequest(event, target, {
      streamRequest: true,
      headers: { 'x-forwarded-for': clientAddress ?? '', 'x-request-id': id },
    })
  }

  const limit = Number(apiMaxBodyBytes) || DEFAULT_API_MAX_BODY_BYTES
  const body = await readAtMost(event.node.req, limit + 1)
  if (body.length > limit) {
    const problem = payloadTooLarge(event.path, incoming['accept-language'], id)
    setResponseStatus(event, 413)
    setResponseHeaders(event, {
      'content-type': 'application/problem+json',
      'content-language': problem.language,
      'cache-control': 'no-store',
      'x-content-type-options': 'nosniff',
      'x-request-id': id,
      'connection': 'close',
    })
    return JSON.stringify(problem.body)
  }
  return sendProxy(event, target, {
    fetchOptions: {
      method: event.method,
      body: new Uint8Array(body),
      headers: backendHeaders(getProxyRequestHeaders(event), clientAddress, { dropLength: true, id }),
    },
  })
})
