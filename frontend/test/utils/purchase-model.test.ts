import { describe, expect, it } from 'vitest'
import type { Purchase, SubOrder, SubOrderStatus, TermsChange } from '../../app/utils/api-types-purchases'
import type { Contact } from '../../app/utils/api-types-catalog'
import {
  ALLOWED_MARKS,
  allowedMarks,
  buildTermsChange,
  confirmedOf,
  contactLinks,
  currentTerms,
  isEmptyTerms,
  isLegacyLine,
  lineTitle,
  REQUEST_STATUS_ORDER,
  telegramUser,
  toPurchaseLine,
  toSupplierPart,
  toViewStatus,
  withSubOrder,
  type TermsFormValues,
} from '../../app/utils/purchase-model'
import mixed from '../../../docs/api/fixtures/procurement/purchase-mixed-statuses.json'
import markConfirmed from '../../../docs/api/fixtures/procurement/mark-confirmed.json'

const purchase = mixed.body as unknown as Purchase
const changedSub = purchase.subOrders.find(sub => sub.status === 'CHANGED_BY_USER') as SubOrder

describe('allowed marks (transitions table of docs/api/04-procurement.md)', () => {
  it('lets a prepared request be marked as sent only', () => {
    expect(allowedMarks('PREPARED')).toEqual(['SENT'])
  })

  it('lets a request that waits for an answer be confirmed, changed or declined, never sent again', () => {
    expect(allowedMarks('AWAITING_CONFIRMATION')).toEqual(['CONFIRMED', 'CHANGED', 'DECLINED'])
  })

  it('allows a new confirmation and a new change after CHANGED_BY_USER', () => {
    expect(allowedMarks('CHANGED_BY_USER')).toEqual(['CONFIRMED', 'CHANGED', 'DECLINED'])
  })

  it('does not allow a repeated confirmation of a confirmed request', () => {
    expect(allowedMarks('CONFIRMED_BY_USER')).toEqual(['CHANGED', 'DECLINED'])
  })

  it('leaves a declined request without marks', () => {
    expect(allowedMarks('DECLINED_BY_USER')).toEqual([])
  })

  it('covers every status of the contract', () => {
    expect(Object.keys(ALLOWED_MARKS).sort()).toEqual([...REQUEST_STATUS_ORDER].sort())
  })

  it('maps the API status to the lowercase UI vocabulary', () => {
    const status: SubOrderStatus = 'CHANGED_BY_USER'
    expect(toViewStatus(status)).toBe('changed_by_user')
  })
})

describe('confirmedOf', () => {
  it('counts the user-confirmed suppliers out of all requests, never claiming "all" from one', () => {
    expect(confirmedOf(purchase.statusCounts)).toEqual({ confirmed: 1, total: 3 })
  })
})

describe('channel links built from contacts', () => {
  const text = 'Здравствуйте!\nНужно 2 уп. & кофе = 10 кг'
  const subject = 'Запрос от кофейни'
  const contact = (kind: Contact['kind'], value: string, preferred = false): Contact => ({ kind, value, label: null, preferred })

  it('reduces a WhatsApp number to digits and URL-encodes the text', () => {
    const [link] = contactLinks([contact('WHATSAPP', '+7 (701) 123-45-67')], text, subject)
    expect(link).toEqual({ kind: 'whatsapp', href: `https://wa.me/77011234567?text=${encodeURIComponent(text)}`, label: null })
    expect(link!.href).not.toContain('+')
    expect(link!.href).toContain('%0A')
    expect(link!.href).toContain('%26')
  })

  it('builds tel:, mailto: with subject and body, and t.me from a username', () => {
    const links = contactLinks([
      contact('PHONE', '+77011234567'),
      contact('EMAIL', 'sales@example.kz'),
      contact('TELEGRAM', '@gornye_zerna'),
    ], text, subject)
    expect(links.map(link => link.kind)).toEqual(['phone', 'email', 'telegram'])
    expect(links[0]!.href).toBe('tel:+77011234567')
    expect(links[1]!.href).toBe(`mailto:sales@example.kz?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(text)}`)
    expect(links[2]!.href).toBe('https://t.me/gornye_zerna')
  })

  it('puts the preferred channel first', () => {
    const links = contactLinks([contact('EMAIL', 'a@b.kz'), contact('WHATSAPP', '+77011234567', true)], text, subject)
    expect(links.map(link => link.kind)).toEqual(['whatsapp', 'email'])
  })

  it('never invents a channel: too short numbers, bad e-mails, websites and empty contacts give no link', () => {
    expect(contactLinks([
      contact('WHATSAPP', '+7 12'),
      contact('PHONE', 'позвонить'),
      contact('EMAIL', 'not-an-email'),
      contact('TELEGRAM', 'x'),
      contact('WEBSITE', 'https://example.kz'),
      contact('INSTAGRAM', '@shop'),
    ], text, subject)).toEqual([])
    expect(contactLinks([], text, subject)).toEqual([])
  })

  it('accepts a telegram link and a bare username', () => {
    expect(telegramUser('https://t.me/gornye_zerna')).toBe('gornye_zerna')
    expect(telegramUser('gornye_zerna')).toBe('gornye_zerna')
    expect(telegramUser('t.me/gornye_zerna?start=1')).toBe('gornye_zerna')
    expect(telegramUser('@a b')).toBeNull()
  })

  it('works with the contacts of the fixtures', () => {
    const [first] = purchase.subOrders
    const links = contactLinks(first!.contacts, first!.requestText, 'subject')
    expect(links[0]!.kind).toBe('whatsapp')
    expect(links[0]!.href.startsWith('https://wa.me/')).toBe(true)
  })
})

describe('CHANGED form → TermsChange body', () => {
  const base: TermsFormValues = {
    lines: [{ lineId: 'l1', price: null, packs: null, availability: 'same' }],
    deliveryKind: 'same',
    deliveryAmount: null,
    deliveryDate: '',
    minimumKind: 'same',
    minimumAmount: null,
  }

  it('sends only what the user filled in; an empty field means "unchanged", never 0', () => {
    expect(buildTermsChange(base)).toEqual({ lines: [] })
    expect(isEmptyTerms(buildTermsChange(base))).toBe(true)
  })

  it('sends a new pack price as a price per PACK in KZT', () => {
    const terms = buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: 22500, packs: null, availability: 'same' }] })
    expect(terms.lines).toEqual([{ lineId: 'l1', price: { amount: { amount: '22500.00', currency: 'KZT' }, per: 'PACK' } }])
  })

  it('sends packs and availability of a line, and ignores a zero price', () => {
    const terms = buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: 0, packs: 3, availability: 'ABSENT' }] })
    expect(terms.lines).toEqual([{ lineId: 'l1', packs: 3, availability: 'ABSENT' }])
  })

  it('a D-33 line sends quantity and unitPrice per sale unit, never packs or price', () => {
    const terms = buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: 1300, packs: 3, availability: 'same', sale: true }] })
    expect(terms.lines).toEqual([{ lineId: 'l1', unitPrice: { amount: '1300.00', currency: 'KZT' }, quantity: '3' }])
  })

  it('never rounds a weighed quantity to a whole number', () => {
    const terms = buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: null, packs: 2.5, availability: 'same', sale: true }] })
    expect(terms.lines).toEqual([{ lineId: 'l1', quantity: '2.5' }])
    expect(buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: null, packs: 0.125, availability: 'same', sale: true }] }).lines[0]!.quantity).toBe('0.125')
    // a legacy line still rounds to whole packs
    expect(buildTermsChange({ ...base, lines: [{ lineId: 'l1', price: null, packs: 2.5, availability: 'same' }] }).lines[0]!.packs).toBe(3)
  })

  it('maps the delivery choices; an unknown delivery is UNKNOWN, a free one only when confirmed', () => {
    expect(buildTermsChange({ ...base, deliveryKind: 'amount', deliveryAmount: 2500 }).delivery).toEqual({ kind: 'KNOWN', cost: { amount: '2500.00', currency: 'KZT' } })
    expect(buildTermsChange({ ...base, deliveryKind: 'free' }).delivery).toEqual({ kind: 'FREE' })
    expect(buildTermsChange({ ...base, deliveryKind: 'unknown' }).delivery).toMatchObject({ kind: 'UNKNOWN' })
    expect(buildTermsChange({ ...base, deliveryKind: 'amount', deliveryAmount: null }).delivery).toBeUndefined()
  })

  it('sends the date and the minimum order only when set', () => {
    const terms = buildTermsChange({ ...base, deliveryDate: '2026-11-20', minimumKind: 'amount', minimumAmount: 30000 })
    expect(terms.deliveryDate).toBe('2026-11-20')
    expect(terms.minimumOrder).toEqual({ kind: 'AMOUNT', amount: { amount: '30000.00', currency: 'KZT' }, includesDelivery: 'UNKNOWN' })
    expect(buildTermsChange({ ...base, minimumKind: 'none' }).minimumOrder).toEqual({ kind: 'NONE' })
    expect(buildTermsChange({ ...base, minimumKind: 'unknown' }).minimumOrder).toEqual({ kind: 'UNKNOWN' })
  })
})

describe('current terms after a CHANGED mark', () => {
  it('keeps the calculation snapshot and applies the reported terms on top', () => {
    const calc = toSupplierPart(changedSub)
    const now = currentTerms(changedSub, purchase.desiredDeliveryDate)
    expect(calc.lines).toHaveLength(changedSub.lines.length)
    const changedEvent = changedSub.events.find(event => event.type === 'MARKED_CHANGED')!
    const terms = changedEvent.newTerms as TermsChange
    if (terms.delivery) {
      expect(now.part.delivery.status).toBe(terms.delivery.kind === 'KNOWN' ? 'known' : terms.delivery.kind === 'FREE' ? 'free_confirmed' : 'needs_clarification')
    }
    // the snapshot itself is not rewritten
    expect(toSupplierPart(changedSub)).toEqual(calc)
  })

  it('never turns an unknown delivery into free or into 0', () => {
    const sub: SubOrder = { ...changedSub, delivery: { kind: 'UNKNOWN', reason: 'BY_AGREEMENT' }, events: [] }
    expect(toSupplierPart(sub).delivery).toEqual({ status: 'needs_clarification' })
  })
})

describe('withSubOrder', () => {
  it('replaces the request and recomputes the counts and the recalculation flag', () => {
    const updated = markConfirmed.body as unknown as SubOrder
    const next = withSubOrder(purchase, { ...changedSub, id: changedSub.id, status: 'CONFIRMED_BY_USER', termsChanged: false, version: updated.version })
    expect(next.statusCounts.CONFIRMED_BY_USER).toBe(2)
    expect(next.statusCounts.CHANGED_BY_USER).toBe(0)
    expect(next.needsRecalculation).toBe(false)
    expect(purchase.statusCounts.CHANGED_BY_USER).toBe(1)
  })
})

describe('purchase lines: D-33 shape and legacy shape', () => {
  const sale = {
    id: 'l1',
    offerId: 'o1',
    productId: 'p1',
    name: 'Сметана 20 % 400 г',
    brand: 'Ферма Алатау',
    saleUnit: { kind: 'PACK', label: 'Стакан 400 г' },
    quantity: '3',
    unitPrice: { amount: '700.00', currency: 'KZT' },
    lineTotal: { amount: '2100.00', currency: 'KZT' },
  } as unknown as SubOrder['lines'][number]

  const legacy = {
    id: 'l2',
    itemId: 'i1',
    name: 'Молоко',
    pack: { kind: 'CRATE', innerCount: 12, content: { value: '1', unit: 'L' }, label: null },
    packs: 2,
    purchasedQuantity: { value: '24', unit: 'L' },
    neededQuantity: { value: '20', unit: 'L' },
    overbuy: { value: '4', unit: 'L' },
    price: { amount: { amount: '7200.00', currency: 'KZT' }, per: 'PACK' },
    lineTotal: { amount: '14400.00', currency: 'KZT' },
    match: { status: 'EXACT', differences: [] },
    legacy: true,
  } as unknown as SubOrder['lines'][number]

  it('renders a new line as «Название · бренд — 3 × Стакан 400 г» without overbuy', () => {
    const view = toPurchaseLine(sale)
    expect(lineTitle(view)).toBe('Сметана 20 % 400 г · Ферма Алатау')
    expect(view.display).toBe('3 × Стакан 400 г')
    expect(view.legacy).toBeUndefined()
    expect(view.packs).toBe(3)
    expect(view.packPrice).toEqual({ amount: '700.00', currency: 'KZT' })
    expect(view.needed).toBe(view.packs * view.packSize)
  })

  it('renders a weighed line with the measure and the decimal comma', () => {
    const view = toPurchaseLine({ ...sale, saleUnit: { kind: 'WEIGHT', unit: 'KG', step: '0.5', min: '1', label: 'кг' }, quantity: '2.5' } as never)
    expect(view.display).toBe('2,5 кг')
  })

  it('keeps an unknown price unknown', () => {
    expect(toPurchaseLine({ ...sale, unitPrice: null, lineTotal: null } as never).packPrice).toBeNull()
  })

  it('reads a legacy line with its pack wording and marks it legacy', () => {
    const view = toPurchaseLine(legacy)
    expect(view.legacy).toBe(true)
    expect(view.display).toBeUndefined()
    expect(view.packs).toBe(2)
    expect(view.packSize).toBe(12)
    expect(view.needed).toBe(20)
    expect(lineTitle(view)).toBe('Молоко')
  })

  it('treats a line without a sale unit as legacy even when the flag is missing', () => {
    const { legacy: _flag, ...withoutFlag } = legacy as unknown as Record<string, unknown>
    expect(isLegacyLine(withoutFlag as never)).toBe(true)
    expect(isLegacyLine(sale)).toBe(false)
  })

  it('builds the supplier part from both shapes', () => {
    const part = toSupplierPart({ ...changedSub, lines: [sale, legacy] })
    expect(part.lines.map(line => line.id)).toEqual(['l1', 'l2'])
  })
})
