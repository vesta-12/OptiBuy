// @vitest-environment happy-dom
import { beforeEach, describe, expect, it } from 'vitest'
import {
  markSeen,
  parseTourState,
  readTourState,
  restart,
  shouldShow,
  skipAll,
  startFresh,
  tourStorageKey,
  writeTourState,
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

  it('builds a per-user storage key', () => {
    expect(tourStorageKey('u-1')).toBe('optibuy-tour:v1:u-1')
  })
})

describe('parseTourState', () => {
  it('treats absent and invalid values as absent', () => {
    expect(parseTourState(null)).toBeNull()
    expect(parseTourState('')).toBeNull()
    expect(parseTourState('{not json')).toBeNull()
    expect(parseTourState('42')).toBeNull()
    expect(parseTourState('null')).toBeNull()
    expect(parseTourState('{"active":"yes","seen":[]}')).toBeNull()
    expect(parseTourState('{"active":true,"seen":[1]}')).toBeNull()
    expect(parseTourState('{"active":true}')).toBeNull()
  })

  it('reads a valid state', () => {
    expect(parseTourState('{"active":true,"seen":["catalog"]}')).toEqual({ active: true, seen: ['catalog'] })
  })
})

describe('tour state storage', () => {
  beforeEach(() => localStorage.clear())

  it('round-trips through localStorage', () => {
    expect(readTourState('u-1')).toBeNull()
    writeTourState('u-1', { active: true, seen: ['cart'] })
    expect(readTourState('u-1')).toEqual({ active: true, seen: ['cart'] })
    expect(readTourState('u-2')).toBeNull()
  })

  it('ignores corrupt storage content', () => {
    localStorage.setItem(tourStorageKey('u-1'), '{oops')
    expect(readTourState('u-1')).toBeNull()
  })

  it('never throws when storage is blocked', () => {
    const original = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
    Object.defineProperty(globalThis, 'localStorage', {
      configurable: true,
      get: () => {
        throw new Error('blocked')
      },
    })
    try {
      expect(readTourState('u-1')).toBeNull()
      expect(() => writeTourState('u-1', startFresh())).not.toThrow()
    }
    finally {
      if (original) {
        Object.defineProperty(globalThis, 'localStorage', original)
      }
    }
  })
})
