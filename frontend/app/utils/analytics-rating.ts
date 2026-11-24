/**
 * Rules of the «Как вам оформление заказа?» card (D-40), framework-free: never twice for the same purchase,
 * at most once per 14 days per device, never when the user opted out of the anonymous statistics.
 * The card is counted as shown the moment it appears: leaving it unanswered does not bring it back.
 */
import { isOptedOut, type KeyValueStorage } from './analytics-queue'

export const RATING_KEY = 'optibuy-rating'
export const RATING_PAUSE_DAYS = 14
const MAX_REMEMBERED = 30
const DAY_MS = 24 * 60 * 60 * 1000

type RatingState = { lastShownAt: string | null, purchases: string[] }

const read = (storage: KeyValueStorage | null): RatingState => {
  try {
    const raw = storage?.getItem(RATING_KEY)
    const parsed = raw ? JSON.parse(raw) as Partial<RatingState> : null
    return {
      lastShownAt: typeof parsed?.lastShownAt === 'string' ? parsed.lastShownAt : null,
      purchases: Array.isArray(parsed?.purchases) ? parsed.purchases.filter(id => typeof id === 'string') : [],
    }
  }
  catch {
    return { lastShownAt: null, purchases: [] }
  }
}

export const shouldOfferRating = (storage: KeyValueStorage | null, purchaseId: string, now: Date): boolean => {
  if (!storage || isOptedOut(storage)) {
    return false
  }
  const state = read(storage)
  if (state.purchases.includes(purchaseId)) {
    return false
  }
  if (state.lastShownAt !== null) {
    const elapsed = now.getTime() - new Date(state.lastShownAt).getTime()
    if (Number.isFinite(elapsed) && elapsed < RATING_PAUSE_DAYS * DAY_MS) {
      return false
    }
  }
  return true
}

/** Remembers that the card was shown for this purchase now. */
export const markRatingShown = (storage: KeyValueStorage | null, purchaseId: string, now: Date): void => {
  const state = read(storage)
  const purchases = [...state.purchases.filter(id => id !== purchaseId), purchaseId].slice(-MAX_REMEMBERED)
  try {
    storage?.setItem(RATING_KEY, JSON.stringify({ lastShownAt: now.toISOString(), purchases } satisfies RatingState))
  }
  catch {
    // Storage is blocked: the card may show again, which is harmless.
  }
}

/** The comment is optional: trimmed, empty becomes «no comment», the server cuts it at 1000 characters. */
export const ratingComment = (text: string): string | undefined => {
  const trimmed = text.trim().slice(0, 1000)
  return trimmed === '' ? undefined : trimmed
}
