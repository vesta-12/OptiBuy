/**
 * D-37: supplier address on a map. Pure helpers without Nuxt: which map providers are usable, and the URLs
 * of the keyless embeds and the «open in…» links. Coordinate order differs by service: 2GIS and Yandex take
 * `lng,lat`, Google takes `lat,lng`.
 */
export type MapProvider = 'twogis' | 'yandex' | 'google'
export type MapLocation = { lat: number, lng: number }

export const MAP_PROVIDERS: readonly MapProvider[] = ['twogis', 'yandex', 'google']
export const DEFAULT_MAP_PROVIDERS = 'twogis,yandex,google'

const isProvider = (value: string): value is MapProvider => (MAP_PROVIDERS as readonly string[]).includes(value)

/** `NUXT_PUBLIC_MAP_PROVIDERS` → ordered list; unknown names and repeats are dropped, an empty result means the default. */
export const parseMapProviders = (raw: string | null | undefined): MapProvider[] => {
  const parse = (text: string): MapProvider[] => {
    const result: MapProvider[] = []
    for (const part of text.split(',')) {
      const name = part.trim().toLowerCase()
      if (isProvider(name) && !result.includes(name)) {
        result.push(name)
      }
    }
    return result
  }
  const parsed = parse(raw ?? '')
  return parsed.length > 0 ? parsed : parse(DEFAULT_MAP_PROVIDERS)
}

/**
 * Providers that can draw this address, in the configured order. 2GIS MapGL needs a key AND a point; the
 * Yandex and Google embeds are keyless and fall back to a search by the address line.
 */
export const usableMapProviders = (input: {
  providers: readonly MapProvider[]
  twogisKey: string | null | undefined
  location: MapLocation | null
}): MapProvider[] => input.providers.filter(provider => provider !== 'twogis' || (Boolean(input.twogisKey?.trim()) && input.location !== null))

const coordinate = (value: number): string => String(Number(value.toFixed(6)))
const lngLat = (location: MapLocation): string => `${coordinate(location.lng)},${coordinate(location.lat)}`
const latLng = (location: MapLocation): string => `${coordinate(location.lat)},${coordinate(location.lng)}`

export const yandexEmbedUrl = (line: string, location: MapLocation | null): string => (location
  ? `https://yandex.kz/map-widget/v1/?ll=${lngLat(location)}&z=16&pt=${lngLat(location)},pm2rdm`
  : `https://yandex.kz/map-widget/v1/?text=${encodeURIComponent(line)}&z=16`)

export const googleEmbedUrl = (line: string, location: MapLocation | null): string =>
  `https://www.google.com/maps?q=${location ? latLng(location) : encodeURIComponent(line)}&z=16&output=embed`

export const twogisLink = (line: string, location: MapLocation | null): string => (location
  ? `https://2gis.kz/almaty/geo/${lngLat(location)}`
  : `https://2gis.kz/almaty/search/${encodeURIComponent(line)}`)

export const yandexLink = (line: string, location: MapLocation | null): string => (location
  ? `https://yandex.kz/maps/?pt=${lngLat(location)}&z=16&l=map`
  : `https://yandex.kz/maps/?text=${encodeURIComponent(line)}`)

export const googleLink = (line: string, location: MapLocation | null): string =>
  `https://www.google.com/maps/search/?api=1&query=${location ? latLng(location) : encodeURIComponent(line)}`

export const mapLinks = (line: string, location: MapLocation | null): { provider: MapProvider, href: string }[] => [
  { provider: 'twogis', href: twogisLink(line, location) },
  { provider: 'yandex', href: yandexLink(line, location) },
  { provider: 'google', href: googleLink(line, location) },
]
