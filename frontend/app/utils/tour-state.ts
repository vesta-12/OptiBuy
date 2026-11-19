/**
 * First-run tour state (pure part). The state lives on the server (`Me.tour`): a newly registered user gets
 * `{ active: true, seen: [] }`, users registered earlier `{ active: false, seen: [] }`. «Пропустить все подсказки»
 * sets `active: false` for good.
 */
import type { TourState } from '~/utils/api-types'

export const startFresh = (): TourState => ({ active: true, seen: [] })

export const restart = (): TourState => startFresh()

export const shouldShow = (state: TourState | null | undefined, tourKey: string): boolean =>
  state?.active === true && !state.seen.includes(tourKey)

export const markSeen = (state: TourState, tourKey: string): TourState =>
  state.seen.includes(tourKey) ? state : { ...state, seen: [...state.seen, tourKey] }

export const skipAll = (state: TourState | null | undefined): TourState => ({ seen: [], ...state, active: false })

/**
 * Optimistic save: `apply` updates the session's local `me.tour` at once, `put` sends it to the server
 * (`PUT /api/auth/me/tour`, the whole state, last write wins). A failed request keeps the local value for
 * this session: a hint must never break the page, so the error is swallowed and nothing is retried.
 */
export const saveTourState = async (
  next: TourState,
  io: { apply: (state: TourState) => void, put: (state: TourState) => Promise<unknown> },
): Promise<void> => {
  io.apply(next)
  try {
    await io.put(next)
  }
  catch {
    // the server did not take it: the tour state stays local until the next session read
  }
}
