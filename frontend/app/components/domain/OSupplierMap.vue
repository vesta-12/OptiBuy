<script setup lang="ts">
import {
  googleEmbedUrl,
  mapLinks,
  parseMapProviders,
  usableMapProviders,
  yandexEmbedUrl,
  type MapLocation,
} from '~/utils/map-links'

/**
 * D-37: where a supplier is (C-09). The first usable provider of `public.mapProviders` draws the map:
 * 2GIS MapGL (needs `public.twogisMapKey` and a point; any load error falls through), then the keyless
 * Yandex and Google embeds, which search by the address line when there is no point. Client-only; a skeleton
 * holds the place. Under the map, links open the same place in each service. Opening a link sends nothing.
 * `providers` / `twogisKey` override the runtime config (tests, showcase).
 */
const props = defineProps<{
  line: string
  location: MapLocation | null
  /** Supplier name: the map's accessible name. */
  title: string
  providers?: string
  twogisKey?: string
}>()

const { t } = useI18n()
const config = useRuntimeConfig()

const twogisFailed = ref(false)
const twogisKey = computed(() => props.twogisKey ?? String(config.public.twogisMapKey ?? ''))
const chain = computed(() => usableMapProviders({
  providers: parseMapProviders(props.providers ?? String(config.public.mapProviders ?? '')),
  twogisKey: twogisKey.value,
  location: props.location,
}).filter(provider => provider !== 'twogis' || !twogisFailed.value))
const active = computed(() => chain.value[0] ?? null)

const mapTitle = computed(() => t('ui.supplierMap.title', { line: props.line }))
const iframeSrc = computed(() => {
  if (active.value === 'yandex') {
    return yandexEmbedUrl(props.line, props.location)
  }
  return active.value === 'google' ? googleEmbedUrl(props.line, props.location) : null
})
const links = computed(() => mapLinks(props.line, props.location).map(link => ({
  ...link,
  label: t(`ui.supplierMap.open.${link.provider}`),
})))

/* ------------------------------------------------------------------ 2GIS MapGL */

type MapGlMap = { destroy: () => void }
type MapGl = {
  Map: new (element: HTMLElement, options: { center: [number, number], zoom: number, key: string }) => MapGlMap
  Marker: new (map: MapGlMap, options: { coordinates: [number, number] }) => { destroy: () => void }
}

const MAPGL_SRC = 'https://mapgl.2gis.com/api/js/v1'
let mapglPromise: Promise<MapGl> | null = null

const loadMapGl = (): Promise<MapGl> => {
  const existing = (window as unknown as { mapgl?: MapGl }).mapgl
  if (existing) {
    return Promise.resolve(existing)
  }
  mapglPromise ??= new Promise<MapGl>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = MAPGL_SRC
    script.async = true
    script.onload = () => {
      const loaded = (window as unknown as { mapgl?: MapGl }).mapgl
      if (loaded) {
        resolve(loaded)
      }
      else {
        reject(new Error('MapGL did not initialise'))
      }
    }
    script.onerror = () => reject(new Error('MapGL failed to load'))
    document.head.append(script)
  }).catch((error: unknown) => {
    mapglPromise = null
    throw error
  })
  return mapglPromise
}

const container = ref<HTMLElement | null>(null)
let map: MapGlMap | null = null
let marker: { destroy: () => void } | null = null
let generation = 0

const destroyMap = () => {
  generation += 1
  try {
    marker?.destroy()
    map?.destroy()
  }
  catch {
    // The map is gone with its container anyway.
  }
  marker = null
  map = null
}

const mountMap = async () => {
  const element = container.value
  const point = props.location
  if (!element || !point) {
    return
  }
  const mine = ++generation
  try {
    const mapgl = await loadMapGl()
    if (mine !== generation || container.value !== element) {
      return
    }
    const center: [number, number] = [point.lng, point.lat]
    map = new mapgl.Map(element, { center, zoom: 16, key: twogisKey.value })
    marker = new mapgl.Marker(map, { coordinates: center })
  }
  catch {
    if (mine === generation) {
      destroyMap()
      twogisFailed.value = true
    }
  }
}

watch(
  [active, container, () => props.location?.lat, () => props.location?.lng],
  ([provider, element]) => {
    destroyMap()
    if (provider === 'twogis' && element) {
      mountMap()
    }
  },
  { flush: 'post' },
)
onBeforeUnmount(destroyMap)
</script>

<template>
  <div class="flex min-w-0 flex-col gap-3">
    <div
      class="relative aspect-4/3 w-full overflow-hidden rounded-component bg-mint md:aspect-16/9"
      data-test="map-frame"
    >
      <ClientOnly>
        <div
          v-if="active === 'twogis'"
          ref="container"
          role="region"
          :aria-label="mapTitle"
          class="absolute inset-0"
          data-provider="twogis"
        />
        <iframe
          v-else-if="iframeSrc"
          :key="iframeSrc"
          :src="iframeSrc"
          :title="mapTitle"
          :data-provider="active"
          loading="lazy"
          referrerpolicy="no-referrer-when-downgrade"
          class="absolute inset-0 size-full border-0"
        />
        <p
          v-else
          class="absolute inset-0 grid place-items-center p-4 text-center text-sm text-muted"
        >
          {{ $t('ui.supplierMap.unavailable') }}
        </p>
        <template #fallback>
          <OSkeleton
            shape="block"
            width="100%"
            height="100%"
            class="absolute inset-0"
          />
        </template>
      </ClientOnly>
    </div>
    <ul
      class="m-0 flex list-none flex-wrap gap-2 p-0"
      :aria-label="$t('ui.supplierMap.linksLabel', { name: title })"
    >
      <li
        v-for="link in links"
        :key="link.provider"
      >
        <OButton
          variant="tonal"
          size="sm"
          icon-left="external"
          :href="link.href"
          target="_blank"
          rel="noopener noreferrer"
        >
          {{ link.label }}
        </OButton>
      </li>
    </ul>
  </div>
</template>
