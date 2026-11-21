/**
 * Supplier marks of the cafe (D-35) without Nuxt: the calls of `docs/api/05-relationships.md` and the state
 * with an optimistic update. A mark is shown at once; the server's answer (the whole `SupplierMarks`)
 * replaces the state; a failed change puts the previous marks back and reports the error. Changes are
 * queued, so quick clicks reach the server in order.
 */
import type { Cell } from './cart-store'
import type { Requester } from './procurement-api'
import type { SupplierMark, SupplierMarks } from './api-types-relationships'

export const createSupplierMarksApi = (request: Requester, organizationId: () => string) => {
  const url = (supplierId?: string): string =>
    `/api/organizations/${organizationId()}/supplier-marks${supplierId ? `/${supplierId}` : ''}`
  return {
    get: (): Promise<SupplierMarks> => request<SupplierMarks>(url()),
    put: (supplierId: string, mark: SupplierMark): Promise<SupplierMarks> =>
      request<SupplierMarks>(url(supplierId), { method: 'PUT', body: { mark } }),
    remove: (supplierId: string): Promise<SupplierMarks> => request<SupplierMarks>(url(supplierId), { method: 'DELETE' }),
  }
}

export type SupplierMarksApi = ReturnType<typeof createSupplierMarksApi>

/** The mark of the supplier, `null` without one. */
export const markOf = (marks: SupplierMarks | null, supplierId: string): SupplierMark | null => {
  if (!marks) {
    return null
  }
  if (marks.mine.includes(supplierId)) {
    return 'MINE'
  }
  return marks.blocked.includes(supplierId) ? 'BLOCKED' : null
}

/** What the marks look like after setting (`mark`) or removing (`null`) one — the same rule as on the server: one mark per supplier. */
export const applyMark = (marks: SupplierMarks, supplierId: string, mark: SupplierMark | null): SupplierMarks => {
  const mine = marks.mine.filter(id => id !== supplierId)
  const blocked = marks.blocked.filter(id => id !== supplierId)
  if (mark === 'MINE') {
    mine.push(supplierId)
  }
  if (mark === 'BLOCKED') {
    blocked.push(supplierId)
  }
  return { mine, blocked }
}

export type SupplierMarksStoreDeps = {
  api: Pick<SupplierMarksApi, 'get' | 'put' | 'remove'>
  marks: Cell<SupplierMarks | null>
  onError: (error: unknown) => void
}

export const createSupplierMarksStore = (deps: SupplierMarksStoreDeps) => {
  const { api, marks, onError } = deps
  let tail: Promise<unknown> = Promise.resolve()
  let loading: Promise<void> | null = null

  const enqueue = (job: () => Promise<void>): Promise<void> => {
    const result = tail.then(job, job)
    tail = result.catch(() => undefined)
    return result
  }

  /** Reads the marks; a failure is reported and leaves them unknown (`null`), never «empty». */
  const load = (): Promise<void> => {
    if (!loading) {
      loading = enqueue(async () => {
        try {
          marks.set(await api.get())
        }
        catch (error) {
          onError(error)
        }
      }).finally(() => {
        loading = null
      })
    }
    return loading
  }

  /**
   * Returns `true` when the server accepted the change. The mark is shown at once (before the request is
   * queued); a refusal puts back only this supplier's previous mark, so changes queued behind it stay.
   */
  const change = (supplierId: string, mark: SupplierMark | null): Promise<boolean> => {
    const before = marks.get()
    if (!before) {
      onError(new Error('SUPPLIER_MARKS_NOT_LOADED'))
      return Promise.resolve(false)
    }
    const previous = markOf(before, supplierId)
    marks.set(applyMark(before, supplierId, mark))
    let ok = false
    return enqueue(async () => {
      try {
        marks.set(mark ? await api.put(supplierId, mark) : await api.remove(supplierId))
        ok = true
      }
      catch (error) {
        const now = marks.get()
        if (now) {
          marks.set(applyMark(now, supplierId, previous))
        }
        onError(error)
      }
    }).then(() => ok)
  }

  return {
    load,
    mark: (supplierId: string, mark: SupplierMark): Promise<boolean> => change(supplierId, mark),
    clear: (supplierId: string): Promise<boolean> => change(supplierId, null),
  }
}
