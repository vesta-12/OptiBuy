import { describe, expect, it } from 'vitest'
import { OPTOUT_KEY, type KeyValueStorage } from '../../app/utils/analytics-queue'
import { markRatingShown, ratingComment, shouldOfferRating } from '../../app/utils/analytics-rating'

const memoryStorage = (): KeyValueStorage => {
  const data = new Map<string, string>()
  return {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => {
      data.set(key, value)
    },
    removeItem: (key) => {
      data.delete(key)
    },
  }
}

const day = (n: number) => new Date(Date.UTC(2026, 10, n, 12))

describe('rating after checkout', () => {
  it('is offered once per purchase and not again within 14 days', () => {
    const storage = memoryStorage()
    expect(shouldOfferRating(storage, 'p1', day(1))).toBe(true)
    markRatingShown(storage, 'p1', day(1))
    expect(shouldOfferRating(storage, 'p1', day(30))).toBe(false)
    expect(shouldOfferRating(storage, 'p2', day(10))).toBe(false)
    expect(shouldOfferRating(storage, 'p2', day(16))).toBe(true)
  })

  it('is never offered when the person opted out of analytics or storage is missing', () => {
    const storage = memoryStorage()
    storage.setItem(OPTOUT_KEY, '1')
    expect(shouldOfferRating(storage, 'p1', day(1))).toBe(false)
    expect(shouldOfferRating(null, 'p1', day(1))).toBe(false)
  })

  it('the comment is trimmed, optional and cut at 1000 characters', () => {
    expect(ratingComment('   ')).toBeUndefined()
    expect(ratingComment('  долго грузится  ')).toBe('долго грузится')
    expect(ratingComment('я'.repeat(1200))).toHaveLength(1000)
  })
})
