import { describe, expect, it, vi } from 'vitest'
import {
  adminAccountsQuery, adminApplicationsQuery, brandsDiffer, createAdminApi, credentialsMessage, mergeProducts, adminOffersQuery,
  queryString, telHref, unitsDiffer, whatsappHref,
} from '../../app/utils/admin-api'
import { sameBrand } from '../../app/utils/product-name'
import { ALL, auditActionLabel, auditFieldsLabel, filterValue, triState } from '../../app/utils/admin-view'

type Call = [string, { method?: string, body?: unknown }?]
const setup = () => {
  const request = vi.fn(async () => ({}))
  return { request, api: createAdminApi(request as never), calls: () => request.mock.calls as unknown as Call[] }
}

describe('admin api: queries', () => {
  it('drops empty values but keeps false', () => {
    expect(queryString([['q', ''], ['blocked', false], ['kind', undefined], ['page', 0]])).toBe('?blocked=false&page=0')
    expect(adminAccountsQuery({ q: ' ann ', blocked: false, kind: 'CAFE' })).toBe('?q=ann&kind=CAFE&blocked=false&page=0&size=20')
  })
  it('builds the application and offer filters', () => {
    expect(adminApplicationsQuery({ status: 'NEW', clientType: 'SUPPLIER', size: 1 })).toBe('?status=NEW&clientType=SUPPLIER&page=0&size=1')
    expect(adminOffersQuery({ problem: 'PRICE_UNKNOWN', supplierId: 's1' })).toBe('?supplierId=s1&problem=PRICE_UNKNOWN&page=0&size=20')
  })
  it('maps the «all» option and the yes/no filter', () => {
    expect(filterValue(ALL)).toBeUndefined()
    expect(filterValue('NEW')).toBe('NEW')
    expect(triState('YES')).toBe(true)
    expect(triState('NO')).toBe(false)
    expect(triState(ALL)).toBeUndefined()
  })
})

describe('admin api: calls', () => {
  it('approves with the edited data and the version', async () => {
    const { api, calls } = setup()
    await api.applications.approve('a1', { email: 'e@x.kz', displayName: 'Айгуль', organizationName: 'Кафе', phone: '+77010000000', version: 3 })
    expect(calls()[0]).toEqual(['/api/admin/applications/a1/approve', { method: 'POST', body: { email: 'e@x.kz', displayName: 'Айгуль', organizationName: 'Кафе', phone: '+77010000000', version: 3 } }])
  })
  it('rejects with an optional reason and reopens with the version', async () => {
    const { api, calls } = setup()
    await api.applications.reject('a1', undefined, 2)
    await api.applications.reject('a1', 'дубль', 2)
    await api.applications.reopen('a1', 4)
    expect(calls().map(call => call[1]!.body)).toEqual([{ version: 2 }, { reason: 'дубль', version: 2 }, { version: 4 }])
  })
  it('blocks, unblocks and resets a password without a body where none is defined', async () => {
    const { api, calls } = setup()
    await api.accounts.block('u1', 'спам')
    await api.accounts.unblock('u1')
    await api.accounts.resetPassword('u1')
    expect(calls()).toEqual([
      ['/api/admin/accounts/u1/block', { method: 'POST', body: { reason: 'спам' } }],
      ['/api/admin/accounts/u1/unblock', { method: 'POST' }],
      ['/api/admin/accounts/u1/reset-password', { method: 'POST' }],
    ])
  })
  it('saves settings with the version', async () => {
    const { api, calls } = setup()
    await api.settings.update(false, 5)
    expect(calls()[0]).toEqual(['/api/admin/settings', { method: 'PUT', body: { showDemoData: false, version: 5 } }])
  })
  it('sends allowBrandMismatch only when it is true', async () => {
    const { api, calls } = setup()
    await api.products.merge('p1', 'p2', 7)
    await api.products.merge('p1', 'p2', 7, true)
    expect(calls().map(call => call[1]!.body)).toEqual([
      { intoProductId: 'p2', version: 7 },
      { intoProductId: 'p2', version: 7, allowBrandMismatch: true },
    ])
  })
  it('uploads the product image as multipart `file`', async () => {
    const { api, calls } = setup()
    await api.products.uploadImage('p1', new File(['x'], 'a.png', { type: 'image/png' }))
    const [url, options] = calls()[0]!
    expect(url).toBe('/api/admin/products/p1/image')
    expect((options!.body as FormData).get('file')).toBeInstanceOf(File)
  })
})

describe('contacts of an application', () => {
  it('builds tel and WhatsApp links from a formatted phone', () => {
    expect(telHref('+7 (701) 123-45-67')).toBe('tel:+77011234567')
    expect(whatsappHref('+7 (701) 123-45-67')).toBe('https://wa.me/77011234567')
  })
  it('composes the message with the sign-in address, login and password', () => {
    const text = credentialsMessage({
      siteUrl: 'https://optibuy.kz/', login: 'a@b.kz', password: 'pw-1',
      template: ({ url, login, password }) => `${url} ${login} ${password}`,
    })
    expect(text).toBe('https://optibuy.kz/auth/login a@b.kz pw-1')
  })
})

describe('merging several products', () => {
  const sources = [{ id: 'a', version: 1 }, { id: 'b', version: 2 }, { id: 'c', version: 3 }]
  const toError = (error: unknown) => error as { code: string, status: number }

  it('merges one by one with the version of each source and skips the target', async () => {
    const merge = vi.fn(async (_id: string, _into: string, _version: number, _allow?: boolean) => ({ movedOffers: 2 }))
    const progress = vi.fn()
    const results = await mergeProducts(merge, { id: 'b' }, sources, { allowBrandMismatch: false, onProgress: progress }, toError)
    expect(merge.mock.calls).toEqual([['a', 'b', 1, false], ['c', 'b', 3, false]])
    expect(results).toEqual([{ productId: 'a', ok: true, movedOffers: 2 }, { productId: 'c', ok: true, movedOffers: 2 }])
    expect(progress).toHaveBeenLastCalledWith(2, 3)
  })

  it('keeps going after a failure and reports each item', async () => {
    const merge = vi.fn(async (id: string) => {
      if (id === 'a') {
        throw { code: 'UNIT_MISMATCH', status: 409 }
      }
      return { movedOffers: 1 }
    })
    const results = await mergeProducts(merge, { id: 'c' }, sources, { allowBrandMismatch: true }, toError)
    expect(results).toEqual([
      { productId: 'a', ok: false, code: 'UNIT_MISMATCH', status: 409 },
      { productId: 'b', ok: true, movedOffers: 1 },
    ])
    expect(merge.mock.calls.every(call => call[3] === true)).toBe(true)
  })

  it('detects different brands and different base units', () => {
    expect(brandsDiffer([{ brand: 'Ферма' }, { brand: ' «ферма» ' }], sameBrand)).toBe(false)
    expect(brandsDiffer([{ brand: 'Ферма' }, { brand: null }], sameBrand)).toBe(true)
    expect(brandsDiffer([{ brand: null }, { brand: null }], sameBrand)).toBe(false)
    expect(unitsDiffer([{ baseUnit: 'KG' }, { baseUnit: 'KG' }])).toBe(false)
    expect(unitsDiffer([{ baseUnit: 'KG' }, { baseUnit: 'L' }])).toBe(true)
  })
})

describe('journal action names', () => {
  const dict: Record<string, string> = { 'admin.audit.actions.SETTINGS_UPDATED': 'Настройки', 'admin.audit.entities.PRODUCT': 'Товар', 'admin.audit.verbs.MERGED': 'объединён' }
  const t = (key: string) => dict[key]!
  const te = (key: string) => key in dict
  it('prefers a full translation, then entity and verb, then the code', () => {
    expect(auditActionLabel('SETTINGS_UPDATED', t, te)).toBe('Настройки')
    expect(auditActionLabel('PRODUCT_MERGED', t, te)).toBe('Товар: объединён')
    expect(auditActionLabel('WHATEVER_HAPPENED', t, te)).toBe('WHATEVER_HAPPENED')
  })

  it('names the changed fields of a journal entry and leaves the service details out', () => {
    const t = (key: string): string => (key === 'admin.audit.fields.price' ? 'Цена' : key)
    const te = (key: string): boolean => key === 'admin.audit.fields.price'
    expect(auditFieldsLabel({ fields: ['price', 'other'], movedOffers: 2 }, t, te)).toBe('Цена, other')
    expect(auditFieldsLabel({ kind: 'CAFE' }, t, te)).toBe('')
    expect(auditFieldsLabel(null, t, te)).toBe('')
  })
})
