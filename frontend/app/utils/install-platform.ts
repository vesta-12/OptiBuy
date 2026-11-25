/** Pure helpers for the install banner (D-41). No Vue, no DOM: unit-testable. */

export const DISMISS_KEY = 'optibuy-install-dismissed'
/** Temporary value per D-41: how long «Не сейчас» hides the banner. */
export const DISMISS_DAYS = 14

const DAY_MS = 24 * 60 * 60 * 1000

/** iPhone/iPod/iPad, including iPadOS 13+ which reports a desktop Mac UA but has touch points. */
export const isIos = (userAgent: string, maxTouchPoints: number, platform: string): boolean =>
  /iPhone|iPad|iPod/.test(userAgent) || (platform === 'MacIntel' && maxTouchPoints > 1)

/** Opened from the home screen: `display-mode: standalone` (Chromium) or `navigator.standalone` (iOS Safari). */
export const isStandalone = (matchStandalone: boolean, navigatorStandalone: boolean | undefined): boolean =>
  matchStandalone || navigatorStandalone === true

/** The stored value is the ms timestamp of the dismissal; anything unreadable counts as "not dismissed". */
export const isDismissed = (storedValue: string | null, now: number): boolean => {
  if (!storedValue) {
    return false
  }
  const dismissedAt = Number(storedValue)
  if (!Number.isFinite(dismissedAt) || dismissedAt <= 0) {
    return false
  }
  const age = now - dismissedAt
  return age >= 0 && age < DISMISS_DAYS * DAY_MS
}

export const dismissValue = (now: number): string => String(now)
