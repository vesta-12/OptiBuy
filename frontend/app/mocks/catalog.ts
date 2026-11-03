/**
 * Synthetic catalog for page mockups (taken from the approved prototype screens-part1, demo: true).
 * Suppliers, brands, prices and dates are invented and are NOT market data. Real screens read
 * docs/api/03-catalog.md. Unknown facts stay `null`/'unknown' — never 0, «бесплатно» or «в наличии».
 */
import type { OfferSummary, PackSpec, ProductView, SupplierSummary } from '~/utils/catalog-view'
import type { MoneyValue, QuantityUnit } from '~/utils/format'
import type { IconName } from '~/utils/icons'
import type { AvailabilityStatus, PriceStatus } from '~/utils/status'

/** Fixed date of the demo price lists: demo data must not pretend to be fresh. */
export const DEMO_DATE = '2026-10-28T09:00:00Z'

const kzt = (amount: number): MoneyValue => ({ amount, currency: 'KZT' })

export type DemoCategory = { id: string, name: string, icon: IconName }

export const demoCategories: DemoCategory[] = [
  { id: 'dairy', name: 'Молочные продукты', icon: 'milk' },
  { id: 'coffee', name: 'Кофе и чай', icon: 'coffee' },
  { id: 'syrup', name: 'Сиропы и напитки', icon: 'spark' },
  { id: 'bakery', name: 'Выпечка', icon: 'heart' },
  { id: 'packaging', name: 'Упаковка', icon: 'package' },
  { id: 'cleaning', name: 'Для чистоты', icon: 'shield' },
]

export type DemoSupplier = SupplierSummary & {
  letter: string
  description: string
  /** Chosen by the cafe («Мой поставщик» is the cafe's choice, not a reliability badge). */
  mine: boolean
  verification: 'verified' | 'unverified'
}

export const demoSuppliers: DemoSupplier[] = [
  {
    id: 'sup-a',
    letter: 'A',
    name: 'Поставщик A',
    description: 'Молочные продукты и бакалея',
    categories: ['Молочные продукты', 'Кофе и чай', 'Упаковка'],
    deliveryZone: 'Алмалинский, Медеуский районы',
    deliveryTerms: 'Доставка 2 500 ₸ на заказ, на следующий день',
    minOrder: kzt(10000),
    deliveryStatus: 'known',
    deliveryCost: kzt(2500),
    contacts: [{ channel: 'whatsapp', value: '+7 700 000 00 11' }, { channel: 'phone', value: '+7 700 000 00 11' }],
    origin: 'claimed',
    source: 'Демонстрационный прайс',
    updatedAt: DEMO_DATE,
    mine: true,
    verification: 'verified',
  },
  {
    id: 'sup-b',
    letter: 'B',
    name: 'Поставщик B',
    description: 'Продукты и напитки для кафе',
    categories: ['Молочные продукты', 'Сиропы и напитки', 'Выпечка'],
    deliveryZone: 'Алматы',
    minOrder: kzt(12000),
    deliveryStatus: 'needs_clarification',
    deliveryCost: null,
    contacts: [{ channel: 'email', value: 'sales-b@example.test' }],
    origin: 'found_in_sources',
    source: 'Открытый прайс из источников',
    updatedAt: DEMO_DATE,
    mine: false,
    verification: 'unverified',
  },
  {
    id: 'sup-c',
    letter: 'C',
    name: 'Поставщик C',
    description: 'Ингредиенты и упаковка',
    categories: ['Упаковка', 'Для чистоты', 'Молочные продукты'],
    deliveryZone: 'Весь город',
    deliveryTerms: 'Бесплатно по условиям демопрайса',
    minOrder: kzt(15000),
    deliveryStatus: 'free_confirmed',
    deliveryCost: null,
    contacts: [{ channel: 'whatsapp', value: '+7 700 000 00 33' }, { channel: 'email', value: 'c@example.test' }],
    origin: 'claimed',
    source: 'Личный демопрайс · только ваше кафе',
    updatedAt: DEMO_DATE,
    mine: true,
    verification: 'verified',
  },
]

export type DemoProduct = ProductView & {
  categoryId: string
  /** Unit of the cafe's need (л, кг, шт). */
  unit: QuantityUnit
  subtitle: string
  description: string
  specs: [term: string, value: string][]
  /** Sensible starting quantity for the quick «add» control. */
  defaultQuantity: number
}

const product = (p: Omit<DemoProduct, 'characteristics'> & { characteristics?: string[] }): DemoProduct => p

export const demoProducts: DemoProduct[] = [
  product({ id: 'milk', name: 'Молоко 3,2%', brand: 'Daily', categoryId: 'dairy', category: 'Молочные продукты', unit: 'l', subtitle: 'Пастеризованное · 1 л', characteristics: ['3,2%', 'Пастеризованное'], defaultQuantity: 12, description: 'Для этой позиции фиксируем бренд, жирность и объём. Предложения с другой жирностью или брендом не подменяют выбранный товар.', specs: [['Бренд', 'Daily — демо'], ['Жирность', '3,2%'], ['Объём единицы', '1 л'], ['Единица потребности', 'Литр']] }),
  product({ id: 'coffee', name: 'Кофе в зёрнах', brand: 'Roast Lab', categoryId: 'coffee', category: 'Кофе и чай', unit: 'kg', subtitle: 'Espresso Blend · 1 кг', characteristics: ['Espresso Blend'], defaultQuantity: 2, description: 'Обжарка под эспрессо. Сорт и обжарка — существенные характеристики.', specs: [['Бренд', 'Roast Lab — демо'], ['Смесь', 'Espresso Blend'], ['Фасовка', '1 кг']] }),
  product({ id: 'syrup', name: 'Сироп ванильный', brand: 'Flavor', categoryId: 'syrup', category: 'Сиропы и напитки', unit: 'l', subtitle: 'Ваниль · 1 л', characteristics: ['Ваниль'], defaultQuantity: 2, description: 'Вкус и бренд фиксируются для позиции.', specs: [['Бренд', 'Flavor — демо'], ['Вкус', 'Ваниль'], ['Объём', '1 л']] }),
  product({ id: 'cups', name: 'Стаканы бумажные', brand: 'Paper Co.', categoryId: 'packaging', category: 'Упаковка', unit: 'pcs', subtitle: 'Крафт · 350 мл', characteristics: ['350 мл', 'Крафт'], defaultQuantity: 100, description: 'Объём стакана важен для совместимости с крышками.', specs: [['Объём', '350 мл'], ['Цвет', 'Крафт']] }),
  product({ id: 'pastry', name: 'Круассан сливочный', brand: 'Bakery House', categoryId: 'bakery', category: 'Выпечка', unit: 'pcs', subtitle: 'Без начинки · 70 г', characteristics: ['70 г'], defaultQuantity: 12, description: 'Заморозка, без начинки.', specs: [['Вес', '70 г'], ['Начинка', 'Без начинки']] }),
  product({ id: 'cream', name: 'Сливки 10%', brand: 'Daily', categoryId: 'dairy', category: 'Молочные продукты', unit: 'l', subtitle: 'Ультрапастеризованные · 1 л', characteristics: ['10%'], defaultQuantity: 6, description: 'Жирность — существенная характеристика.', specs: [['Жирность', '10%'], ['Объём', '1 л']] }),
  product({ id: 'water', name: 'Вода питьевая', brand: 'Aqua', categoryId: 'syrup', category: 'Сиропы и напитки', unit: 'pcs', subtitle: 'Бутыль · 19 л', characteristics: ['19 л'], defaultQuantity: 2, description: 'Бутыль 19 л.', specs: [['Объём', '19 л']] }),
  product({ id: 'lids', name: 'Крышки для стаканов', brand: 'Paper Co.', categoryId: 'packaging', category: 'Упаковка', unit: 'pcs', subtitle: 'Белые · 90 мм', characteristics: ['90 мм'], defaultQuantity: 100, description: 'Диаметр должен совпадать со стаканом.', specs: [['Диаметр', '90 мм']] }),
  product({ id: 'cleaner', name: 'Средство для посуды', brand: 'Clean', categoryId: 'cleaning', category: 'Для чистоты', unit: 'l', subtitle: 'Канистра · 5 л', characteristics: ['5 л'], defaultQuantity: 5, description: 'Концентрат.', specs: [['Объём', '5 л']] }),
  product({ id: 'sugar', name: 'Сахар белый', brand: 'Pantry', categoryId: 'coffee', category: 'Кофе и чай', unit: 'kg', subtitle: 'Мелкокристаллический · 1 кг', characteristics: ['1 кг'], defaultQuantity: 5, description: 'Фасовка 1 кг.', specs: [['Фасовка', '1 кг']] }),
  product({ id: 'container', name: 'Контейнер бумажный', brand: 'Paper Co.', categoryId: 'packaging', category: 'Упаковка', unit: 'pcs', subtitle: 'С крышкой · 750 мл', characteristics: ['750 мл'], defaultQuantity: 50, description: 'Предложений пока нет: позицию можно сохранить в потребности как незакрытую.', specs: [['Объём', '750 мл']] }),
  product({ id: 'tea', name: 'Чай чёрный', brand: 'Leaf', categoryId: 'coffee', category: 'Кофе и чай', unit: 'kg', subtitle: 'Листовой · 250 г', characteristics: ['250 г'], defaultQuantity: 1, description: 'Листовой.', specs: [['Фасовка', '250 г']] }),
]

export type DemoOffer = {
  id: string
  productId: string
  supplierId: string
  pack: PackSpec
  /** Price of ONE pack; null = unknown. */
  packPrice: MoneyValue | null
  priceStatus: PriceStatus
  availability: AvailabilityStatus
  /** Personal price list of this cafe (C-05): visible only to it. */
  private: boolean
  updatedAt: string
  source: string
}

type OfferSeed = [supplierId: string, packPrice: number | null, count: number, size: number, availability?: AvailabilityStatus, priv?: boolean]

const OFFER_SEEDS: Record<string, OfferSeed[]> = {
  milk: [['sup-a', 7200, 12, 1, 'confirmed'], ['sup-b', 3900, 6, 1, 'unknown'], ['sup-c', 7560, 12, 1, 'confirmed', true]],
  coffee: [['sup-a', 8900, 1, 1, 'confirmed'], ['sup-b', 9434, 1, 1, 'unknown']],
  syrup: [['sup-a', 4200, 1, 1, 'confirmed'], ['sup-b', null, 1, 1, 'unknown']],
  cups: [['sup-a', 2250, 50, 1, 'confirmed'], ['sup-c', 2385, 50, 1, 'confirmed']],
  pastry: [['sup-b', 2520, 6, 1, 'unknown'], ['sup-a', 2671, 6, 1, 'absent']],
  cream: [['sup-a', 7200, 6, 1, 'confirmed'], ['sup-b', 7632, 6, 1, 'unknown']],
  water: [['sup-a', 1200, 1, 1, 'confirmed'], ['sup-b', 1272, 1, 1, 'unknown']],
  lids: [['sup-a', 2000, 100, 1, 'confirmed'], ['sup-c', 2120, 100, 1, 'confirmed']],
  cleaner: [['sup-c', 3200, 1, 5, 'confirmed'], ['sup-a', 3392, 1, 5, 'unknown']],
  sugar: [['sup-a', 4800, 10, 1, 'confirmed'], ['sup-b', 5088, 10, 1, 'unknown']],
  container: [],
  tea: [['sup-a', 1450, 1, 0.25, 'confirmed'], ['sup-b', 1537, 1, 0.25, 'unknown']],
}

export const demoOffers: DemoOffer[] = demoProducts.flatMap(p =>
  (OFFER_SEEDS[p.id] ?? []).map(([supplierId, price, count, size, availability = 'unknown', priv = false], index) => ({
    id: `${p.id}-${supplierId}-${index}`,
    productId: p.id,
    supplierId,
    pack: { count, size, unit: p.unit },
    packPrice: price === null ? null : kzt(price),
    priceStatus: price === null ? 'unknown' : priv ? 'confirmed_by_supplier' : 'from_source',
    availability,
    private: priv,
    updatedAt: DEMO_DATE,
    source: priv ? 'Личный демопрайс · только ваше кафе' : 'Демонстрационный прайс',
  })),
)

export const productById = (id: string): DemoProduct | undefined => demoProducts.find(p => p.id === id)
export const supplierById = (id: string): DemoSupplier | undefined => demoSuppliers.find(s => s.id === id)
export const offersForProduct = (productId: string): DemoOffer[] => demoOffers.filter(o => o.productId === productId)
export const offersForSupplier = (supplierId: string): DemoOffer[] => demoOffers.filter(o => o.supplierId === supplierId)

/** Price of one base unit (л, кг, шт) or null when the pack price is unknown. */
export const unitPriceOf = (offer: DemoOffer): MoneyValue | null => {
  if (!offer.packPrice) {
    return null
  }
  const volume = offer.pack.count * offer.pack.size
  return kzt(Math.round(Number(offer.packPrice.amount) / volume))
}

/**
 * What a catalog card shows: the count of offers and the lowest KNOWN unit price («от …»).
 * Offers with an unknown price are counted but never priced as 0.
 */
export const offerSummaryFor = (productId: string): OfferSummary => {
  const offers = offersForProduct(productId)
  const priced = offers.filter(o => o.packPrice !== null)
  const cheapest = [...priced].sort((a, b) => Number(unitPriceOf(a)!.amount) - Number(unitPriceOf(b)!.amount))[0]
  return {
    offersCount: offers.length,
    pack: cheapest?.pack,
    packPrice: cheapest?.packPrice ?? null,
    unitPrice: cheapest ? unitPriceOf(cheapest) : null,
    unit: productById(productId)?.unit,
    priceStatus: cheapest?.priceStatus ?? 'unknown',
    priceSource: cheapest?.source,
    priceUpdatedAt: cheapest?.updatedAt,
    availability: cheapest?.availability ?? 'unknown',
  }
}
