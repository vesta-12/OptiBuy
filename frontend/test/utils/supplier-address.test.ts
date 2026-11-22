import { describe, expect, it } from 'vitest'
import {
  addressFormToAddress,
  addressLine,
  addressPatch,
  addressSchema,
  addressToForm,
  emptyAddressForm,
  isBlankAddress,
  mapAddressErrorField,
} from '~/utils/supplier-address'

const messages = { streetRequired: 'street', buildingRequired: 'building', max: 'max', commentMax: 'comment' }

describe('supplier address form', () => {
  it('builds the PATCH address: Almaty, trimmed, empty optional fields as null, no location', () => {
    expect(addressPatch({ street: ' ул. Абая ', building: '10', unit: ' ', comment: '' })).toEqual({
      address: { city: 'ALMATY', street: 'ул. Абая', building: '10', unit: null, comment: null, location: null },
    })
    expect(addressFormToAddress({ street: 'Абая', building: '10', unit: 'офис 5', comment: 'вход со двора' })).toMatchObject({
      unit: 'офис 5',
      comment: 'вход со двора',
    })
  })

  it('clears the address with null', () => {
    expect(addressPatch(null)).toEqual({ address: null })
  })

  it('does not carry the old point over: the server looks it up for the new street', () => {
    const form = addressToForm({ city: 'ALMATY', street: 'Абая', building: '10', unit: null, comment: null, location: { lat: 1, lng: 2 } })
    expect(addressFormToAddress(form).location).toBeNull()
  })

  it('fills the form from an address and blank from null', () => {
    expect(addressToForm(null)).toEqual(emptyAddressForm())
    expect(addressToForm({ city: 'ALMATY', street: 'Абая', building: '10', unit: '5', comment: 'вход', location: null }))
      .toEqual({ street: 'Абая', building: '10', unit: '5', comment: 'вход' })
  })

  it('detects a blank form', () => {
    expect(isBlankAddress(emptyAddressForm())).toBe(true)
    expect(isBlankAddress({ street: ' ', building: '', unit: '', comment: '' })).toBe(true)
    expect(isBlankAddress({ street: '', building: '', unit: '', comment: 'x' })).toBe(false)
  })

  it('requires street and building', () => {
    const schema = addressSchema(messages)
    const result = schema.safeParse(emptyAddressForm())
    expect(result.success).toBe(false)
    expect(result.error?.issues.map(issue => issue.message)).toEqual(['street', 'building'])
    expect(schema.safeParse({ street: 'Абая', building: '10', unit: '', comment: '' }).success).toBe(true)
  })

  it('maps server field paths onto form fields', () => {
    expect(mapAddressErrorField('address.street')).toBe('street')
    expect(mapAddressErrorField('address.location')).toBe('location')
    expect(mapAddressErrorField('version')).toBe('version')
  })

  it('joins a preview line without empty parts', () => {
    const address = { city: 'ALMATY' as const, street: 'Абая', building: '10', unit: null, comment: null, location: null }
    expect(addressLine(address, 'Алматы')).toBe('Алматы, Абая, 10')
    expect(addressLine({ ...address, unit: 'офис 5' }, 'Алматы')).toBe('Алматы, Абая, 10, офис 5')
  })
})
