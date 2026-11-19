import { describe, expect, it } from 'vitest'
import {
  markSeen,
  restart,
  saveTourState,
  shouldShow,
  skipAll,
  startFresh,
} from '~/utils/tour-state'

describe('tour state', () => {
  it('starts fresh: active and nothing seen', () => {
    expect(startFresh()).toEqual({ active: true, seen: [] })
    expect(restart()).toEqual({ active: true, seen: [] })
  })

  it('shows a tour only for an active state that has not seen it', () => {
    expect(shouldShow(startFresh(), 'catalog')).toBe(true)
    expect(shouldShow({ active: true, seen: ['catalog'] }, 'catalog')).toBe(false)
    expect(shouldShow({ active: true, seen: ['catalog'] }, 'cart')).toBe(true)
    expect(shouldShow({ active: false, seen: [] }, 'catalog')).toBe(false)
  })

  it('does not bother users without a state (existing users)', () => {
    expect(shouldShow(null, 'catalog')).toBe(false)
    expect(shouldShow(undefined, 'catalog')).toBe(false)
  })

  it('marks a tour seen without mutating the old state or duplicating it', () => {
    const state = startFresh()
    const next = markSeen(state, 'catalog')
    expect(next.seen).toEqual(['catalog'])
    expect(state.seen).toEqual([])
    expect(markSeen(next, 'catalog').seen).toEqual(['catalog'])
  })

  it('skips all tours for good and keeps what was seen', () => {
    expect(skipAll({ active: true, seen: ['catalog'] })).toEqual({ active: false, seen: ['catalog'] })
    expect(skipAll(null)).toEqual({ active: false, seen: [] })
    expect(shouldShow(skipAll(startFresh()), 'cart')).toBe(false)
  })
})

describe('saveTourState', () => {
  it('applies the state at once and sends the whole state to the server', async () => {
    const calls: string[] = []
    const next = { active: true, seen: ['cart'] }
    await saveTourState(next, {
      apply: () => calls.push('apply'),
      put: async (state) => {
        calls.push(`put:${JSON.stringify(state)}`)
      },
    })
    expect(calls).toEqual(['apply', 'put:{"active":true,"seen":["cart"]}'])
  })

  it('keeps the local value and does not throw when the request fails', async () => {
    let local = startFresh()
    const next = markSeen(local, 'catalog')
    await expect(saveTourState(next, {
      apply: (state) => {
        local = state
      },
      put: () => Promise.reject(new Error('offline')),
    })).resolves.toBeUndefined()
    expect(local).toEqual({ active: true, seen: ['catalog'] })
  })
})
