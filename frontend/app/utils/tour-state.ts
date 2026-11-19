/**
 * First-run tour state (pure part). A newly registered user gets `{ active: true, seen: [] }` right after onboarding;
 * an absent state means "existing user" and the tour never starts by itself. «Пропустить все подсказки» sets
 * `active: false` for good. The thin storage wrapper below is the only code that touches localStorage.
 */

export type TourState = { active: boolean, seen: string[] }

export const TOUR_STORAGE_PREFIX = 'optibuy-tour:v1:'

export const tourStorageKey = (userId: string): string => `${TOUR_STORAGE_PREFIX}${userId}`

export const startFresh = (): TourState => ({ active: true, seen: [] })

export const restart = (): TourState => startFresh()

export const shouldShow = (state: TourState | null | undefined, tourKey: string): boolean =>
  state?.active === true && !state.seen.includes(tourKey)

export const markSeen = (state: TourState, tourKey: string): TourState =>
  state.seen.includes(tourKey) ? state : { ...state, seen: [...state.seen, tourKey] }

export const skipAll = (state: TourState | null | undefined): TourState => ({ seen: [], ...state, active: false })

/** Parses a stored value; anything that is not a valid state is treated as absent. */
export const parseTourState = (raw: string | null): TourState | null => {
  if (!raw) {
    return null
  }
  try {
    const value: unknown = JSON.parse(raw)
    if (typeof value !== 'object' || value === null) {
      return null
    }
    const { active, seen } = value as Record<string, unknown>
    if (typeof active !== 'boolean' || !Array.isArray(seen) || !seen.every(item => typeof item === 'string')) {
      return null
    }
    return { active, seen: [...seen] as string[] }
  }
  catch {
    return null
  }
}

/* ---------------------------------------------------------------- storage wrapper (browser only) */

export const readTourState = (userId: string): TourState | null => {
  try {
    return parseTourState(localStorage.getItem(tourStorageKey(userId)))
  }
  catch {
    return null
  }
}

export const writeTourState = (userId: string, state: TourState): void => {
  try {
    localStorage.setItem(tourStorageKey(userId), JSON.stringify(state))
  }
  catch {
    // storage is blocked or full: the tour simply will not be remembered
  }
}
