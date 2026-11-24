/**
 * Active time of a cafe on the purchase screens (D-40, F-… «Итоги года»), framework-free.
 *
 * «Active» = the tab is visible and there was an input within the last 60 seconds. The clock measures it;
 * the tracker keeps milliseconds per screen area in `localStorage` (`optibuy-activity`) and hands them out in
 * batches for `POST …/insights/activity` (whole seconds, 0…3600 per area). This is the cafe's own statistic:
 * it does not depend on the product-analytics opt-out, and only CAFE sessions are counted.
 */
import type { ActivityArea, ActivitySeconds } from './api-types-analytics'
import { ACTIVITY_AREAS } from './api-types-analytics'
import type { KeyValueStorage } from './analytics-queue'

export const ACTIVITY_KEY = 'optibuy-activity'
export const IDLE_LIMIT_MS = 60_000
export const MAX_SECONDS_PER_AREA = 3600

/** Screen area of a route template; screens outside the purchase flow are not counted. */
export const areaForTemplate = (template: string): ActivityArea | null => {
  if (template === '/catalog/find-supplier') {
    return 'SOURCING'
  }
  if (template === '/catalog') {
    return 'CATALOG'
  }
  if (template.startsWith('/catalog/')) {
    return 'PRODUCT'
  }
  if (template === '/suppliers' || template.startsWith('/suppliers/')) {
    return 'SUPPLIERS'
  }
  if (template === '/cart') {
    return 'CART'
  }
  if (template === '/cart/checkout') {
    return 'CHECKOUT'
  }
  if (template === '/purchases' || template.startsWith('/purchases/')) {
    return 'PURCHASES'
  }
  return null
}

/** Counts the time the person really spent on the page: visible tab and a recent input. */
export const createActiveClock = (now: () => number, idleMs = IDLE_LIMIT_MS) => {
  let total = 0
  let lastTick = now()
  let lastInput = lastTick
  let visible = true

  const advance = (at: number): void => {
    if (visible) {
      const activeUntil = Math.min(at, lastInput + idleMs)
      if (activeUntil > lastTick) {
        total += activeUntil - lastTick
      }
    }
    lastTick = Math.max(lastTick, at)
  }

  return {
    input: (): void => {
      const at = now()
      advance(at)
      lastInput = at
    },
    setVisible: (value: boolean): void => {
      const at = now()
      advance(at)
      visible = value
      if (value) {
        // Coming back to the tab is an action of the person.
        lastInput = at
      }
    },
    /** Active milliseconds since the last `take`; the counter starts again. */
    take: (): number => {
      advance(now())
      const taken = total
      total = 0
      return taken
    },
  }
}

type Millis = Partial<Record<ActivityArea, number>>

const readMillis = (storage: KeyValueStorage | null): Millis => {
  try {
    const raw = storage?.getItem(ACTIVITY_KEY)
    const parsed: unknown = raw ? JSON.parse(raw) : null
    if (typeof parsed !== 'object' || parsed === null) {
      return {}
    }
    const result: Millis = {}
    for (const area of ACTIVITY_AREAS) {
      const value = (parsed as Record<string, unknown>)[area]
      if (typeof value === 'number' && Number.isFinite(value) && value > 0) {
        result[area] = value
      }
    }
    return result
  }
  catch {
    return {}
  }
}

const writeMillis = (storage: KeyValueStorage | null, millis: Millis): void => {
  try {
    if (Object.keys(millis).length === 0) {
      storage?.removeItem(ACTIVITY_KEY)
    }
    else {
      storage?.setItem(ACTIVITY_KEY, JSON.stringify(millis))
    }
  }
  catch {
    // Storage is blocked: the statistic is lost, the screen is not affected.
  }
}

export type ActivityBatch = {
  /** Whole seconds per area, each 1…3600; an empty object means nothing to send. */
  seconds: ActivitySeconds
  /** Milliseconds that this batch covers; pass it to `confirm` after the server accepted the batch. */
  covered: Millis
}

export const createActivityTracker = (storage: () => KeyValueStorage | null) => {
  /** Adds active milliseconds to an area; a screen without an area is ignored. */
  const add = (area: ActivityArea | null, ms: number): void => {
    if (area === null || !Number.isFinite(ms) || ms <= 0) {
      return
    }
    const store = storage()
    const millis = readMillis(store)
    millis[area] = (millis[area] ?? 0) + ms
    writeMillis(store, millis)
  }

  /** What would be sent now: whole seconds, clamped to 3600 per area (the rest waits for the next batch). */
  const peek = (): ActivityBatch => {
    const millis = readMillis(storage())
    const seconds: ActivitySeconds = {}
    const covered: Millis = {}
    for (const area of ACTIVITY_AREAS) {
      const ms = millis[area]
      if (!ms) {
        continue
      }
      const whole = Math.min(MAX_SECONDS_PER_AREA, Math.floor(ms / 1000))
      if (whole >= 1) {
        seconds[area] = whole
        covered[area] = whole * 1000
      }
    }
    return { seconds, covered }
  }

  /** The server accepted the batch: forget what it covered, keep fractions and the clamped remainder. */
  const confirm = (covered: Millis): void => {
    const store = storage()
    const millis = readMillis(store)
    const rest: Millis = {}
    for (const area of ACTIVITY_AREAS) {
      const left = (millis[area] ?? 0) - (covered[area] ?? 0)
      if (left > 0) {
        rest[area] = left
      }
    }
    writeMillis(store, rest)
  }

  const clear = (): void => writeMillis(storage(), {})

  return { add, peek, confirm, clear }
}

export type ActivityTracker = ReturnType<typeof createActivityTracker>
