<script setup lang="ts">
import { ALL, triState, withAll } from '~/utils/admin-view'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/suppliers (D-42): every supplier profile, published or not, test data included (marked «тестовые данные»).
 * Filters: search, published, test data. A row opens the profile editor.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
useHead({ title: () => t('admin.suppliers.title') })
useOperatorGuard()
const api = useAdminApi()

const list = useAdminList(
  query => api.suppliers.list({
    q: query.q, published: triState(query.published), demo: triState(query.demo), sort: 'name', page: query.page, size: query.size,
  }),
  { q: '', published: ALL, demo: ALL },
)
const yesNo = (label: string) => withAll(label, [
  { value: 'YES', label: t('admin.common.yes') },
  { value: 'NO', label: t('admin.common.no') },
])
const publishedOptions = computed(() => yesNo(t('admin.suppliers.allPublished')))
const demoOptions = computed(() => yesNo(t('admin.suppliers.allDemo')))
const columns = computed(() => [
  { key: 'name', label: t('admin.suppliers.columns.name') },
  { key: 'legalName', label: t('admin.suppliers.columns.legal') },
  { key: 'verificationStatus', label: t('admin.suppliers.columns.verification') },
  { key: 'publishedAt', label: t('admin.suppliers.columns.published') },
  { key: 'updatedAt', label: t('admin.suppliers.columns.updated') },
])
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.suppliers.title')"
      :description="$t('admin.suppliers.description')"
    />
    <div class="flex min-w-0 flex-col gap-5">
      <div class="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-3">
        <OInput
          v-model="list.filters.q"
          type="search"
          icon-left="search"
          clearable
          :label="$t('admin.common.search')"
          :placeholder="$t('admin.suppliers.searchPlaceholder')"
        />
        <OSelect
          v-model="list.filters.published"
          :label="$t('admin.suppliers.publishedLabel')"
          :options="publishedOptions"
        />
        <OSelect
          v-model="list.filters.demo"
          :label="$t('admin.suppliers.demoLabel')"
          :options="demoOptions"
        />
      </div>
      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.suppliers.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-name="{ row }">
          <div class="flex min-w-0 flex-col items-start gap-1">
            <NuxtLink
              :to="`/admin/suppliers/${row.id}`"
              class="font-semibold wrap-break-word text-action underline-offset-2 hover:underline"
            >
              {{ row.name }}
            </NuxtLink>
            <OBadge
              v-if="row.isDemo"
              size="sm"
              icon="spark"
            >
              {{ $t('admin.common.demo') }}
            </OBadge>
          </div>
        </template>
        <template #cell-legalName="{ row }">
          <span class="wrap-break-word">{{ row.legalName ?? '—' }}</span>
          <span
            v-if="row.bin"
            class="block text-xs text-muted"
          >{{ $t('admin.suppliers.binValue', { bin: row.bin }) }}</span>
        </template>
        <template #cell-verificationStatus="{ row }">
          <OBadge
            :tone="row.verificationStatus === 'VERIFIED' ? 'success' : row.verificationStatus === 'REJECTED' ? 'error' : 'neutral'"
            size="sm"
          >
            {{ $t(`admin.suppliers.verification.${row.verificationStatus}`) }}
          </OBadge>
        </template>
        <template #cell-publishedAt="{ row }">
          <OBadge
            :tone="row.publishedAt ? 'success' : 'neutral'"
            size="sm"
          >
            {{ row.publishedAt ? $t('admin.suppliers.published') : $t('admin.suppliers.hidden') }}
          </OBadge>
        </template>
        <template #cell-updatedAt="{ row }">
          {{ formatDateTime(row.updatedAt) }}
        </template>
      </OAdminList>
    </div>
  </div>
</template>
