import { describe, expect, it, vi } from 'vitest'
import {
  adminProductsQuery,
  createAdminProductApi,
  createSupplierProductApi,
  pickFromDetail,
  productSearchQuery,
} from '../../app/utils/product-api'
import { IMAGE_MAX_SIDE, ImageError, fitWithin, prepareProductImage } from '../../app/utils/image-compress'
import type { ProductDetail } from '../../app/utils/api-types-catalog'
import productCreate from '../../../docs/api/fixtures/supplier/product-create.json'

const ORG = 'org-1'
type Call = [string, { method?: string, body?: unknown }?]

describe('supplier product api (D-32)', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createSupplierProductApi(request as never, () => ORG) }
  }

  it('searches with a trimmed query and a page size of the picker', async () => {
    const { request, api } = setup()
    await api.search({ q: '  сметана ' })
    expect((request.mock.calls as unknown as Call[])[0]![0])
      .toBe(`/api/organizations/${ORG}/supplier/products/search?q=%D1%81%D0%BC%D0%B5%D1%82%D0%B0%D0%BD%D0%B0&size=8`)
    expect(productSearchQuery({ q: 'ab', categoryId: 'c1', size: 5 })).toBe('?q=ab&categoryId=c1&size=5')
  })

  it('creates a product with the required photo and without a sku', async () => {
    const { request, api } = setup()
    await api.create({ name: { ru: 'Сметана', kk: null }, categoryId: 'c1', brand: null, baseUnit: 'KG', imageFileId: 'f1' })
    const [url, options] = (request.mock.calls as unknown as Call[])[0]!
    expect(url).toBe(`/api/organizations/${ORG}/supplier/products`)
    expect(options).toMatchObject({ method: 'POST', body: { imageFileId: 'f1', baseUnit: 'KG' } })
    expect(JSON.stringify(options!.body)).not.toContain('sku')
  })

  it('uploads the photo as multipart with file and purpose PRODUCT_IMAGE', async () => {
    const { request, api } = setup()
    const file = new File(['x'], 'photo.webp', { type: 'image/webp' })
    await api.uploadProductImage(file)
    const [url, options] = (request.mock.calls as unknown as Call[])[0]!
    expect(url).toBe(`/api/organizations/${ORG}/files`)
    expect(options!.method).toBe('POST')
    const body = options!.body as FormData
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('purpose')).toBe('PRODUCT_IMAGE')
    expect((body.get('file') as File).name).toBe('photo.webp')
  })

  it('shows a created product like a search result', () => {
    const pick = pickFromDetail(productCreate.body as unknown as ProductDetail)
    expect(pick).toMatchObject({ name: 'Микрозелень, смесь', reviewStatus: 'UNREVIEWED', baseUnit: 'KG', imageUrl: '/api/files/0192f0a0-7c3e-7a10-8b11-00000000706/content' })
    expect(Object.keys(pick).sort()).toEqual(['baseUnit', 'brand', 'categoryId', 'displayName', 'id', 'imageUrl', 'name', 'reviewStatus'])
  })
})

describe('admin product moderation api (D-32)', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createAdminProductApi(request as never) }
  }

  it('reads the queue: UNREVIEWED, oldest first', async () => {
    const { request, api } = setup()
    await api.list({ reviewStatus: 'UNREVIEWED', sort: 'createdAt' })
    expect((request.mock.calls as unknown as Call[])[0]![0]).toBe('/api/admin/products?reviewStatus=UNREVIEWED&page=0&size=20&sort=createdAt')
  })

  it('searches the verified products for a merge target', () => {
    expect(adminProductsQuery({ q: ' молоко ', reviewStatus: 'VERIFIED', size: 8, sort: 'name' }))
      .toBe('?q=%D0%BC%D0%BE%D0%BB%D0%BE%D0%BA%D0%BE&reviewStatus=VERIFIED&page=0&size=8&sort=name')
  })

  it('verifies with POST …/verify and no body', async () => {
    const { request, api } = setup()
    await api.verify('p1')
    expect((request.mock.calls as unknown as Call[])[0]).toEqual(['/api/admin/products/p1/verify', { method: 'POST' }])
  })

  it('merges with the target and the version of the SOURCE product', async () => {
    const { request, api } = setup()
    await api.merge('p1', 'p2', 3)
    expect((request.mock.calls as unknown as Call[])[0]).toEqual(['/api/admin/products/p1/merge', { method: 'POST', body: { intoProductId: 'p2', version: 3 } }])
  })
})

describe('product photo preparation', () => {
  it('scales down to 1600 px on the longest side and never enlarges', () => {
    expect(fitWithin(4000, 3000)).toEqual({ width: IMAGE_MAX_SIDE, height: 1200 })
    expect(fitWithin(3000, 4000)).toEqual({ width: 1200, height: IMAGE_MAX_SIDE })
    expect(fitWithin(800, 600)).toEqual({ width: 800, height: 600 })
    expect(fitWithin(1600, 1600)).toEqual({ width: 1600, height: 1600 })
  })

  it('refuses a file that is not a JPG, PNG or WEBP picture', async () => {
    await expect(prepareProductImage(new File(['x'], 'doc.pdf', { type: 'application/pdf' }))).rejects.toMatchObject({ problem: 'notImage' })
    await expect(prepareProductImage(new File(['x'], 'anim.gif', { type: 'image/gif' }))).rejects.toBeInstanceOf(ImageError)
  })

  it('refuses a file whose bytes are not a picture even if it claims to be one', async () => {
    await expect(prepareProductImage(new File(['not a picture'], 'fake.jpg', { type: 'image/jpeg' }))).rejects.toMatchObject({ problem: 'notImage' })
  })
})
