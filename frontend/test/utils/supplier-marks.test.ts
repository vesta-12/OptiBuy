import { describe, expect, it, vi } from 'vitest'
import type { SupplierMarks } from '../../app/utils/api-types-relationships'
import { applyMark, createSupplierMarksApi, createSupplierMarksStore, markOf } from '../../app/utils/supplier-marks'

const ORG = 'org-1'

describe('supplier marks: pure rules', () => {
  const marks: SupplierMarks = { mine: ['a'], blocked: ['b'] }

  it('reads the mark of a supplier, none for an unknown one or unloaded marks', () => {
    expect(markOf(marks, 'a')).toBe('MINE')
    expect(markOf(marks, 'b')).toBe('BLOCKED')
    expect(markOf(marks, 'c')).toBeNull()
    expect(markOf(null, 'a')).toBeNull()
  })

  it('keeps one mark per supplier: a new one replaces the old one', () => {
    expect(applyMark(marks, 'a', 'BLOCKED')).toEqual({ mine: [], blocked: ['b', 'a'] })
    expect(applyMark(marks, 'b', 'MINE')).toEqual({ mine: ['a', 'b'], blocked: [] })
    expect(applyMark(marks, 'a', null)).toEqual({ mine: [], blocked: ['b'] })
    expect(marks).toEqual({ mine: ['a'], blocked: ['b'] })
  })
})

describe('supplier marks api', () => {
  it('uses the three calls of the contract', async () => {
    const request = vi.fn(async () => ({ mine: [], blocked: [] }))
    const api = createSupplierMarksApi(request as never, () => ORG)
    await api.get()
    await api.put('s1', 'MINE')
    await api.remove('s1')
    expect(request.mock.calls).toEqual([
      [`/api/organizations/${ORG}/supplier-marks`],
      [`/api/organizations/${ORG}/supplier-marks/s1`, { method: 'PUT', body: { mark: 'MINE' } }],
      [`/api/organizations/${ORG}/supplier-marks/s1`, { method: 'DELETE' }],
    ])
  })
})

describe('supplier marks store: optimistic update', () => {
  const setup = (initial: SupplierMarks | null = { mine: [], blocked: [] }) => {
    let marks = initial
    const api = {
      get: vi.fn(async (): Promise<SupplierMarks> => ({ mine: ['a'], blocked: [] })),
      put: vi.fn(async (id: string, mark: 'MINE' | 'BLOCKED'): Promise<SupplierMarks> => (mark === 'MINE' ? { mine: [id], blocked: [] } : { mine: [], blocked: [id] })),
      remove: vi.fn(async (_id: string): Promise<SupplierMarks> => ({ mine: [], blocked: [] })),
    }
    const onError = vi.fn()
    const cell = {
      get: () => marks,
      set: (value: SupplierMarks | null) => {
        marks = value
      },
    }
    const store = createSupplierMarksStore({ api, marks: cell, onError })
    return { store, api, onError, state: () => marks }
  }

  it('loads once even when asked twice at the same time', async () => {
    const { store, api, state } = setup(null)
    await Promise.all([store.load(), store.load()])
    expect(api.get).toHaveBeenCalledTimes(1)
    expect(state()).toEqual({ mine: ['a'], blocked: [] })
  })

  it('leaves the marks unknown (not empty) when loading fails', async () => {
    const { store, api, onError, state } = setup(null)
    api.get.mockRejectedValueOnce(new Error('down'))
    await store.load()
    expect(state()).toBeNull()
    expect(onError).toHaveBeenCalled()
  })

  it('shows the mark at once and takes the answer of the server', async () => {
    const { store, api, state } = setup()
    const done = store.mark('s1', 'MINE')
    expect(state()).toEqual({ mine: ['s1'], blocked: [] })
    expect(await done).toBe(true)
    expect(api.put).toHaveBeenCalledWith('s1', 'MINE')
  })

  it('rolls back and reports the error when the server refuses', async () => {
    const { store, api, onError, state } = setup({ mine: ['s1'], blocked: [] })
    const failure = new Error('403')
    api.remove.mockRejectedValueOnce(failure)
    expect(await store.clear('s1')).toBe(false)
    expect(state()).toEqual({ mine: ['s1'], blocked: [] })
    expect(onError).toHaveBeenCalledWith(failure)
  })

  it('refuses to guess when the marks were never loaded', async () => {
    const { store, api, onError } = setup(null)
    expect(await store.mark('s1', 'MINE')).toBe(false)
    expect(api.put).not.toHaveBeenCalled()
    expect(onError).toHaveBeenCalled()
  })

  it('sends quick changes in order', async () => {
    const { store, api } = setup()
    void store.mark('s1', 'MINE')
    await store.mark('s1', 'BLOCKED')
    expect(api.put.mock.calls.map(call => call[1])).toEqual(['MINE', 'BLOCKED'])
  })
})
