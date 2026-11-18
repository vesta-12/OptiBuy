import { describe, expect, it, vi } from 'vitest'
import type { PriceImport, SupplierDeliveryTerms, SupplierOffer, SupplierProfile } from '../../app/utils/api-types-supplier'
import { createAdminImportApi, createSupplierApi, rowsQuery, supplierOffersQuery } from '../../app/utils/supplier-api'
import { createAttemptKey } from '../../app/utils/session'
import offersList from '../../../docs/api/fixtures/supplier/offers-list.json'
import offersPublish from '../../../docs/api/fixtures/supplier/offers-publish.json'
import profileUnpublished from '../../../docs/api/fixtures/supplier/profile-unpublished.json'
import deliveryGet from '../../../docs/api/fixtures/supplier/delivery-terms-get.json'
import importCreate from '../../../docs/api/fixtures/supplier/price-import-create.json'
import importRows from '../../../docs/api/fixtures/supplier/price-import-rows.json'

const ORG = 'org-1'
const SUPPLIER = 'sup-1'

describe('supplier api: URLs and bodies', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createSupplierApi(request as never, () => ORG) }
  }
  type Call = [string, { method?: string, body?: Record<string, unknown> }?]

  it('reads and patches the profile with the version the user saw', async () => {
    const { request, api } = setup()
    await api.getProfile()
    await api.patchProfile({ categoryIds: ['c1'] }, 4)
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]![0]).toBe(`/api/organizations/${ORG}/supplier/profile`)
    expect(calls[1]![1]).toMatchObject({ method: 'PATCH', body: { categoryIds: ['c1'], version: 4 } })
  })

  it('builds the offers query from server-side filters and drops empty ones', () => {
    expect(supplierOffersQuery({ q: '  молоко ', status: 'DRAFT', needsUpdate: true, unmatched: false, page: 2, size: 20, sort: 'title' }))
      .toBe('?q=%D0%BC%D0%BE%D0%BB%D0%BE%D0%BA%D0%BE&status=DRAFT&needsUpdate=true&page=2&size=20&sort=title')
    expect(supplierOffersQuery({})).toBe('?page=0&size=20')
  })

  it('publishes, archives and confirms by ids; the offer PATCH carries the version', async () => {
    const { request, api } = setup()
    await api.publishOffers(['a', 'b'])
    await api.archiveOffers(['a'])
    await api.confirmActuality(['a'], { availability: 'CONFIRMED', priceValidUntil: '2026-12-01' })
    await api.patchOffer('a', { title: 'X' }, 3)
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`/api/organizations/${ORG}/supplier/offers/publish`, { method: 'POST', body: { offerIds: ['a', 'b'] } }])
    expect(calls[1]![1]).toMatchObject({ body: { offerIds: ['a'] } })
    expect(calls[2]![1]).toMatchObject({ body: { offerIds: ['a'], availability: 'CONFIRMED', priceValidUntil: '2026-12-01' } })
    expect(calls[3]![1]).toMatchObject({ method: 'PATCH', body: { title: 'X', version: 3 } })
  })

  it('replaces the delivery terms with PUT and the version', async () => {
    const { request, api } = setup()
    await api.putDeliveryTerms({ zones: [], minimumOrder: { kind: 'UNKNOWN' }, notes: null }, 2)
    expect((request.mock.calls as unknown as Call[])[0]![1]).toMatchObject({ method: 'PUT', body: { zones: [], version: 2 } })
  })

  it('types the fixtures the way the screens read them', () => {
    const profile = profileUnpublished.body as unknown as SupplierProfile
    expect(profile.publishedAt).toBeNull()
    const offers = offersList.body.items as unknown as SupplierOffer[]
    expect(offers.some(offer => offer.price.amount === null)).toBe(true)
    expect(offersPublish.body.rejected[0]!.code).toBe('CATEGORY_REQUIRED')
    const terms = deliveryGet.body as unknown as SupplierDeliveryTerms
    expect(terms.zones.map(zone => zone.cost.kind)).toContain('BY_AGREEMENT')
  })
})

describe('operator price import api', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createAdminImportApi(request as never, () => SUPPLIER) }
  }
  type Call = [string, { method?: string, body?: unknown, idempotencyKey?: string }?]
  const base = `/api/admin/suppliers/${SUPPLIER}/price-imports`

  it('uploads the file as multipart under the `file` part', async () => {
    const { request, api } = setup()
    const file = new File(['a;b'], 'price.csv', { type: 'text/csv' })
    await api.upload(file)
    const [url, options] = (request.mock.calls as unknown as Call[])[0]!
    expect(url).toBe(base)
    expect(options!.method).toBe('POST')
    expect(options!.body).toBeInstanceOf(FormData)
    expect((options!.body as FormData).get('file')).toBeInstanceOf(File)
  })

  it('repeats `status` in the rows query', () => {
    expect(rowsQuery({ status: ['WARNING', 'ERROR'], issue: 'PRICE_MISSING', page: 1, size: 25 }))
      .toBe('?status=WARNING&status=ERROR&issue=PRICE_MISSING&page=1&size=25')
  })

  it('puts the mapping with the version and optional sheet and header row', async () => {
    const { request, api } = setup()
    await api.putMapping('i1', { title: 0, price: 3, pricePer: { fixed: 'PACK' } }, 1, 'Прайс', 1)
    expect((request.mock.calls as unknown as Call[])[0]).toEqual([`${base}/i1/mapping`, {
      method: 'PUT',
      body: { sheet: 'Прайс', headerRow: 1, mapping: { title: 0, price: 3, pricePer: { fixed: 'PACK' } }, version: 1 },
    }])
  })

  it('patches a row with its version and runs bulk operations', async () => {
    const { request, api } = setup()
    await api.patchRow('i1', 'r1', { acknowledged: true }, 0)
    await api.bulk('i1', ['r1', 'r2'], 'EXCLUDE')
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`${base}/i1/rows/r1`, { method: 'PATCH', body: { acknowledged: true, version: 0 } }])
    expect(calls[1]).toEqual([`${base}/i1/rows/bulk`, { method: 'POST', body: { rowIds: ['r1', 'r2'], operation: 'EXCLUDE' } }])
  })

  it('publishes with the Idempotency-Key it was given and a new key per attempt otherwise', async () => {
    const { request, api } = setup()
    await api.publish('i1', 4, 'key-1')
    await api.publish('i1', 4)
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]![1]).toMatchObject({ method: 'POST', body: { version: 4 }, idempotencyKey: 'key-1' })
    expect(typeof calls[1]![1]!.idempotencyKey).toBe('string')
  })

  it('the attempt key stays for the same import version and changes with it', () => {
    let n = 0
    const attempt = createAttemptKey(() => `k${++n}`)
    expect(attempt.keyFor({ id: 'i1', version: 4 })).toBe('k1')
    expect(attempt.keyFor({ id: 'i1', version: 4 })).toBe('k1')
    expect(attempt.keyFor({ id: 'i1', version: 5 })).toBe('k2')
    attempt.done()
    expect(attempt.keyFor({ id: 'i1', version: 5 })).toBe('k3')
  })

  it('cancels with DELETE', async () => {
    const { request, api } = setup()
    await api.cancel('i1')
    expect((request.mock.calls as unknown as Call[])[0]).toEqual([`${base}/i1`, { method: 'DELETE' }])
  })

  it('types the import fixtures: the upload answer already holds the parse state', () => {
    expect((importCreate.body as unknown as PriceImport).status).toBe('PARSING')
    expect(importRows.body.items.map(row => row.status)).toContain('WARNING')
  })
})
