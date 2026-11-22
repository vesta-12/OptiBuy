import { describe, expect, it } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSupplierMap from '~/components/domain/OSupplierMap.vue'

const line = 'Алматы, ул. Абая, 10, офис 5'
const location = { lat: 43.238949, lng: 76.889709 }

type Props = { line?: string, location?: typeof location | null, providers?: string, twogisKey?: string }
const mountMap = async (props: Props = {}) => {
  const wrapper = await mountSuspended(OSupplierMap, { props: { line, location, title: 'Поставщик A', ...props } })
  await flushPromises()
  return wrapper
}

describe('OSupplierMap', () => {
  it('draws the Yandex widget at the point when 2GIS has no key', async () => {
    const wrapper = await mountMap({ providers: 'twogis,yandex,google', twogisKey: '' })
    const frame = wrapper.find('iframe')
    expect(frame.attributes('src')).toBe('https://yandex.kz/map-widget/v1/?ll=76.889709,43.238949&z=16&pt=76.889709,43.238949,pm2rdm')
    expect(frame.attributes('data-provider')).toBe('yandex')
    expect(frame.attributes('loading')).toBe('lazy')
    expect(frame.attributes('referrerpolicy')).toBe('no-referrer-when-downgrade')
    expect(frame.attributes('title')).toBe(`Карта: ${line}`)
  })

  it('searches by the address line when there is no point', async () => {
    const wrapper = await mountMap({ location: null, providers: 'twogis,yandex,google', twogisKey: 'key' })
    expect(wrapper.find('iframe').attributes('src')).toBe(`https://yandex.kz/map-widget/v1/?text=${encodeURIComponent(line)}&z=16`)
  })

  it('uses Google when the providers are set to google only', async () => {
    const wrapper = await mountMap({ providers: 'google' })
    const frame = wrapper.find('iframe')
    expect(frame.attributes('src')).toBe('https://www.google.com/maps?q=43.238949,76.889709&z=16&output=embed')
    expect(frame.attributes('data-provider')).toBe('google')
  })

  it('offers the three «open in» links in a new tab without opener', async () => {
    const wrapper = await mountMap({ providers: 'yandex' })
    const links = wrapper.findAll('a')
    expect(links.map(link => link.text())).toEqual(['Открыть в 2ГИС', 'Открыть в Яндекс Картах', 'Открыть в Google Maps'])
    expect(links.map(link => link.attributes('href'))).toEqual([
      'https://2gis.kz/almaty/geo/76.889709,43.238949',
      'https://yandex.kz/maps/?pt=76.889709,43.238949&z=16&l=map',
      'https://www.google.com/maps/search/?api=1&query=43.238949,76.889709',
    ])
    for (const link of links) {
      expect(link.attributes('target')).toBe('_blank')
      expect(link.attributes('rel')).toBe('noopener noreferrer')
    }
  })

  it('links search by the encoded line without a point', async () => {
    const wrapper = await mountMap({ location: null, providers: 'yandex' })
    expect(wrapper.findAll('a')[0]!.attributes('href')).toBe(`https://2gis.kz/almaty/search/${encodeURIComponent(line)}`)
  })

  it('draws 2GIS MapGL at the point with a marker when it is usable, and destroys it on unmount', async () => {
    const calls: string[] = []
    const fake = {
      Map: class {
        constructor(_element: HTMLElement, options: { center: [number, number], zoom: number, key: string }) {
          calls.push(`map ${options.center.join(',')} z${options.zoom} key=${options.key}`)
        }

        destroy() { calls.push('map destroyed') }
      },
      Marker: class {
        constructor(_map: unknown, options: { coordinates: [number, number] }) {
          calls.push(`marker ${options.coordinates.join(',')}`)
        }

        destroy() { calls.push('marker destroyed') }
      },
    }
    ;(window as unknown as { mapgl?: unknown }).mapgl = fake
    try {
      const wrapper = await mountMap({ providers: 'twogis,yandex', twogisKey: 'key' })
      expect(wrapper.find('[data-provider="twogis"]').exists()).toBe(true)
      expect(wrapper.find('iframe').exists()).toBe(false)
      expect(calls).toEqual(['map 76.889709,43.238949 z16 key=key', 'marker 76.889709,43.238949'])
      wrapper.unmount()
      expect(calls).toContain('map destroyed')
    }
    finally {
      delete (window as unknown as { mapgl?: unknown }).mapgl
    }
  })

  it('falls through to Yandex when MapGL throws', async () => {
    ;(window as unknown as { mapgl?: unknown }).mapgl = {
      Map: function MapThatThrows() {
        throw new Error('boom')
      },
      Marker: function MarkerNeverReached() {},
    }
    try {
      const wrapper = await mountMap({ providers: 'twogis,yandex', twogisKey: 'key' })
      await flushPromises()
      expect(wrapper.find('[data-provider="twogis"]').exists()).toBe(false)
      expect(wrapper.find('iframe').attributes('data-provider')).toBe('yandex')
    }
    finally {
      delete (window as unknown as { mapgl?: unknown }).mapgl
    }
  })
})
