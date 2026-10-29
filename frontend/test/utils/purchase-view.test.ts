import { describe, expect, it } from 'vitest'
import { formatDate, formatMoney, type MoneyValue } from '~/utils/format'
import {
  buildRequestText,
  channelLinks,
  compareTotals,
  confirmationProgress,
  effectiveCompleteness,
  effectiveRowStatus,
  knownTotal,
  lineCost,
  partsOverbuy,
  publishableRows,
  ruPluralForm,
  summarizeImport,
  summarizeParts,
  type ComparisonOption,
  type DeliveryCost,
  type ImportRow,
  type PurchaseLine,
  type SupplierPart,
} from '~/utils/purchase-view'

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })
const known = (amount: number): DeliveryCost => ({ status: 'known', amount: kzt(amount) })
const unknownDelivery: DeliveryCost = { status: 'needs_clarification' }
const freeConfirmed: DeliveryCost = { status: 'free_confirmed' }

// Synthetic QA example T-06: need 20 л of the same milk, overbuy allowed, one supplier.
const milkA: PurchaseLine = { id: 'milk-a', product: 'Молоко 3,2%', packLabel: '12 × 1 л', packSize: 12, unit: 'l', packs: 2, packPrice: kzt(7200), needed: 20 }
const milkB: PurchaseLine = { id: 'milk-b', product: 'Молоко 3,2%', packLabel: '6 × 1 л', packSize: 6, unit: 'l', packs: 4, packPrice: kzt(3900), needed: 20 }

const partA: SupplierPart = { supplierId: 'a', supplierName: 'Поставщик A', lines: [milkA], delivery: known(2500) }
const partB: SupplierPart = { supplierId: 'b', supplierName: 'Поставщик B', lines: [milkB], delivery: freeConfirmed }

const optionA: ComparisonOption = { id: 'a', name: 'A', completeness: 'complete', parts: [partA] }
const optionB: ComparisonOption = { id: 'b', name: 'B', completeness: 'complete', parts: [partB] }

describe('knownTotal', () => {
  it('sums goods and known delivery and is confirmed when everything is known', () => {
    expect(knownTotal([kzt(14400)], [known(2500)])).toEqual({ amount: kzt(16900), confirmed: true })
  })

  it('never adds an unknown delivery as 0: the sum is only the known part and not confirmed', () => {
    const total = knownTotal([kzt(15600)], [unknownDelivery])
    expect(total.amount).toEqual(kzt(15600))
    expect(total.confirmed).toBe(false)
  })

  it('treats explicitly confirmed free delivery as known', () => {
    expect(knownTotal([kzt(15600)], [freeConfirmed])).toEqual({ amount: kzt(15600), confirmed: true })
  })

  it('is not confirmed when any goods cost is unknown', () => {
    const total = knownTotal([kzt(100), null], [known(50)])
    expect(total.amount).toEqual(kzt(150))
    expect(total.confirmed).toBe(false)
  })

  it('has no amount (not 0) and is not confirmed when nothing is known', () => {
    expect(knownTotal([null], [unknownDelivery])).toEqual({ amount: null, confirmed: false })
    expect(knownTotal([], [])).toEqual({ amount: null, confirmed: false })
    // free delivery alone is not a money amount
    expect(knownTotal([null], [freeConfirmed]).amount).toBeNull()
  })

  it('does not drift on decimals', () => {
    expect(knownTotal([{ amount: '0.1', currency: 'KZT' }, { amount: '0.2', currency: 'KZT' }], []).amount)
      .toEqual({ amount: '0.3', currency: 'KZT' })
  })

  it('treats a known delivery without a valid amount as unknown', () => {
    const broken: DeliveryCost = { status: 'known', amount: { amount: '', currency: 'KZT' } }
    expect(knownTotal([kzt(100)], [broken])).toEqual({ amount: kzt(100), confirmed: false })
  })
})

describe('T-06 synthetic QA example', () => {
  it('computes goods per supplier', () => {
    expect(lineCost(milkA)).toEqual(kzt(14400))
    expect(lineCost(milkB)).toEqual(kzt(15600))
  })

  it('computes full totals: A = 16 900 ₸, B = 15 600 ₸', () => {
    expect(summarizeParts([partA]).total).toEqual({ amount: kzt(16900), confirmed: true })
    expect(summarizeParts([partB]).total).toEqual({ amount: kzt(15600), confirmed: true })
  })

  it('shows 4 л overbuy for both variants', () => {
    expect(partsOverbuy([partA])).toEqual([{ lineId: 'milk-a', product: 'Молоко 3,2%', quantity: 4, unit: 'l', cost: kzt(2400) }])
    expect(partsOverbuy([partB])).toEqual([{ lineId: 'milk-b', product: 'Молоко 3,2%', quantity: 4, unit: 'l', cost: kzt(2600) }])
  })

  it('B is 1 300 ₸ cheaper than A by the full total, although A is cheaper per litre', () => {
    expect(compareTotals(optionB, optionA)).toEqual({ against: 'A', direction: 'lower', amount: kzt(1300) })
    expect(compareTotals(optionA, optionB)).toEqual({ against: 'B', direction: 'higher', amount: kzt(1300) })
    expect(Number(milkA.packPrice!.amount) / milkA.packSize).toBeLessThan(Number(milkB.packPrice!.amount) / milkB.packSize)
  })

  it('variation 1: unknown delivery of B keeps 15 600 ₸ as a known amount, not a confirmed total', () => {
    const preliminary: ComparisonOption = { ...optionB, parts: [{ ...partB, delivery: unknownDelivery }] }
    const totals = summarizeParts(preliminary.parts)
    expect(totals.goods).toEqual(kzt(15600))
    expect(totals.total).toEqual({ amount: kzt(15600), confirmed: false })
    expect(totals.unknownDeliveries).toBe(1)
    expect(effectiveCompleteness(preliminary)).toBe('partial')
    // an unconfirmed sum is not comparable
    expect(compareTotals(preliminary, optionA)).toBeNull()
    expect(compareTotals(optionA, preliminary)).toBeNull()
  })

  it('does not compare a variant with itself', () => {
    expect(compareTotals(optionA, optionA)).toBeNull()
  })

  it('reports an equal total as «same», not a saving', () => {
    const same: ComparisonOption = { ...optionB, id: 'c', name: 'C', parts: [{ ...partB, delivery: known(0) }] }
    const other: ComparisonOption = { ...optionB, id: 'd', name: 'D' }
    expect(compareTotals(same, other)?.direction).toBe('same')
  })

  it('downgrades a variant marked complete but with an unconfirmed condition to preliminary', () => {
    const unconfirmed: ComparisonOption = { ...optionA, parts: [{ ...partA, unconfirmed: ['availability'] }] }
    expect(effectiveCompleteness(optionA)).toBe('complete')
    expect(effectiveCompleteness(unconfirmed)).toBe('partial')
    expect(summarizeParts(unconfirmed.parts).total.confirmed).toBe(false)
  })
})

describe('buildRequestText', () => {
  const coffee: PurchaseLine = { id: 'coffee', product: 'Кофе в зёрнах', packLabel: '1 кг', packSize: 1, unit: 'kg', packs: 5, packPrice: kzt(9800), needed: 5 }
  const syrup: PurchaseLine = { id: 'syrup', product: 'Сироп ванильный', packLabel: '6 × 1 л', packSize: 6, unit: 'l', packs: 1, packPrice: null, needed: 3 }
  const supplierOne: SupplierPart = { supplierId: 's1', supplierName: 'Поставщик Альфа', lines: [milkA], delivery: known(2500) }
  const supplierTwo: SupplierPart = { supplierId: 's2', supplierName: 'Поставщик Бета', lines: [coffee, syrup], delivery: unknownDelivery, unconfirmed: ['availability'] }

  it('contains only that supplier’s lines, quantities and packs', () => {
    const text = buildRequestText(supplierTwo)
    expect(text).toContain('Кофе в зёрнах')
    expect(text).toContain('Сироп ванильный')
    expect(text).toContain('1 кг')
    expect(text).toContain('6 × 1 л')
    expect(text).not.toContain('Молоко')
  })

  it('never contains another supplier’s name or prices (C-10)', () => {
    const text = buildRequestText(supplierTwo, { cafeName: 'Кофейная станция' })
    expect(text).not.toContain('Альфа')
    expect(text).not.toContain('7 200')
    expect(text).not.toContain('14 400')
    expect(text).not.toContain('16 900')
    expect(text).not.toContain('2 500')

    const other = buildRequestText(supplierOne)
    expect(other).not.toContain('Бета')
    expect(other).not.toContain('9 800')
    expect(other).not.toContain('Кофе')
  })

  it('shows the supplier’s own pack price only when it is known', () => {
    const text = buildRequestText(supplierTwo)
    expect(text).toContain(formatMoney(kzt(9800))!)
    expect(text).not.toMatch(/Сироп ванильный:[^\n]*цена по вашему прайсу/)
  })

  it('adds desired date, address and the overbuy reason', () => {
    const text = buildRequestText(supplierOne, { desiredDate: '2026-11-02', deliveryAddress: 'Алматы, ул. Демо, 1' })
    expect(text).toContain(`Желаемая дата поставки: ${formatDate('2026-11-02')}`)
    expect(text).toContain('Адрес доставки: Алматы, ул. Демо, 1')
    expect(text).toContain('лишние')
  })

  it('asks about every unconfirmed condition and about unknown prices', () => {
    const text = buildRequestText(supplierTwo)
    expect(text).toContain('Пожалуйста, уточните')
    expect(text).toContain('стоимость доставки')
    expect(text).toContain('цену за упаковку: Сироп ванильный')
    expect(text).toContain('наличие')
  })

  it('has no clarification block when everything is confirmed', () => {
    expect(buildRequestText(supplierOne)).not.toContain('Пожалуйста, уточните')
  })
})

describe('channelLinks', () => {
  it('builds links only for channels that exist', () => {
    expect(channelLinks({}, 'текст', 'тема')).toEqual({})
    expect(channelLinks({ whatsapp: null, phone: '', email: '  ' }, 'текст', 'тема')).toEqual({})
  })

  it('uses digits only for wa.me and encodes the text', () => {
    const links = channelLinks({ whatsapp: '+7 700 000-00-01' }, 'Привет мир', 'тема')
    expect(links.whatsapp).toBe(`https://wa.me/77000000001?text=${encodeURIComponent('Привет мир')}`)
    expect(links.phone).toBeUndefined()
    expect(links.email).toBeUndefined()
  })

  it('builds tel: and mailto: with subject and body', () => {
    const links = channelLinks({ phone: '+7 (700) 000-00-02', email: 'demo@example.com' }, 'строка 1\nстрока 2', 'Запрос: 1 & 2')
    expect(links.phone).toBe('tel:+77000000002')
    expect(links.email).toBe(`mailto:demo@example.com?subject=${encodeURIComponent('Запрос: 1 & 2')}&body=${encodeURIComponent('строка 1\nстрока 2')}`)
  })

  it('rejects malformed values instead of guessing', () => {
    expect(channelLinks({ whatsapp: '12', phone: 'abc', email: 'not-an-email' }, 't', 's')).toEqual({})
  })
})

describe('confirmationProgress', () => {
  it('counts only user-confirmed requests', () => {
    expect(confirmationProgress([
      { supplierName: 'A', status: 'confirmed_by_user' },
      { supplierName: 'B', status: 'awaiting_confirmation' },
    ])).toEqual({ confirmed: 1, total: 2 })
    expect(confirmationProgress([])).toEqual({ confirmed: 0, total: 0 })
  })
})

describe('import preview helpers', () => {
  const row = (patch: Partial<ImportRow>): ImportRow => ({
    id: 'r', line: 1, name: 'Молоко', unit: 'l', pack: '12 × 1 л', price: kzt(7200), priceBasis: 'pack', status: 'ok', ...patch,
  })

  it('publishes only fully OK rows', () => {
    const rows = [
      row({ id: 'ok' }),
      row({ id: 'warn', status: 'warning' }),
      row({ id: 'err', status: 'error' }),
    ]
    expect(publishableRows(rows).map(r => r.id)).toEqual(['ok'])
    expect(summarizeImport(rows)).toEqual({ ready: 1, review: 1, errors: 1, total: 3 })
  })

  it('downgrades an «ok» row with a missing price, name or price basis', () => {
    expect(effectiveRowStatus(row({ price: null }))).toBe('warning')
    expect(effectiveRowStatus(row({ name: null }))).toBe('warning')
    expect(effectiveRowStatus(row({ priceBasis: null }))).toBe('warning')
    expect(effectiveRowStatus(row({ price: { amount: '', currency: 'KZT' } }))).toBe('warning')
    expect(publishableRows([row({ price: null })])).toEqual([])
  })
})

describe('ruPluralForm', () => {
  it('picks the Russian form', () => {
    expect([1, 21, 101].map(ruPluralForm)).toEqual(['one', 'one', 'one'])
    expect([2, 3, 4, 22].map(ruPluralForm)).toEqual(['few', 'few', 'few', 'few'])
    expect([0, 5, 11, 12, 18].map(ruPluralForm)).toEqual(['many', 'many', 'many', 'many', 'many'])
  })
})
