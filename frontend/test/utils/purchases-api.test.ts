import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '../../app/utils/api-client'
import type { Cart } from '../../app/utils/api-types-procurement'
import type { Purchase, SubOrder } from '../../app/utils/api-types-purchases'
import { createSubOrderActions } from '../../app/utils/purchase-actions'
import { createPurchasesApi } from '../../app/utils/purchases-api'
import purchasesList from '../../../docs/api/fixtures/procurement/purchases-list.json'
import purchaseMixed from '../../../docs/api/fixtures/procurement/purchase-mixed-statuses.json'
import purchaseAwaiting from '../../../docs/api/fixtures/procurement/purchase-awaiting-confirmation.json'
import markSent from '../../../docs/api/fixtures/procurement/mark-sent.json'
import markChanged from '../../../docs/api/fixtures/procurement/mark-changed.json'
import requestTextEdit from '../../../docs/api/fixtures/procurement/request-text-edit.json'
import requestTextReset from '../../../docs/api/fixtures/procurement/request-text-reset.json'
import purchaseRepeat from '../../../docs/api/fixtures/procurement/purchase-repeat.json'
import purchaseRevise from '../../../docs/api/fixtures/procurement/purchase-revise.json'
import invalidTransition from '../../../docs/api/fixtures/procurement/error-invalid-transition.json'
import concurrent from '../../../docs/api/fixtures/procurement/error-concurrent-modification-sub-order.json'
import openItemRequest from '../../../docs/api/fixtures/procurement/open-item-request.json'

const ORG = 'org-1'

const problem = (fixture: { body: { status: number, code: string } }) =>
  new ApiError({ status: fixture.body.status, code: fixture.body.code, message: fixture.body.code, problem: null, requestId: 'req-1' })

type Call = [string, { method?: string, body?: Record<string, unknown>, query?: unknown }?]

describe('purchases api: URLs and bodies', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createPurchasesApi(request as never, () => ORG) }
  }

  it('lists purchases with a repeated status, the filters and the default sort', async () => {
    const { request, api } = setup()
    await api.list({ branchId: 'b1', supplierId: 's1', status: ['AWAITING_CONFIRMATION', 'CHANGED_BY_USER'], from: '2026-11-01', to: '2026-11-30', size: 12 })
    expect(request).toHaveBeenCalledWith(
      `/api/organizations/${ORG}/purchases?branchId=b1&supplierId=s1&status=AWAITING_CONFIRMATION&status=CHANGED_BY_USER&from=2026-11-01&to=2026-11-30&page=0&size=12&sort=createdAt%2Cdesc`,
    )
  })

  it('reads one purchase', async () => {
    const { request, api } = setup()
    await api.get('p1')
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/purchases/p1`)
  })

  it('edits the request text with the version of the request and resets it without a body', async () => {
    const { request, api } = setup()
    await api.putRequestText('p1', 's1', 'Новый текст', 4)
    await api.resetRequestText('p1', 's1')
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`/api/organizations/${ORG}/purchases/p1/sub-orders/s1/request-text`, { method: 'PUT', body: { text: 'Новый текст', version: 4 } }])
    expect(calls[1]).toEqual([`/api/organizations/${ORG}/purchases/p1/sub-orders/s1/request-text/reset`, { method: 'POST' }])
  })

  it('sends a mark with its version', async () => {
    const { request, api } = setup()
    await api.mark('p1', 's1', { type: 'SENT', version: 2 })
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/purchases/p1/sub-orders/s1/marks`, { method: 'POST', body: { type: 'SENT', version: 2 } })
  })

  it('repeats a purchase with an optional branch and revises it without a body', async () => {
    const { request, api } = setup()
    await api.repeat('p1')
    await api.repeat('p1', 'b2')
    await api.revise('p1')
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`/api/organizations/${ORG}/purchases/p1/repeat`, { method: 'POST', body: {} }])
    expect(calls[1]).toEqual([`/api/organizations/${ORG}/purchases/p1/repeat`, { method: 'POST', body: { branchId: 'b2' } }])
    expect(calls[2]).toEqual([`/api/organizations/${ORG}/purchases/p1/revise`, { method: 'POST' }])
  })

  it('reads the request text of an open item for one supplier', async () => {
    const { request, api } = setup()
    await api.openItemRequest('c1', 'i1', 's1')
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/carts/c1/items/i1/request-text`, { query: { supplierId: 's1' } })
  })

  it('returns the fixtures as typed answers', async () => {
    const answers = new Map<string, unknown>([
      ['list', purchasesList.body],
      ['repeat', purchaseRepeat.body],
      ['revise', purchaseRevise.body],
    ])
    const request = vi.fn(async (url: string) => (url.includes('/repeat') ? answers.get('repeat') : url.includes('/revise') ? answers.get('revise') : answers.get('list')))
    const api = createPurchasesApi(request as never, () => ORG)
    const page = await api.list()
    expect(page.items[0]!.total).not.toBeUndefined()
    const cart = await api.repeat('p1') as Cart
    expect(cart.status).toBe('DRAFT')
    expect(cart.repeatedFromPurchaseId).toBeTruthy()
    expect(cart.constraints.desiredDeliveryDate).toBeNull()
    expect(((await api.revise('p1')) as Cart).status).toBe('DRAFT')
    expect(openItemRequest.body.requestText).toBeTruthy()
  })
})

describe('sub-order actions: versions and refusals', () => {
  const sub = purchaseAwaiting.body.subOrders[0] as unknown as SubOrder
  const prepared = { ...sub, status: 'PREPARED', version: 1 } as SubOrder

  const setup = (mark = vi.fn(async () => markSent.body as unknown as SubOrder)) => {
    const reload = vi.fn(async () => undefined)
    const api = {
      putRequestText: vi.fn(async () => requestTextEdit.body as unknown as SubOrder),
      resetRequestText: vi.fn(async () => requestTextReset.body as unknown as SubOrder),
      mark,
    }
    return { api, reload, actions: createSubOrderActions({ api, purchaseId: 'p1', reload }) }
  }

  it('edits the text with the version the client saw', async () => {
    const { api, actions } = setup()
    const result = await actions.editText(sub, 'Текст')
    expect(api.putRequestText).toHaveBeenCalledWith('p1', sub.id, 'Текст', sub.version)
    expect(result).toMatchObject({ ok: true })
  })

  it('sends an allowed mark with the version and a trimmed comment', async () => {
    const { api, actions } = setup()
    await actions.mark(prepared, 'SENT', { comment: '  отправил в WhatsApp  ' })
    expect(api.mark).toHaveBeenCalledWith('p1', sub.id, { type: 'SENT', version: 1, comment: 'отправил в WhatsApp' })
  })

  it('does not send a mark the transitions table forbids: it re-reads the purchase instead', async () => {
    const { api, reload, actions } = setup()
    const result = await actions.mark(prepared, 'CONFIRMED')
    expect(api.mark).not.toHaveBeenCalled()
    expect(reload).toHaveBeenCalledTimes(1)
    expect(result).toEqual({ ok: false, reason: 'invalid_transition' })
  })

  it('sends newTerms only with CHANGED', async () => {
    const { api, actions } = setup()
    const waiting = { ...sub, status: 'AWAITING_CONFIRMATION' } as SubOrder
    const newTerms = { lines: [], delivery: { kind: 'FREE' as const } }
    await actions.mark(waiting, 'CHANGED', { newTerms })
    await actions.mark(waiting, 'CONFIRMED', { newTerms })
    const calls = api.mark.mock.calls as unknown as Array<[string, string, Record<string, unknown>]>
    expect(calls[0]![2]).toMatchObject({ type: 'CHANGED', newTerms })
    expect(calls[1]![2]).not.toHaveProperty('newTerms')
  })

  it('maps 409 INVALID_TRANSITION to a re-read and a message, not to an exception', async () => {
    const { reload, actions } = setup(vi.fn(async () => {
      throw problem(invalidTransition)
    }))
    const result = await actions.mark({ ...sub, status: 'AWAITING_CONFIRMATION' } as SubOrder, 'CONFIRMED')
    expect(result).toEqual({ ok: false, reason: 'invalid_transition' })
    expect(reload).toHaveBeenCalledTimes(1)
  })

  it('maps 409 CONCURRENT_MODIFICATION to a re-read and does not retry the edit silently', async () => {
    const mark = vi.fn(async () => {
      throw problem(concurrent)
    })
    const { reload, actions } = setup(mark)
    const result = await actions.mark(prepared, 'SENT')
    expect(result).toEqual({ ok: false, reason: 'conflict' })
    expect(reload).toHaveBeenCalledTimes(1)
    expect(mark).toHaveBeenCalledTimes(1)
  })

  it('lets any other failure through to the caller', async () => {
    const { actions } = setup(vi.fn(async () => {
      throw new ApiError({ status: 500, code: 'INTERNAL', message: 'x', problem: null, requestId: null })
    }))
    await expect(actions.mark(prepared, 'SENT')).rejects.toMatchObject({ status: 500 })
  })

  it('reads the purchase id lazily when given a function', async () => {
    const api = { putRequestText: vi.fn(async () => sub), resetRequestText: vi.fn(async () => sub), mark: vi.fn(async () => sub) }
    let id = 'p1'
    const actions = createSubOrderActions({ api, purchaseId: () => id, reload: async () => undefined })
    id = 'p2'
    await actions.resetText(sub)
    expect(api.resetRequestText).toHaveBeenCalledWith('p2', sub.id)
  })

  it('has the fixtures it relies on', () => {
    const mixed = purchaseMixed.body as unknown as Purchase
    expect(mixed.subOrders.length).toBeGreaterThan(1)
    expect((markChanged.body as unknown as SubOrder).termsChanged).toBe(true)
  })
})
