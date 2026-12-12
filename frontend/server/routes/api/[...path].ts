import { blockedApiPath, notFoundProblem, parseAppMode } from '../../utils/app-mode'
import { backendHeaders, DEFAULT_API_MAX_BODY_BYTES, isBoundedBody, payloadTooLarge, readAtMost, requestId } from '../../utils/api-proxy'
import { coldStartFetch, DEFAULT_API_COLD_START_WAIT_MS, NO_WAIT_HEADER, serviceStarting, wantsNoWait } from '../../utils/cold-start'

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
 *
 * Q-05: a backend that is waking up (connection refused, or Render's own 502/503/504) is waited for up to
 * NUXT_API_COLD_START_WAIT_MS (20 s; 0 = off), repeating only requests that are safe to repeat (see coldStartFetch);
 * when the wait runs out the answer is 503 SERVICE_STARTING instead of an opaque 502. The browser repeats the request
 * itself (Q-06); SSR sends x-optibuy-no-wait: 1 and gets that 503 after one attempt, never waiting.
 */
export default defineEventHandler(async (event) => {
  const { apiProxyTarget, apiMaxBodyBytes, apiColdStartWaitMs } = useRuntimeConfig(event)
  const target = new URL(event.path, apiProxyTarget).toString()
  const clientAddress = event.node.req.socket.remoteAddress
  const incoming = event.node.req.headers as Record<string, string | undefined>
  const id = requestId(incoming['x-request-id'])
  // before proxying: the proxy's own error (502 when the backend is down) carries the id too; the backend's answer
  // sets the same value
  setResponseHeader(event, 'x-request-id', id)

  // D-42: the public build has no /api/admin/**, the admin build no /api/public/**: answered here, the backend is not asked.
  if (blockedApiPath(parseAppMode(useRuntimeConfig(event).public.appMode), event.path)) {
    setResponseStatus(event, 404)
    setResponseHeaders(event, { 'content-type': 'application/problem+json', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' })
    return JSON.stringify(notFoundProblem(event.path, id))
  }

  const waitConfigured = Number(apiColdStartWaitMs ?? DEFAULT_API_COLD_START_WAIT_MS)
  const startingFetch = coldStartFetch(fetch, {
    method: event.method,
    waitMs: Number.isFinite(waitConfigured) ? waitConfigured : DEFAULT_API_COLD_START_WAIT_MS,
    noWait: wantsNoWait(incoming[NO_WAIT_HEADER]),
    onGiveUp: () => {
      const problem = serviceStarting(event.path, incoming['accept-language'], id)
      return new Response(JSON.stringify(problem.body), {
        status: 503,
        headers: {
          'content-type': 'application/problem+json',
          'content-language': problem.language,
          'retry-after': '10',
          'cache-control': 'no-store',
          'x-content-type-options': 'nosniff',
          'x-request-id': id,
        },
      })
    },
  })

  if (!isBoundedBody(event.method, incoming['content-type'])) {
    return proxyRequest(event, target, {
      streamRequest: true,
      // a streamed (multipart) body cannot be re-sent: only a request without one is repeated
      fetch: ['GET', 'HEAD', 'OPTIONS'].includes(event.method) ? startingFetch : fetch,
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
    fetch: startingFetch,
    fetchOptions: {
      method: event.method,
      body: new Uint8Array(body),
      headers: backendHeaders(getProxyRequestHeaders(event), clientAddress, { dropLength: true, id }),
    },
  })
})
