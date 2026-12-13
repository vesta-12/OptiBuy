import { describe, expect, it } from 'vitest'
import { swStrategy } from '../../app/utils/sw-routing'
import { buildServiceWorker } from '../../server/utils/sw-source'

describe('swStrategy (D-41)', () => {
  it.each([
    ['/api/me', 'GET', 'cors', true, 'network'],
    ['/api/catalog/offers', 'GET', 'same-origin', true, 'network'],
    ['/api/me', 'GET', 'navigate', true, 'network'],
    ['/api', 'GET', 'navigate', true, 'network'],
    ['/api/orders', 'POST', 'cors', true, 'network'],
    ['/_nuxt/entry.abc.js', 'POST', 'cors', true, 'network'],
    ['/_nuxt/entry.abc.js', 'GET', 'cors', false, 'network'],
    ['/cart', 'GET', 'navigate', true, 'navigate'],
    ['/', 'GET', 'navigate', true, 'navigate'],
    ['/cart', 'GET', 'cors', true, 'network'],
    ['/_nuxt/entry.abc.js', 'GET', 'no-cors', true, 'cache-first'],
    ['/_fonts/onest.woff2', 'GET', 'cors', true, 'cache-first'],
    ['/icons/icon-192.png', 'GET', 'no-cors', true, 'stale-while-revalidate'],
    ['/brand/OptiBuy_App_Icon.svg', 'GET', 'no-cors', true, 'stale-while-revalidate'],
    ['/product-images/milk.jpg', 'GET', 'no-cors', true, 'stale-while-revalidate'],
    ['/banners/home-wide.webp', 'GET', 'no-cors', true, 'stale-while-revalidate'],
    ['/manifest.webmanifest', 'GET', 'cors', true, 'stale-while-revalidate'],
    ['/sw.js', 'GET', 'same-origin', true, 'network'],
    ['/offline.html', 'GET', 'same-origin', true, 'network'],
  ] as const)('%s %s (%s, sameOrigin=%s) -> %s', (path, method, mode, sameOrigin, expected) => {
    expect(swStrategy(path, method, mode, sameOrigin)).toBe(expected)
  })
})

describe('buildServiceWorker', () => {
  const source = buildServiceWorker('test123')

  it('is valid JavaScript with the build id in the cache name', () => {
    expect(() => new Function(source)).not.toThrow()
    expect(source).toContain('optibuy-static-test123')
  })

  it('embeds the routing function as plain JavaScript that behaves like the original', () => {
    const embedded = new Function(`${source.slice(source.indexOf('const swStrategy'), source.indexOf('self.addEventListener'))}; return swStrategy`)()
    expect(embedded('/api/me', 'GET', 'navigate', true)).toBe('network')
    expect(embedded('/cart', 'GET', 'navigate', true)).toBe('navigate')
    expect(embedded('/_nuxt/a.js', 'GET', 'cors', true)).toBe('cache-first')
  })

  it('never mentions /api outside the routing decision', () => {
    const afterRouting = source.slice(source.indexOf('self.addEventListener'))
    expect(afterRouting).not.toContain('/api')
    expect(afterRouting).not.toContain('text/html')
  })
})

describe('swStrategy and the landing (D-42)', () => {
  it('never stores the landing page or any HTML: navigations go to the network', () => {
    expect(swStrategy('/', 'GET', 'navigate', true)).toBe('navigate')
    expect(swStrategy('/welcome', 'GET', 'navigate', true)).toBe('navigate')
    expect(swStrategy('/landing/styles.css', 'GET', 'no-cors', true)).toBe('network')
  })
})
