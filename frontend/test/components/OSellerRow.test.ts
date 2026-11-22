import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSellerRow from '~/components/domain/OSellerRow.vue'
import type { Offer } from '~/utils/api-types-catalog'
import known from '../../../docs/api/fixtures/catalog/offer-detail.json'

const offer = (supplierAddress: Offer['supplierAddress']): Offer => ({ ...(known.body as unknown as Offer), supplierAddress })
const mountRow = (value: Offer) => mountSuspended(OSellerRow, { props: { offer: value, quantity: 0 } })

describe('OSellerRow supplier address (D-37)', () => {
  it('shows the address line under the offer name', async () => {
    const wrapper = await mountRow(offer({ line: 'Алматы, ул. Абая, 10, офис 5', comment: null, location: null }))
    const block = wrapper.find('[data-test="supplier-address"]')
    expect(block.exists()).toBe(true)
    expect(block.text()).toBe('Алматы, ул. Абая, 10, офис 5')
    expect(block.find('svg').exists()).toBe(true)
  })

  it('shows nothing when the supplier gave no address', async () => {
    const wrapper = await mountRow(offer(null))
    expect(wrapper.find('[data-test="supplier-address"]').exists()).toBe(false)
  })
})
