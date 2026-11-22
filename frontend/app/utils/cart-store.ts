/**
 * Logic of the shared branch cart (D-33) without Nuxt, so the optimistic update, the debounce and the
 * rollback are unit-tested. The screens show `quantityOf(offerId)`: the quantity the user just set
 * (pending) or the one the server has. A change is sent after a short pause (several clicks on «+»
 * make one request); the answer is the whole `Cart` and replaces the state. A failed change rolls the
 * quantity back to what the server has and reports the error — nothing is retried silently.
 */
import type { Cart } from './api-types-procurement'
import type { ProcurementApi } from './procurement-api'
import { quantityToApi } from './quantity'

export type Cell<T> = { get: () => T, set: (value: T) => void }

export type CartStoreDeps = {
  api: Pick<ProcurementApi, 'getCart' | 'setLine' | 'removeLine' | 'clearCart' | 'setPickup'>
  cart: Cell<Cart | null>
  /** offerId → quantity the user set that the server has not confirmed yet (0 = removal). */
  pending: Cell<Record<string, number>>
  debounceMs?: number
  schedule?: (callback: () => void, ms: number) => unknown
  cancel?: (handle: unknown) => void
  /** `key` is the offer id of a line change, the supplier id of a pickup change, `null` for the whole cart. */
  onError: (error: unknown, key: string | null) => void
}

export const serverQuantity = (cart: Cart | null, offerId: string): number => {
  const line = cart?.lines.find(item => item.offerId === offerId)
  return line ? Number(line.quantity) : 0
}

export const createCartStore = (deps: CartStoreDeps) => {
  const { api, cart, pending, onError } = deps
  const debounceMs = deps.debounceMs ?? 400
  const schedule = deps.schedule ?? ((callback, ms) => setTimeout(callback, ms))
  const cancel = deps.cancel ?? (handle => clearTimeout(handle as ReturnType<typeof setTimeout>))
  const timers = new Map<string, unknown>()
  let tail: Promise<unknown> = Promise.resolve()

  const enqueue = (job: () => Promise<void>): Promise<void> => {
    const result = tail.then(job, job)
    tail = result.catch(() => undefined)
    return result
  }

  const quantityOf = (offerId: string): number => {
    const overlay = pending.get()[offerId]
    return overlay === undefined ? serverQuantity(cart.get(), offerId) : overlay
  }

  const setPending = (offerId: string, value: number | null): void => {
    const rest = Object.fromEntries(Object.entries(pending.get()).filter(([key]) => key !== offerId))
    pending.set(value === null ? rest : { ...rest, [offerId]: value })
  }

  const send = (branchId: string, offerId: string, quantity: number): Promise<void> =>
    enqueue(async () => {
      try {
        const next = quantity > 0
          ? await api.setLine(branchId, offerId, quantityToApi(quantity))
          : await api.removeLine(branchId, offerId)
        cart.set(next)
        // A newer value typed meanwhile stays on screen; only the confirmed one is dropped.
        if (pending.get()[offerId] === quantity) {
          setPending(offerId, null)
        }
      }
      catch (error) {
        if (pending.get()[offerId] === quantity) {
          setPending(offerId, null)
        }
        onError(error, offerId)
      }
    })

  /** Shows `quantity` at once and sends it after a pause (`immediate` skips the pause, e.g. a removal). */
  const setQuantity = (branchId: string, offerId: string, quantity: number, immediate = false): Promise<void> => {
    setPending(offerId, quantity)
    const old = timers.get(offerId)
    if (old !== undefined) {
      cancel(old)
      timers.delete(offerId)
    }
    if (immediate) {
      return send(branchId, offerId, quantity)
    }
    return new Promise<void>((resolve) => {
      timers.set(offerId, schedule(() => {
        timers.delete(offerId)
        void send(branchId, offerId, quantity).then(resolve)
      }, debounceMs))
    })
  }

  const remove = (branchId: string, offerId: string): Promise<void> => setQuantity(branchId, offerId, 0, true)

  const load = async (branchId: string): Promise<void> => {
    await enqueue(async () => {
      try {
        cart.set(await api.getCart(branchId))
      }
      catch (error) {
        onError(error, null)
      }
    })
  }

  const clear = async (branchId: string): Promise<boolean> => {
    timers.forEach(handle => cancel(handle))
    timers.clear()
    let ok = false
    await enqueue(async () => {
      try {
        cart.set(await api.clearCart(branchId))
        pending.set({})
        ok = true
      }
      catch (error) {
        onError(error, null)
      }
    })
    return ok
  }

  /**
   * «Только этот товар» (D-35): the flag is shown at once and sent with the current quantity; a failure
   * puts the previous value back and reports the error.
   */
  const setLocked = (branchId: string, offerId: string, locked: boolean): Promise<void> => {
    const before = cart.get()
    const current = before?.lines.find(item => item.offerId === offerId)
    if (!before || !current || current.locked === locked) {
      return Promise.resolve()
    }
    const patch = (value: boolean): void => {
      const now = cart.get()
      if (now) {
        cart.set({ ...now, lines: now.lines.map(item => (item.offerId === offerId ? { ...item, locked: value } : item)) })
      }
    }
    patch(locked)
    return enqueue(async () => {
      try {
        const quantity = pending.get()[offerId] ?? Number(current.quantity)
        cart.set(await api.setLine(branchId, offerId, quantityToApi(quantity), locked))
      }
      catch (error) {
        patch(current.locked)
        onError(error, offerId)
      }
    })
  }

  /**
   * «Самовывоз» (D-38): the switch is shown at once (the delivery of the group reads as pickup, or as
   * «уточняется» when switched off — the real cost comes with the server's answer); the answer is the whole
   * cart. A failure puts the group back as it was and reports the error (`PICKUP_NOT_AVAILABLE` too).
   */
  const setPickup = (branchId: string, supplierId: string, pickup: boolean): Promise<void> => {
    const group = cart.get()?.groups.find(item => item.supplier.id === supplierId)
    if (!group || group.pickup === pickup) {
      return Promise.resolve()
    }
    const before = { pickup: group.pickup, delivery: group.delivery }
    const patch = (value: Pick<typeof group, 'pickup' | 'delivery'>): void => {
      const now = cart.get()
      if (now) {
        cart.set({ ...now, groups: now.groups.map(item => (item.supplier.id === supplierId ? { ...item, ...value } : item)) })
      }
    }
    patch({ pickup, delivery: pickup ? { kind: 'PICKUP' } : { kind: 'UNKNOWN', reason: 'ZONE_UNKNOWN' } })
    return enqueue(async () => {
      try {
        cart.set(await api.setPickup(branchId, supplierId, pickup))
      }
      catch (error) {
        patch(before)
        onError(error, supplierId)
      }
    })
  }

  /** Waits until every queued request has been answered (checkout must see the final cart). */
  const settle = async (): Promise<void> => {
    await tail
  }

  /** Sends the quantities that are still waiting for their pause now. */
  const flush = async (branchId: string): Promise<void> => {
    const waiting = [...timers.keys()]
    waiting.forEach((offerId) => {
      cancel(timers.get(offerId))
      timers.delete(offerId)
      void send(branchId, offerId, pending.get()[offerId] ?? 0)
    })
    await settle()
  }

  return { quantityOf, setQuantity, setLocked, setPickup, remove, load, clear, settle, flush }
}
