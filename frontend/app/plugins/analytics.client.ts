/**
 * Client side of D-40 (docs/api/11-analytics.md «Сбор на клиенте»):
 *  - product analytics: PAGE_VIEW per route TEMPLATE with the active time, funnel steps, timings and client errors go
 *    to the queue in `localStorage` and leave in batches (100 events / 10 minutes / page hidden / sign-out);
 *  - the cafe's own activity (active seconds per screen area) goes to `POST …/insights/activity`.
 * Nothing is collected for a visitor who is not signed in; the product analytics stops when the user opted out
 * (the cafe's activity is the organization's own data and does not depend on that switch).
 */
import { CSRF_HEADER } from '~/utils/api-client'
import {
  apiErrorKey,
  buildEvent,
  classifyResponse,
  createAnalyticsQueue,
  FLUSH_INTERVAL_MS,
  isOptedOut,
  routeTemplate,
  type EventInput,
  type KeyValueStorage,
  type SendResult,
} from '~/utils/analytics-queue'
import { FUNNEL_BY_TEMPLATE, installAnalytics } from '~/utils/analytics-hub'
import { areaForTemplate, createActiveClock, createActivityTracker } from '~/utils/activity-tracker'
import type { AnalyticsEvent, AnalyticsRole } from '~/utils/api-types-analytics'

const ROLES: Record<string, AnalyticsRole> = { CAFE: 'CAFE', SUPPLIER: 'SUPPLIER', STAFF: 'OPERATOR' }
const INPUT_EVENTS = ['pointerdown', 'keydown', 'wheel', 'touchstart', 'scroll'] as const
const MOUSEMOVE_STEP_MS = 1000

const localStorageOrNull = (): KeyValueStorage | null => {
  try {
    return window.localStorage
  }
  catch {
    return null
  }
}

const readCookie = (name: string): string | null => {
  const match = document.cookie.split('; ').find(row => row.startsWith(`${name}=`))
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null
}

type PostResult = { status: number, code: string | null }

/** Minimal POST with the CSRF header; `keepalive` lets the request outlive a closing page. Never throws. */
const post = async (url: string, body: unknown, keepalive: boolean): Promise<PostResult> => {
  const send = async (token: string | null): Promise<PostResult> => {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' }
    if (token) {
      headers[CSRF_HEADER] = token
    }
    const response = await fetch(url, { method: 'POST', headers, body: JSON.stringify(body), credentials: 'include', keepalive })
    let code: string | null = null
    if (response.status >= 400) {
      code = await response.json().then((problem: { code?: string }) => problem?.code ?? null, () => null)
    }
    return { status: response.status, code }
  }
  const freshToken = async (): Promise<string | null> => {
    try {
      const answer = await fetch('/api/auth/csrf', { credentials: 'include' })
      const data = await answer.json().catch(() => null) as { token?: string } | null
      return readCookie('XSRF-TOKEN') ?? data?.token ?? null
    }
    catch {
      return null
    }
  }
  try {
    // A hidden page cannot wait for a token: it uses the cookie it has.
    const token = readCookie('XSRF-TOKEN') ?? (keepalive ? null : await freshToken())
    const first = await send(token)
    if (first.status === 403 && first.code === 'CSRF_INVALID' && !keepalive) {
      return await send(await freshToken())
    }
    return first
  }
  catch {
    return { status: 0, code: null }
  }
}

export default defineNuxtPlugin(() => {
  const router = useRouter()
  const session = useSession()

  const queue = createAnalyticsQueue({
    storage: localStorageOrNull,
    send: async (events: AnalyticsEvent[], { keepalive }): Promise<SendResult> => {
      const { status, code } = await post('/api/analytics/batch', { events }, keepalive)
      return classifyResponse(status, code)
    },
  })
  const activity = createActivityTracker(localStorageOrNull)
  const clock = createActiveClock(() => Date.now())

  let template = '/other'
  let pageMs = 0
  let viewEmitted = false
  let activityFlushing = false

  const signedIn = (): boolean => session.isAuthenticated?.value === true
  const role = (): AnalyticsRole => ROLES[session.kind?.value ?? ''] ?? 'GUEST'
  const isCafe = (): boolean => session.kind?.value === 'CAFE' && session.can?.('PURCHASES_READ') === true

  const emit = (input: Omit<EventInput, 'page' | 'role'>): void => {
    if (!signedIn() || isOptedOut(localStorageOrNull())) {
      return
    }
    queue.enqueue(buildEvent({ ...input, page: template, role: role() }))
  }

  /** Moves the active time measured so far into the page counter and the cafe's area counter. */
  const commitActive = (): void => {
    const ms = clock.take()
    if (ms <= 0) {
      return
    }
    pageMs += ms
    if (isCafe()) {
      activity.add(areaForTemplate(template), ms)
    }
  }

  const emitView = (): void => {
    if (viewEmitted && pageMs <= 0) {
      return
    }
    emit({ name: 'PAGE_VIEW', durationMs: pageMs })
    pageMs = 0
    viewEmitted = true
  }

  const flushActivity = async (keepalive: boolean): Promise<void> => {
    const organizationId = session.activeMembership?.value?.organizationId
    if (activityFlushing || !isCafe() || !organizationId) {
      return
    }
    const batch = activity.peek()
    if (Object.keys(batch.seconds).length === 0) {
      return
    }
    activityFlushing = true
    try {
      const { status } = await post(`/api/organizations/${organizationId}/insights/activity`, { seconds: batch.seconds }, keepalive)
      // 400: the batch is invalid and would never be accepted — drop it.
      if ((status >= 200 && status < 300) || status === 400) {
        activity.confirm(batch.covered)
      }
    }
    finally {
      activityFlushing = false
    }
  }

  const enter = (matchedPath: string | undefined): void => {
    template = routeTemplate(matchedPath)
    pageMs = 0
    viewEmitted = false
    if (!signedIn()) {
      // Nothing of a previous user may reach the next one (the queue is sent under the pseudonym of whoever is signed in).
      if (session.loaded?.value) {
        queue.clear()
        activity.clear()
      }
      return
    }
    const step = isCafe() ? FUNNEL_BY_TEMPLATE[template] : undefined
    if (step) {
      emit({ name: 'FUNNEL_STEP', step })
    }
  }

  const leave = (): void => {
    commitActive()
    emitView()
  }

  let started = false
  router.afterEach((to, from) => {
    if (started && to.path === from.path) {
      // A query or hash change is the same view.
      return
    }
    try {
      if (started) {
        leave()
      }
    }
    catch {
      // see below
    }
    started = true
    try {
      enter(to.matched.at(-1)?.path)
    }
    catch {
      // Analytics must never break navigation.
    }
  })

  /* ------------------------------------------------------------ activity clock and flush triggers */

  let lastMove = 0
  for (const name of INPUT_EVENTS) {
    window.addEventListener(name, () => clock.input(), { passive: true, capture: true })
  }
  window.addEventListener('mousemove', () => {
    const at = Date.now()
    if (at - lastMove >= MOUSEMOVE_STEP_MS) {
      lastMove = at
      clock.input()
    }
  }, { passive: true })

  const onHidden = (): void => {
    clock.setVisible(false)
    commitActive()
    emitView()
    void queue.flush({ keepalive: true })
    void flushActivity(true)
  }
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      onHidden()
    }
    else {
      clock.setVisible(true)
    }
  })
  window.addEventListener('pagehide', onHidden)

  window.setInterval(() => {
    commitActive()
    void queue.flush()
    void flushActivity(false)
  }, FLUSH_INTERVAL_MS)

  installAnalytics({
    funnel: (step, value) => emit({ name: 'FUNNEL_STEP', step, value }),
    timing: (key, durationMs) => emit({ name: 'TIMING', key, durationMs }),
    action: (key, value) => emit({ name: 'ACTION', key, value }),
    clientError: status => emit({ name: 'CLIENT_ERROR', key: apiErrorKey(status) }),
    flushForLogout: async () => {
      commitActive()
      emitView()
      await Promise.all([queue.flushAndClear(), flushActivity(false)])
      activity.clear()
    },
  })
})
