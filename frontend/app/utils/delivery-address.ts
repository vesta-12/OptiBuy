/**
 * D-39: the delivery address chosen on the checkout screen. The branch address is the default; the cafe may replace it
 * for all suppliers at once or for a single supplier (precedence: supplier → all → branch). The addresses stay in the
 * page state and go into the checkout body only when they differ from the default; they are not part of the
 * calculation fingerprint. D-38: a pickup part has no delivery address. Pure helpers, no Nuxt.
 */
import type { Address } from './api-types'
import type { SupplierDeliveryAddress } from './api-types-procurement'

export type DeliveryAddresses = {
  /** «Изменить адрес для всех»; `null` — not changed. */
  all: Address | null
  /** «Другой адрес для этого поставщика», by supplier id. */
  bySupplier: Record<string, Address>
}

export const noAddresses = (): DeliveryAddresses => ({ all: null, bySupplier: {} })

const norm = (value: string | null | undefined): string => (value ?? '').trim()

/** Same place as typed: the coordinates are the server's business and are ignored. */
export const sameAddress = (a: Address, b: Address): boolean =>
  a.city === b.city && norm(a.street) === norm(b.street) && norm(a.building) === norm(b.building)
  && norm(a.unit) === norm(b.unit) && norm(a.comment) === norm(b.comment)

export type AddressSource = 'SUPPLIER' | 'ALL' | 'BRANCH'

/** The address the supplier's request will carry: the supplier's own → the common one → the branch's. */
export const effectiveAddress = (
  supplierId: string,
  addresses: DeliveryAddresses,
  branch: Address,
): { address: Address, source: AddressSource } => {
  const own = addresses.bySupplier[supplierId]
  if (own) {
    return { address: own, source: 'SUPPLIER' }
  }
  return addresses.all ? { address: addresses.all, source: 'ALL' } : { address: branch, source: 'BRANCH' }
}

export type CheckoutPart = { supplierId: string, pickup: boolean }

export type AddressBody = {
  deliveryAddress?: Address
  supplierDeliveryAddresses?: SupplierDeliveryAddress[]
}

/**
 * What goes into the checkout request: only the addresses that differ from the default, only for suppliers of the
 * chosen plan and never for pickup. Nothing changed → an empty object (the keys are omitted, not sent as null).
 */
export const buildAddressBody = (addresses: DeliveryAddresses, branch: Address, parts: readonly CheckoutPart[]): AddressBody => {
  const body: AddressBody = {}
  const common = addresses.all && !sameAddress(addresses.all, branch) ? addresses.all : null
  if (common) {
    body.deliveryAddress = common
  }
  const base = common ?? branch
  const own: SupplierDeliveryAddress[] = parts.flatMap((part) => {
    const address = addresses.bySupplier[part.supplierId]
    return !part.pickup && address && !sameAddress(address, base) ? [{ supplierId: part.supplierId, address }] : []
  })
  if (own.length > 0) {
    body.supplierDeliveryAddresses = own
  }
  return body
}

/** Whether any request will carry an address other than the branch's (drives the note about the delivery cost). */
export const hasChangedAddress = (addresses: DeliveryAddresses, branch: Address, parts: readonly CheckoutPart[]): boolean =>
  parts.some(part => !part.pickup && !sameAddress(effectiveAddress(part.supplierId, addresses, branch).address, branch))

export type AddressErrorTarget = { scope: 'ALL' } | { scope: 'SUPPLIER', supplierId: string }

/**
 * Server field path → the form it belongs to and the field there: `deliveryAddress.street` → «all» form, `street`;
 * `supplierDeliveryAddresses[0].address.building` → the form of the 0th sent supplier, `building`. Other paths: `null`.
 */
export const mapAddressError = (
  path: string,
  sentSupplierIds: readonly string[],
): { target: AddressErrorTarget, field: string } | null => {
  const all = /^deliveryAddress\.(.+)$/.exec(path)
  if (all) {
    return { target: { scope: 'ALL' }, field: all[1]! }
  }
  const own = /^supplierDeliveryAddresses\[(\d+)]\.address\.(.+)$/.exec(path)
  const supplierId = own ? sentSupplierIds[Number(own[1])] : undefined
  return own && supplierId ? { target: { scope: 'SUPPLIER', supplierId }, field: own[2]! } : null
}
