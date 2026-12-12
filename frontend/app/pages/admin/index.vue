<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'

/**
 * /admin — the operator's start page on the real API (D-42): what waits for a decision, taken from the list totals
 * (`size=1`), each tile leads to the filtered list. A count that failed to load shows «—», never 0.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
useHead({ title: () => t('admin.overview.title') })
useOperatorGuard()
const api = useAdminApi()

type Tile = { key: string, icon: IconName, tone: StatusTone, to: string, count: number | null }

const total = async (load: () => Promise<{ totalElements: number }>): Promise<number | null> => {
  try {
    return (await load()).totalElements
  }
  catch {
    return null
  }
}

const loadCounts = async (): Promise<Tile[]> => {
  const [applications, cafes, suppliers, products, noPrice, noAvailability, unmatched] = await Promise.all([
    total(() => api.applications.list({ status: 'NEW', size: 1 })),
    total(() => api.accounts.list({ kind: 'CAFE', size: 1 })),
    total(() => api.suppliers.list({ size: 1 })),
    total(() => api.products.list({ reviewStatus: 'UNREVIEWED', size: 1 })),
    total(() => api.offers.list({ problem: 'PRICE_UNKNOWN', size: 1 })),
    total(() => api.offers.list({ problem: 'AVAILABILITY_UNKNOWN', size: 1 })),
    total(() => api.offers.list({ problem: 'UNMATCHED', size: 1 })),
  ])
  return [
    { key: 'applications', icon: 'clipboard', tone: 'warn', to: '/admin/applications?status=NEW', count: applications },
    { key: 'cafes', icon: 'coffee', tone: 'info', to: '/admin/accounts?kind=CAFE', count: cafes },
    { key: 'suppliers', icon: 'store', tone: 'info', to: '/admin/suppliers', count: suppliers },
    { key: 'products', icon: 'shield', tone: 'warn', to: '/admin/moderation', count: products },
    { key: 'noPrice', icon: 'circlealert', tone: 'error', to: '/admin/offers?problem=PRICE_UNKNOWN', count: noPrice },
    { key: 'noAvailability', icon: 'circlealert', tone: 'error', to: '/admin/offers?problem=AVAILABILITY_UNKNOWN', count: noAvailability },
    { key: 'unmatched', icon: 'compare', tone: 'warn', to: '/admin/offers?problem=UNMATCHED', count: unmatched },
  ]
}

const counts = useRemote(loadCounts, [])
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.overview.title')"
      :description="$t('admin.overview.description')"
    />
    <div class="flex min-w-0 flex-col gap-6">
      <OAlert
        v-if="counts.error.value"
        tone="error"
        :title="$t('admin.common.errorTitle')"
      >
        {{ $t('admin.overview.errorText') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="counts.refresh()"
          >
            {{ $t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>
      <div
        v-if="counts.pending.value && !counts.data.value"
        class="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3"
        aria-busy="true"
      >
        <OSkeleton
          v-for="index in 6"
          :key="index"
          shape="block"
          height="7rem"
        />
        <p
          class="sr-only"
          role="status"
        >
          {{ $t('common.loading') }}
        </p>
      </div>
      <ul
        v-else-if="counts.data.value"
        class="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3"
      >
        <li
          v-for="tile in counts.data.value"
          :key="tile.key"
          class="min-w-0"
        >
          <OStatCard
            :label="$t(`admin.overview.tiles.${tile.key}`)"
            :hint="$t(`admin.overview.hints.${tile.key}`)"
            :value="tile.count"
            :icon="tile.icon"
            :tone="tile.count ? tile.tone : 'neutral'"
            :to="tile.to"
          />
        </li>
      </ul>
      <p class="text-xs text-muted">
        {{ $t('admin.overview.privacy') }}
      </p>
    </div>
  </div>
</template>
