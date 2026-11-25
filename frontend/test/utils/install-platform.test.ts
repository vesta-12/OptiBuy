import { describe, expect, it } from 'vitest'
import { DISMISS_DAYS, dismissValue, isDismissed, isIos, isStandalone } from '~/utils/install-platform'

const IPHONE_SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1'
const IPHONE_CHROME = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/123.0.6312.52 Mobile/15E148 Safari/604.1'
const MAC_UA = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15'
const ANDROID_CHROME = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36'

const DAY = 24 * 60 * 60 * 1000

describe('isIos', () => {
  it('detects iPhone Safari', () => {
    expect(isIos(IPHONE_SAFARI, 5, 'iPhone')).toBe(true)
  })

  it('detects iPhone Chrome (CriOS)', () => {
    expect(isIos(IPHONE_CHROME, 5, 'iPhone')).toBe(true)
  })

  it('detects iPadOS that reports a Mac UA but has touch points', () => {
    expect(isIos(MAC_UA, 5, 'MacIntel')).toBe(true)
  })

  it('does not take a desktop Mac without touch for iOS', () => {
    expect(isIos(MAC_UA, 0, 'MacIntel')).toBe(false)
  })

  it('does not take Android Chrome for iOS', () => {
    expect(isIos(ANDROID_CHROME, 5, 'Linux armv81')).toBe(false)
  })
})

describe('isStandalone', () => {
  it('is standalone by display-mode', () => {
    expect(isStandalone(true, undefined)).toBe(true)
  })

  it('is standalone by navigator.standalone (iOS)', () => {
    expect(isStandalone(false, true)).toBe(true)
  })

  it('is a normal tab otherwise', () => {
    expect(isStandalone(false, false)).toBe(false)
    expect(isStandalone(false, undefined)).toBe(false)
  })
})

describe('isDismissed', () => {
  const now = Date.UTC(2026, 10, 25)

  it('uses 14 days', () => {
    expect(DISMISS_DAYS).toBe(14)
  })

  it('is dismissed 13 days after', () => {
    expect(isDismissed(dismissValue(now - 13 * DAY), now)).toBe(true)
  })

  it('is not dismissed 15 days after', () => {
    expect(isDismissed(dismissValue(now - 15 * DAY), now)).toBe(false)
  })

  it('treats nothing and garbage as not dismissed', () => {
    expect(isDismissed(null, now)).toBe(false)
    expect(isDismissed('', now)).toBe(false)
    expect(isDismissed('not-a-number', now)).toBe(false)
    expect(isDismissed('-5', now)).toBe(false)
  })

  it('round-trips through dismissValue', () => {
    expect(isDismissed(dismissValue(now), now)).toBe(true)
  })
})
