import { describe, expect, it } from 'vitest'
import {
  googleEmbedUrl,
  googleLink,
  mapLinks,
  parseMapProviders,
  twogisLink,
  usableMapProviders,
  yandexEmbedUrl,
  yandexLink,
} from '~/utils/map-links'

const location = { lat: 43.238949, lng: 76.889709 }
const line = 'Алматы, ул. Абая, 10, офис 5'

describe('parseMapProviders', () => {
  it('keeps the configured order, drops unknown names and repeats', () => {
    expect(parseMapProviders('google, Yandex ,osm,google,twogis')).toEqual(['google', 'yandex', 'twogis'])
  })

  it('falls back to the default chain when nothing valid is configured', () => {
    expect(parseMapProviders('')).toEqual(['twogis', 'yandex', 'google'])
    expect(parseMapProviders(undefined)).toEqual(['twogis', 'yandex', 'google'])
    expect(parseMapProviders('osm,bing')).toEqual(['twogis', 'yandex', 'google'])
  })
})

describe('usableMapProviders', () => {
  const all = ['twogis', 'yandex', 'google'] as const

  it('uses 2GIS first when it has a key and a point', () => {
    expect(usableMapProviders({ providers: all, twogisKey: 'k', location })).toEqual(['twogis', 'yandex', 'google'])
  })

  it('skips 2GIS without a key', () => {
    expect(usableMapProviders({ providers: all, twogisKey: '', location })).toEqual(['yandex', 'google'])
    expect(usableMapProviders({ providers: all, twogisKey: '  ', location })).toEqual(['yandex', 'google'])
    expect(usableMapProviders({ providers: all, twogisKey: undefined, location })).toEqual(['yandex', 'google'])
  })

  it('skips 2GIS without a location', () => {
    expect(usableMapProviders({ providers: all, twogisKey: 'k', location: null })).toEqual(['yandex', 'google'])
  })

  it('respects a custom order', () => {
    expect(usableMapProviders({ providers: ['google'], twogisKey: 'k', location })).toEqual(['google'])
  })
})

describe('embed and link URLs', () => {
  it('puts lng,lat for Yandex and 2GIS and lat,lng for Google', () => {
    expect(yandexEmbedUrl(line, location)).toBe('https://yandex.kz/map-widget/v1/?ll=76.889709,43.238949&z=16&pt=76.889709,43.238949,pm2rdm')
    expect(googleEmbedUrl(line, location)).toBe('https://www.google.com/maps?q=43.238949,76.889709&z=16&output=embed')
    expect(twogisLink(line, location)).toBe('https://2gis.kz/almaty/geo/76.889709,43.238949')
    expect(yandexLink(line, location)).toBe('https://yandex.kz/maps/?pt=76.889709,43.238949&z=16&l=map')
    expect(googleLink(line, location)).toBe('https://www.google.com/maps/search/?api=1&query=43.238949,76.889709')
  })

  it('searches by the encoded address line without a point', () => {
    const encoded = encodeURIComponent(line)
    expect(yandexEmbedUrl(line, null)).toBe(`https://yandex.kz/map-widget/v1/?text=${encoded}&z=16`)
    expect(googleEmbedUrl(line, null)).toBe(`https://www.google.com/maps?q=${encoded}&z=16&output=embed`)
    expect(twogisLink(line, null)).toBe(`https://2gis.kz/almaty/search/${encoded}`)
    expect(yandexLink(line, null)).toBe(`https://yandex.kz/maps/?text=${encoded}`)
    expect(googleLink(line, null)).toBe(`https://www.google.com/maps/search/?api=1&query=${encoded}`)
  })

  it('encodes characters that would break the query', () => {
    expect(yandexEmbedUrl('10 #5', null)).toContain('text=10%20%235')
    expect(yandexEmbedUrl('a&b', null)).toContain('text=a%26b')
  })

  it('lists the three «open in» links in a fixed order', () => {
    expect(mapLinks(line, location).map(link => link.provider)).toEqual(['twogis', 'yandex', 'google'])
  })
})
