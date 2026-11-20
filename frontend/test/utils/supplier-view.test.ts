import { describe, expect, it } from 'vitest'
import type { SupplierDeliveryTerms, SupplierOffer, SupplierProfile } from '../../app/utils/api-types-supplier'
import {
  NONE,
  blankOfferForm,
  contactProblem,
  deliveryFieldPath,
  deliveryFormToInput,
  deliveryToForm,
  hasValidDecimals,
  isOfferExpired,
  isOfferOnModeration,
  isPackValid,
  kzt,
  newOfferInput,
  normalizeContactValue,
  offerFormToInput,
  offerPublishIssues,
  offerToFormValues,
  profileFormToPatch,
  profileToForm,
  publishCodeKey,
  supplierPackTotal,
  type DeliveryFormValues,
  type OfferFormValues,
} from '../../app/utils/supplier-view'
import offersList from '../../../docs/api/fixtures/supplier/offers-list.json'
import deliveryGet from '../../../docs/api/fixtures/supplier/delivery-terms-get.json'
import deliveryUnfilled from '../../../docs/api/fixtures/supplier/delivery-terms-get-unfilled.json'
import profilePublished from '../../../docs/api/fixtures/supplier/profile-published.json'
import putInvalid from '../../../docs/api/fixtures/supplier/delivery-terms-put-invalid.json'

const ZONES = [
  { id: '0192f0a0-7c3e-7a10-8b11-000000000401', name: 'Алмалинский район' },
  { id: '0192f0a0-7c3e-7a10-8b11-000000000402', name: 'Бостандыкский район' },
  { id: '0192f0a0-7c3e-7a10-8b11-000000000403', name: 'Ауэзовский район' },
  { id: '0192f0a0-7c3e-7a10-8b11-000000000404', name: 'Медеуский район' },
  { id: 'zone-unserved', name: 'Алатауский район' },
]

const filledOffer = (patch: Partial<OfferFormValues> = {}): OfferFormValues => ({
  ...blankOfferForm(),
  title: ' Молоко 3,2 % ',
  categoryId: 'cat-1',
  packKind: 'CRATE',
  innerCount: 12,
  contentValue: '1,5',
  contentUnit: 'L',
  amount: 9600,
  basis: 'PACK',
  ...patch,
})

describe('offer form → request', () => {
  it('sends the price basis the supplier picked, as money with two decimals', () => {
    const input = offerFormToInput(filledOffer({ basis: 'L', amount: 800.5 }))
    expect(input.price).toEqual({ amount: { amount: '800.50', currency: 'KZT' }, per: 'L' })
    expect(input.pack).toEqual({ kind: 'CRATE', innerCount: 12, content: { value: '1.5', unit: 'L' }, label: null })
    expect(input.title).toBe('Молоко 3,2 %')
  })

  it('keeps an unknown price unknown: amount null, never 0', () => {
    const input = offerFormToInput(filledOffer({ amount: null, basis: NONE }))
    expect(input.price.amount).toBeNull()
    expect(JSON.stringify(input)).not.toContain('"0.00"')
  })

  it('never turns a pack price into a unit price: PACK stays PACK', () => {
    expect(offerFormToInput(filledOffer({ basis: 'PACK' })).price.per).toBe('PACK')
  })

  it('empty optional fields become null, and the category «не выбрана» is null', () => {
    const input = offerFormToInput(filledOffer({ categoryId: NONE, brand: '', validUntil: '' }))
    expect(input).toMatchObject({ brand: null, categoryId: null, priceValidUntil: null })
  })

  it('sends the brand only for an offer without a catalog product (D-34)', () => {
    expect(offerFormToInput(filledOffer({ brand: ' Ферма ' }))).toMatchObject({ brand: 'Ферма' })
    expect(offerFormToInput(filledOffer({ brand: 'Ферма' }), true)).not.toHaveProperty('brand')
    expect(newOfferInput(filledOffer({ brand: 'Ферма' }), 'prd-1')).not.toHaveProperty('brand')
  })

  it('does not put the brand of the product into the edit form of a matched offer', () => {
    const offer = (offersList.body.items as unknown as SupplierOffer[])[0]!
    expect(offerToFormValues({ ...offer, productId: 'prd-1', brand: 'Ферма' }).brand).toBe('')
    expect(offerToFormValues({ ...offer, productId: null, brand: 'Ферма' }).brand).toBe('Ферма')
  })

  it('never sends a sku: the server generates it (D-32)', () => {
    expect(offerFormToInput(filledOffer())).not.toHaveProperty('sku')
    expect(offerToFormValues((offersList.body.items as unknown as SupplierOffer[])[0]!)).not.toHaveProperty('sku')
  })

  it('a new offer carries the product chosen in step 1', () => {
    expect(newOfferInput(filledOffer(), 'prd-1')).toMatchObject({ productId: 'prd-1', title: 'Молоко 3,2 %' })
  })

  it('marks an offer of an unreviewed product as being on moderation', () => {
    expect(isOfferOnModeration({ productReviewStatus: 'UNREVIEWED' })).toBe(true)
    expect(isOfferOnModeration({ productReviewStatus: 'VERIFIED' })).toBe(false)
    expect(isOfferOnModeration({ productReviewStatus: null })).toBe(false)
    expect(isOfferOnModeration({})).toBe(false)
  })

  it('round-trips the form values of a server offer, including the unknown price', () => {
    const offers = offersList.body.items as unknown as SupplierOffer[]
    const unknown = offers.find(offer => offer.price.amount === null)!
    const values = offerToFormValues(unknown)
    expect(values.amount).toBeNull()
    expect(values.basis).toBe(unknown.price.per)
    const known = offerToFormValues(offers[0]!)
    expect(known.amount).toBe(9600)
    expect(offerFormToInput(known).price.amount).toEqual({ amount: '9600.00', currency: 'KZT' })
  })

  it('rejects amounts with more than two decimals instead of rounding them', () => {
    expect(hasValidDecimals(19.99)).toBe(true)
    expect(hasValidDecimals(19.999)).toBe(false)
  })
})

describe('offer view rules', () => {
  it('validates packs and totals a multi-item pack', () => {
    const pack = { kind: 'CRATE', innerCount: 6, content: { value: '1', unit: 'L' }, label: null } as const
    expect(isPackValid(pack)).toBe(true)
    expect(supplierPackTotal(pack)).toEqual({ value: 6, unit: 'L' })
    expect(isPackValid({ ...pack, innerCount: 0 })).toBe(false)
    expect(supplierPackTotal({ ...pack, innerCount: 12, content: { value: '500', unit: 'ML' } })).toEqual({ value: 6, unit: 'L' })
  })

  it('lists why an offer will not publish: not verified, bad pack, no category', () => {
    const offer = (offersList.body.items as unknown as SupplierOffer[])[0]!
    expect(offerPublishIssues(offer, true)).toEqual([])
    expect(offerPublishIssues({ ...offer, categoryId: null }, false)).toEqual(['NOT_VERIFIED', 'CATEGORY_REQUIRED'])
  })

  it('maps rejection codes to known messages and anything else to the generic one', () => {
    expect(publishCodeKey('NOT_VERIFIED')).toBe('NOT_VERIFIED')
    expect(publishCodeKey('SOMETHING_NEW')).toBe('UNKNOWN')
  })

  it('treats NEEDS_UPDATE as expired unless archived', () => {
    expect(isOfferExpired({ priceStatus: 'NEEDS_UPDATE', status: 'PUBLISHED' })).toBe(true)
    expect(isOfferExpired({ priceStatus: 'NEEDS_UPDATE', status: 'ARCHIVED' })).toBe(false)
  })
})

describe('profile form', () => {
  const profile = profilePublished.body as unknown as SupplierProfile

  it('fills the form and builds the PATCH back; Kazakh text is optional', () => {
    const form = profileToForm(profile)
    expect(form.descriptionKk).toBe('')
    const patch = profileFormToPatch(form)
    expect(patch.description).toEqual({ ru: profile.description!.ru, kk: null })
    expect(patch.categoryIds).toEqual(profile.categoryIds)
    expect(patch.contacts![0]).toMatchObject({ kind: 'PHONE', value: '+77010000001', preferred: true })
  })

  it('keeps at most one preferred contact', () => {
    const patch = profileFormToPatch({
      descriptionRu: 'x', descriptionKk: '', categoryIds: ['c'],
      contacts: [
        { kind: 'PHONE', value: '+7 701 000 00 01', label: '', preferred: true },
        { kind: 'EMAIL', value: 'a@b.kz', label: ' Продажи ', preferred: true },
      ],
    })
    expect(patch.contacts!.map(contact => contact.preferred)).toEqual([true, false])
    expect(patch.contacts![0]!.value).toBe('+77010000001')
    expect(patch.contacts![1]!.label).toBe('Продажи')
  })

  it('clears the description when the Russian text is empty', () => {
    expect(profileFormToPatch({ descriptionRu: ' ', descriptionKk: 'қазақша', categoryIds: [], contacts: [] }).description).toBeNull()
  })

  it('checks contact formats per kind (phones as E.164 after normalizing)', () => {
    expect(normalizeContactValue('PHONE', '+7 (701) 000-00-01')).toBe('+77010000001')
    expect(contactProblem({ kind: 'PHONE', value: '+7 701 000 00 01' })).toBeNull()
    expect(contactProblem({ kind: 'PHONE', value: '87010000001' })).toBe('FORMAT')
    expect(contactProblem({ kind: 'EMAIL', value: 'no-at' })).toBe('FORMAT')
    expect(contactProblem({ kind: 'TELEGRAM', value: '@optibuy_sales' })).toBeNull()
    expect(contactProblem({ kind: 'WEBSITE', value: 'javascript:alert(1)' })).toBe('FORMAT')
    expect(contactProblem({ kind: 'WEBSITE', value: '' })).toBe('EMPTY')
  })
})

describe('delivery form', () => {
  const terms = deliveryGet.body as unknown as SupplierDeliveryTerms

  it('shows every city zone; zones missing from the terms are not served', () => {
    const form = deliveryToForm(terms, ZONES)
    expect(form.zones).toHaveLength(5)
    expect(form.zones.find(zone => zone.zoneId === 'zone-unserved')!.served).toBe(false)
    expect(form.zones[0]).toMatchObject({ served: true, costKind: 'FREE_FROM', freeFrom: 50000, belowCost: 2000, deliveryDays: ['MON', 'WED', 'FRI'], cutoffTime: '14:00' })
    expect(form.zones[3]!.costKind).toBe('UNKNOWN')
    expect(form.minKind).toBe('AMOUNT')
    expect(form.minAmount).toBe(30000)
    expect(form.minIncludes).toBe('NO')
  })

  it('an unfilled supplier has no served zones and an UNKNOWN minimum — not «no minimum»', () => {
    const form = deliveryToForm(deliveryUnfilled.body as unknown as SupplierDeliveryTerms, ZONES)
    expect(form.zones.every(zone => !zone.served)).toBe(true)
    expect(form.minKind).toBe('UNKNOWN')
    expect(deliveryFormToInput(form).zones).toEqual([])
    expect(deliveryFormToInput(form).minimumOrder).toEqual({ kind: 'UNKNOWN' })
  })

  it('round-trips the terms: only served zones are sent, with the rule that was chosen', () => {
    const input = deliveryFormToInput(deliveryToForm(terms, ZONES))
    expect(input.zones).toHaveLength(4)
    expect(input.zones[0]).toEqual({
      zoneId: ZONES[0]!.id,
      cost: { kind: 'FREE_FROM', threshold: kzt(50000), otherwise: kzt(2000) },
      leadTimeDays: 1,
      deliveryDays: ['MON', 'WED', 'FRI'],
      cutoffTime: '14:00',
    })
    expect(input.zones[1]!.cost).toEqual({ kind: 'FIXED', cost: kzt(3000) })
    expect(input.zones[2]!.cost).toEqual({ kind: 'BY_AGREEMENT' })
    expect(input.minimumOrder).toEqual({ kind: 'AMOUNT', amount: kzt(30000), includesDelivery: 'NO' })
    expect(input.notes).toEqual({ ru: 'Доставка в день заказа при заказе до 14:00', kk: null })
  })

  it('FREE is sent only when it was chosen; a served zone left on UNKNOWN stays UNKNOWN', () => {
    const base = deliveryToForm(deliveryUnfilled.body as unknown as SupplierDeliveryTerms, ZONES)
    const values: DeliveryFormValues = {
      ...base,
      zones: base.zones.map((zone, index) => (index < 2 ? { ...zone, served: true, costKind: index === 0 ? 'FREE' : 'UNKNOWN' } : zone)),
    }
    const costs = deliveryFormToInput(values).zones.map(zone => zone.cost.kind)
    expect(costs).toEqual(['FREE', 'UNKNOWN'])
  })

  it('FREE_FROM without a lower price keeps «otherwise» unknown', () => {
    const base = deliveryToForm(deliveryUnfilled.body as unknown as SupplierDeliveryTerms, ZONES)
    const values: DeliveryFormValues = {
      ...base,
      zones: [{ ...base.zones[0]!, served: true, costKind: 'FREE_FROM', freeFrom: 30000, belowCost: null }],
    }
    expect(deliveryFormToInput(values).zones[0]!.cost).toEqual({ kind: 'FREE_FROM', threshold: kzt(30000), otherwise: null })
  })

  it('maps a server error path of a served-zone index onto the form field of that zone', () => {
    const base = deliveryToForm(terms, ZONES)
    // The server counts served zones only; zone index 1 of the body is the second served zone.
    expect(deliveryFieldPath('zones[1].cost.cost', base)).toBe('zones[1].fixedCost')
    expect(deliveryFieldPath(putInvalid.body.errors[0]!.field, base)).toBe('zones[0].cutoffTime')
    const gap = { zones: base.zones.map((zone, index) => (index === 0 ? { ...zone, served: false } : zone)) }
    expect(deliveryFieldPath('zones[0].cutoffTime', gap)).toBe('zones[1].cutoffTime')
    expect(deliveryFieldPath('minimumOrder.amount.amount', base)).toBe('minAmount')
    expect(deliveryFieldPath('notes.ru', base)).toBe('notesRu')
  })

  it('notes: the Russian text is the base, the Kazakh one optional', () => {
    const base = deliveryToForm(deliveryUnfilled.body as unknown as SupplierDeliveryTerms, ZONES)
    expect(deliveryFormToInput({ ...base, notesRu: 'Утром', notesKk: ' ' }).notes).toEqual({ ru: 'Утром', kk: null })
    expect(deliveryFormToInput({ ...base, notesRu: '', notesKk: '' }).notes).toBeNull()
  })
})
