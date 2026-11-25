import { describe, expect, it } from 'vitest'
import { ACTIVITY_KEY, areaForTemplate, createActiveClock, createActivityTracker } from '../../app/utils/activity-tracker'
import type { KeyValueStorage } from '../../app/utils/analytics-queue'

const memoryStorage = (): KeyValueStorage & { data: Map<string, string> } => {
  const data = new Map<string, string>()
  return {
    data,
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => {
      data.set(key, value)
    },
    removeItem: (key) => {
      data.delete(key)
    },
  }
}

describe('areaForTemplate', () => {
  it('maps procurement screens to areas and ignores the rest', () => {
    expect(areaForTemplate('/catalog')).toBe('CATALOG')
    expect(areaForTemplate('/catalog/[product-id]')).toBe('PRODUCT')
    expect(areaForTemplate('/catalog/find-supplier')).toBe('SOURCING')
    expect(areaForTemplate('/suppliers/[supplier-id]')).toBe('SUPPLIERS')
    expect(areaForTemplate('/cart')).toBe('CART')
    expect(areaForTemplate('/cart/checkout')).toBe('CHECKOUT')
    expect(areaForTemplate('/purchases/[purchase-id]')).toBe('PURCHASES')
    expect(areaForTemplate('/account')).toBeNull()
    expect(areaForTemplate('/')).toBeNull()
  })
})

describe('active clock', () => {
  it('counts visible time with a recent input and stops after 60 s of silence', () => {
    let t = 0
    const clock = createActiveClock(() => t)
    t = 30_000
    expect(clock.take()).toBe(30_000)
    t = 200_000
    // input was at 0: only up to 60 s after it counts, 30 s of that already taken
    expect(clock.take()).toBe(30_000)
    clock.input()
    t = 210_000
    expect(clock.take()).toBe(10_000)
  })

  it('a hidden tab does not count', () => {
    let t = 0
    const clock = createActiveClock(() => t)
    clock.setVisible(false)
    t = 40_000
    expect(clock.take()).toBe(0)
    clock.setVisible(true)
    t = 45_000
    expect(clock.take()).toBe(5_000)
  })
})

describe('activity tracker', () => {
  it('sums milliseconds per area and sends whole seconds clamped to 3600', () => {
    const storage = memoryStorage()
    const tracker = createActivityTracker(() => storage)
    tracker.add('CART', 1_500)
    tracker.add('CATALOG', 5_000_000)
    tracker.add(null, 9_000)
    const batch = tracker.peek()
    expect(batch.seconds).toEqual({ CART: 1, CATALOG: 3600 })
  })

  it('confirm keeps fractions and the clamped remainder for the next batch', () => {
    const storage = memoryStorage()
    const tracker = createActivityTracker(() => storage)
    tracker.add('CART', 1_500)
    tracker.add('CATALOG', 3_700_000)
    tracker.confirm(tracker.peek().covered)
    expect(JSON.parse(storage.data.get(ACTIVITY_KEY) ?? '{}')).toEqual({ CART: 500, CATALOG: 100_000 })
    expect(tracker.peek().seconds).toEqual({ CATALOG: 100 })
  })

  it('ignores garbage in storage and clears', () => {
    const storage = memoryStorage()
    storage.setItem(ACTIVITY_KEY, '{"CART":"x","NOPE":5,"CHECKOUT":2500}')
    const tracker = createActivityTracker(() => storage)
    expect(tracker.peek().seconds).toEqual({ CHECKOUT: 2 })
    tracker.clear()
    expect(storage.data.has(ACTIVITY_KEY)).toBe(false)
  })
})
