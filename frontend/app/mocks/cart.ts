/**
 * In-memory demo draft purchase shared by the mockup pages (catalog → cart → compare).
 * Real code: docs/api/04-procurement.md (`/carts`), saved on the server, one source of truth
 * across devices (C-12). Here it lives in `useState` and resets on reload.
 */
import type { QuantityUnit } from '~/utils/format'
import type { PurchaseStatus } from '~/utils/status'
import { productById } from './catalog'

export type DemoCartItem = {
  id: string
  /** null for a custom position that is not in the catalog (C-03). */
  productId: string | null
  name: string
  quantity: number
  unit: QuantityUnit
  requiredBrand: string | null
  /** Off by default (C-06, C-08). */
  allowAnalogs: boolean
  allowOverbuy: boolean
  note: string | null
}

export type DemoCartConstraints = {
  deliveryDate: string | null
  supplierMode: 'any' | 'mine' | 'selected'
  selectedSupplierIds: string[]
  maxSuppliers: number | null
}

export type DemoCart = {
  id: string
  title: string
  status: PurchaseStatus
  items: DemoCartItem[]
  constraints: DemoCartConstraints
  updatedAt: string
}

export const DEMO_CART_ID = 'cart-next-shift'

const seedCart = (): DemoCart => ({
  id: DEMO_CART_ID,
  title: 'Закупка на следующую смену',
  status: 'draft',
  items: [
    { id: 'it-milk', productId: 'milk', name: 'Молоко 3,2%', quantity: 20, unit: 'l', requiredBrand: 'Daily', allowAnalogs: false, allowOverbuy: true, note: null },
    { id: 'it-syrup', productId: 'syrup', name: 'Сироп ванильный', quantity: 2, unit: 'l', requiredBrand: null, allowAnalogs: false, allowOverbuy: false, note: null },
    { id: 'it-cups', productId: 'cups', name: 'Стаканы бумажные', quantity: 500, unit: 'pcs', requiredBrand: null, allowAnalogs: true, allowOverbuy: true, note: null },
  ],
  constraints: { deliveryDate: null, supplierMode: 'any', selectedSupplierIds: [], maxSuppliers: null },
  updatedAt: '2026-11-03T08:30:00Z',
})

export const useDemoCart = () => {
  const cart = useState<DemoCart>('demo-cart', seedCart)

  /** Any change after a calculation makes the old result stale (C-02, C-06). */
  const touch = () => {
    if (cart.value.status === 'calculated') {
      cart.value.status = 'recalculation_required'
    }
    cart.value.updatedAt = new Date().toISOString()
  }

  const itemForProduct = (productId: string) => cart.value.items.find(item => item.productId === productId)

  /** Adding a product that is already in the cart changes its quantity instead of duplicating it. */
  const setProductQuantity = (productId: string, quantity: number) => {
    const existing = itemForProduct(productId)
    if (existing) {
      existing.quantity = quantity
    }
    else {
      const product = productById(productId)
      if (!product) {
        return
      }
      cart.value.items.push({
        id: `it-${productId}`, productId, name: product.name, quantity, unit: product.unit,
        requiredBrand: null, allowAnalogs: false, allowOverbuy: false, note: null,
      })
    }
    touch()
  }

  const addCustom = (name: string, quantity: number, unit: QuantityUnit, note: string | null) => {
    cart.value.items.push({
      id: `it-custom-${Date.now()}`, productId: null, name, quantity, unit,
      requiredBrand: null, allowAnalogs: false, allowOverbuy: false, note,
    })
    touch()
  }

  const updateItem = (id: string, patch: Partial<Omit<DemoCartItem, 'id' | 'productId'>>) => {
    const item = cart.value.items.find(i => i.id === id)
    if (item) {
      Object.assign(item, patch)
      touch()
    }
  }

  const removeItem = (id: string) => {
    cart.value.items = cart.value.items.filter(item => item.id !== id)
    touch()
  }

  const setConstraints = (patch: Partial<DemoCartConstraints>) => {
    Object.assign(cart.value.constraints, patch)
    touch()
  }

  const markCalculated = () => {
    cart.value.status = 'calculated'
  }

  const reset = () => {
    cart.value = seedCart()
  }

  const itemsCount = computed(() => cart.value.items.length)

  return { cart, itemsCount, itemForProduct, setProductQuantity, addCustom, updateItem, removeItem, setConstraints, markCalculated, reset }
}
