/**
 * Delivery zones of Almaty for the branch form: `GET /api/reference/delivery-zones` (docs/api/02-reference.md).
 * The names come in the language of the request, so the list is reloaded when the language changes.
 * An empty list is a real answer (the directory is not filled): the form then leaves the zone unknown,
 * which the product treats as "calculation not allowed", never as "free delivery".
 */
import type { DeliveryZone } from '~/utils/api-types'

export const useDeliveryZones = () => {
  const api = useApi()
  const { $i18n: { locale } } = useNuxtApp()
  const zones = useState<DeliveryZone[]>('optibuy:delivery-zones', () => [])
  const loadedFor = useState<string | null>('optibuy:delivery-zones-locale', () => null)

  const load = async (): Promise<void> => {
    if (loadedFor.value === locale.value) {
      return
    }
    zones.value = await api<DeliveryZone[]>('/api/reference/delivery-zones')
    loadedFor.value = locale.value
  }

  const options = computed(() => zones.value.map(zone => ({ value: zone.id, label: zone.name })))

  return { zones, options, load }
}
