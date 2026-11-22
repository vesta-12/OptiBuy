import { describe, expect, it } from 'vitest'
import type { Address } from '../../app/utils/api-types'
import { buildAddressBody, effectiveAddress, hasChangedAddress, mapAddressError, noAddresses } from '../../app/utils/delivery-address'

const addr = (street: string, building = '1'): Address => ({ city: 'ALMATY', street, building, unit: null, comment: null, location: null })
const branch = addr('Абая', '10')
const parts = [{ supplierId: 's1', pickup: false }, { supplierId: 's2', pickup: false }, { supplierId: 's3', pickup: true }]

describe('effectiveAddress', () => {
  it('prefers the supplier, then the common one, then the branch', () => {
    const state = { all: addr('Общая'), bySupplier: { s1: addr('Своя') } }
    expect(effectiveAddress('s1', state, branch)).toMatchObject({ source: 'SUPPLIER', address: { street: 'Своя' } })
    expect(effectiveAddress('s2', state, branch)).toMatchObject({ source: 'ALL' })
    expect(effectiveAddress('s2', noAddresses(), branch)).toMatchObject({ source: 'BRANCH', address: branch })
  })
})

describe('buildAddressBody', () => {
  it('omits everything when nothing changed or equals the branch address', () => {
    expect(buildAddressBody(noAddresses(), branch, parts)).toEqual({})
    expect(buildAddressBody({ all: { ...branch, location: { lat: 1, lng: 2 } }, bySupplier: {} }, branch, parts)).toEqual({})
  })

  it('sends the common address and the supplier ones that differ from it, never for pickup or foreign suppliers', () => {
    const own = addr('Своя')
    const body = buildAddressBody({ all: addr('Общая'), bySupplier: { s1: own, s2: addr('Общая'), s3: own, s9: own } }, branch, parts)
    expect(body.deliveryAddress?.street).toBe('Общая')
    expect(body.supplierDeliveryAddresses).toEqual([{ supplierId: 's1', address: own }])
  })

  it('a supplier address equal to the branch still goes when the common one differs', () => {
    const body = buildAddressBody({ all: addr('Общая'), bySupplier: { s2: branch } }, branch, parts)
    expect(body.supplierDeliveryAddresses?.map(item => item.supplierId)).toEqual(['s2'])
  })
})

describe('hasChangedAddress / mapAddressError', () => {
  it('knows when a request carries another address; pickup does not count', () => {
    expect(hasChangedAddress(noAddresses(), branch, parts)).toBe(false)
    expect(hasChangedAddress({ all: addr('Общая'), bySupplier: {} }, branch, parts)).toBe(true)
    expect(hasChangedAddress({ all: addr('Общая'), bySupplier: {} }, branch, [{ supplierId: 's3', pickup: true }])).toBe(false)
  })

  it('maps server paths back to the form', () => {
    expect(mapAddressError('deliveryAddress.street', [])).toEqual({ target: { scope: 'ALL' }, field: 'street' })
    expect(mapAddressError('supplierDeliveryAddresses[1].address.building', ['s1', 's2'])).toEqual({ target: { scope: 'SUPPLIER', supplierId: 's2' }, field: 'building' })
    expect(mapAddressError('plan', [])).toBeNull()
  })
})
