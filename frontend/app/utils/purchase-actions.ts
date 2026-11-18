/**
 * Changes of one supplier request (docs/api/04-procurement.md): the request text, the user's marks.
 * Every change carries the `version` the client saw. The two expected refusals are not errors for the user:
 * - `409 CONCURRENT_MODIFICATION`: somebody changed the request in the meantime — reload, tell the user;
 * - `409 INVALID_TRANSITION`: the status moved on (e.g. a second tab) — reload, tell the user.
 * The edit is never retried silently. Any other failure is thrown to the caller.
 */
import { isApiError } from './api-client'
import type { MarkType, SubOrder, TermsChange } from './api-types-purchases'
import type { PurchasesApi } from './purchases-api'
import { allowedMarks } from './purchase-model'

export type ActionResult
  = | { ok: true, subOrder: SubOrder }
    | { ok: false, reason: 'conflict' | 'invalid_transition' }

export type ActionDeps = {
  api: Pick<PurchasesApi, 'putRequestText' | 'resetRequestText' | 'mark'>
  purchaseId: string | (() => string)
  /** Re-reads the purchase from the server after a refusal. */
  reload: () => Promise<void>
}

export const guarded = async (call: () => Promise<SubOrder>, reload: () => Promise<void>): Promise<ActionResult> => {
  try {
    return { ok: true, subOrder: await call() }
  }
  catch (error) {
    if (isApiError(error) && error.code === 'CONCURRENT_MODIFICATION') {
      await reload()
      return { ok: false, reason: 'conflict' }
    }
    if (isApiError(error) && error.code === 'INVALID_TRANSITION') {
      await reload()
      return { ok: false, reason: 'invalid_transition' }
    }
    throw error
  }
}

export const createSubOrderActions = ({ api, purchaseId, reload }: ActionDeps) => {
  const id = (): string => (typeof purchaseId === 'function' ? purchaseId() : purchaseId)
  return {
    editText: (sub: SubOrder, text: string): Promise<ActionResult> =>
      guarded(() => api.putRequestText(id(), sub.id, text, sub.version), reload),

    resetText: (sub: SubOrder): Promise<ActionResult> =>
      guarded(() => api.resetRequestText(id(), sub.id), reload),

    /** Only a mark the transitions table allows is sent; the server checks it again. */
    mark: (sub: SubOrder, type: MarkType, extra: { comment?: string, newTerms?: TermsChange } = {}): Promise<ActionResult> => {
      if (!allowedMarks(sub.status).includes(type)) {
        return reload().then((): ActionResult => ({ ok: false, reason: 'invalid_transition' }))
      }
      const comment = extra.comment?.trim()
      return guarded(() => api.mark(id(), sub.id, {
        type,
        version: sub.version,
        ...(comment ? { comment } : {}),
        ...(type === 'CHANGED' && extra.newTerms ? { newTerms: extra.newTerms } : {}),
      }), reload)
    },
  }
}

export type SubOrderActions = ReturnType<typeof createSubOrderActions>
