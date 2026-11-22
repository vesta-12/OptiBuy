/**
 * D-37: the supplier's address form ↔ the API `Address` (docs/api/01-identity.md, 06-supplier.md). Pure helpers
 * shared by onboarding and the cabinet. The city is always Almaty; `location` is never sent from the form,
 * so the server looks the point up again for the street the user typed (a stale point would be wrong).
 */
import { z } from 'zod'
import type { Address } from './api-types'
import type { SupplierProfilePatch } from './api-types-supplier'

export type AddressFormValues = { street: string, building: string, unit: string, comment: string }

export const emptyAddressForm = (): AddressFormValues => ({ street: '', building: '', unit: '', comment: '' })

export const addressToForm = (address: Address | null | undefined): AddressFormValues => (address
  ? { street: address.street, building: address.building, unit: address.unit ?? '', comment: address.comment ?? '' }
  : emptyAddressForm())

export const addressFormToAddress = (values: AddressFormValues): Address => ({
  city: 'ALMATY',
  street: values.street.trim(),
  building: values.building.trim(),
  unit: values.unit.trim() || null,
  comment: values.comment.trim() || null,
  location: null,
})

/** Body of `PATCH …/supplier/profile`; `version` is added by the API call. `null` values clear the address. */
export const addressPatch = (values: AddressFormValues | null): SupplierProfilePatch => ({
  address: values === null ? null : addressFormToAddress(values),
})

/** Nothing typed in any field: the supplier cleared the address. */
export const isBlankAddress = (values: AddressFormValues): boolean =>
  !values.street.trim() && !values.building.trim() && !values.unit.trim() && !values.comment.trim()

export type AddressMessages = { streetRequired: string, buildingRequired: string, max: string, commentMax: string }

export const addressSchema = (messages: AddressMessages) => z.object({
  street: z.string().trim().min(1, messages.streetRequired).max(200, messages.max),
  building: z.string().trim().min(1, messages.buildingRequired).max(50, messages.max),
  unit: z.string().trim().max(50, messages.max),
  comment: z.string().max(500, messages.commentMax),
})

/** Server field paths `address.street` → form field `street` (other paths stay as they are). */
export const mapAddressErrorField = (field: string): string => (field.startsWith('address.') ? field.slice('address.'.length) : field)

/** A preview line for the cabinet («Алматы, Абая, 10, офис 5»); cafes get the server's own `line` in the request language. */
export const addressLine = (address: Address, cityName: string): string =>
  [cityName, address.street, address.building, address.unit].map(part => part?.trim()).filter(Boolean).join(', ')
