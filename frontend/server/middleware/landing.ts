import { parseAppMode } from '../utils/app-mode'
import { landingDecision, rewriteLandingHtml } from '../utils/landing'

/**
 * D-42: the landing page as the answer of `/` for a visitor without the backend's session cookie, and of `/welcome`
 * always. No redirect and no backend call, so it works while the backend sleeps. Read once through a Nitro server
 * asset and kept in memory.
 */
let cached: string | null = null

const toText = (raw: unknown): string =>
  typeof raw === 'string' ? raw : raw instanceof Uint8Array ? new TextDecoder().decode(raw) : String(raw)

const landingHtml = async (): Promise<string> => {
  if (cached === null) {
    const raw = await useStorage('assets:landing').getItem('index.html')
    cached = rewriteLandingHtml(toText(raw))
  }
  return cached
}

export default defineEventHandler(async (event) => {
  const mode = parseAppMode(useRuntimeConfig(event).public.appMode)
  const decision = landingDecision({ method: event.method, path: event.path, cookie: getRequestHeader(event, 'cookie'), mode })
  if (decision === 'pass') return
  if (decision === 'to-login') return sendRedirect(event, '/auth/login', 302)
  setResponseHeaders(event, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-cache', 'Vary': 'Cookie' })
  return await landingHtml()
})
