<script setup lang="ts">
import { ALL, auditActionLabel, filterValue, withAll } from '~/utils/admin-view'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/audit (D-42): the journal of service actions, newest first, filtered by the kind of entity. Phones, e-mails
 * and passwords are never in it, only the names of the changed fields.
 */
definePageMeta({ layout: 'admin' })

const { t, te } = useI18n()
useHead({ title: () => t('admin.audit.title') })
useOperatorGuard()
const api = useAdminApi()

const ENTITY_TYPES = ['APPLICATION', 'ACCOUNT', 'ORGANIZATION', 'SUPPLIER', 'PRODUCT', 'OFFER', 'SETTINGS'] as const
const list = useAdminList(
  query => api.audit.list({ entityType: filterValue(query.entityType), page: query.page, size: query.size }),
  { q: '', entityType: ALL },
)
const entityOptions = computed(() => withAll(t('admin.audit.allEntities'), ENTITY_TYPES.map(value => ({ value, label: t(`admin.audit.entities.${value}`) }))))
const columns = computed(() => [
  { key: 'at', label: t('admin.audit.columns.at') },
  { key: 'actor', label: t('admin.audit.columns.actor') },
  { key: 'action', label: t('admin.audit.columns.action') },
  { key: 'entityLabel', label: t('admin.audit.columns.entity') },
  { key: 'details', label: t('admin.audit.columns.details') },
])
const entityName = (type: string): string => (te(`admin.audit.entities.${type}`) ? t(`admin.audit.entities.${type}`) : type)
const detailsText = (details: Record<string, unknown>): string => Object.keys(details ?? {}).join(', ')
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.audit.title')"
      :description="$t('admin.audit.description')"
    />
    <div class="flex min-w-0 flex-col gap-5">
      <div class="max-w-sm">
        <OSelect
          v-model="list.filters.entityType"
          :label="$t('admin.audit.entityLabel')"
          :options="entityOptions"
        />
      </div>
      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.audit.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        :empty-title="$t('admin.audit.emptyTitle')"
        :empty-description="$t('admin.audit.emptyDescription')"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-at="{ row }">
          <span class="whitespace-nowrap">{{ formatDateTime(row.at) }}</span>
        </template>
        <template #cell-actor="{ row }">
          {{ row.actor?.displayName ?? $t('admin.audit.system') }}
        </template>
        <template #cell-action="{ row }">
          {{ auditActionLabel(row.action, t, te) }}
        </template>
        <template #cell-entityLabel="{ row }">
          <span class="wrap-break-word">{{ entityName(row.entityType) }}<template v-if="row.entityLabel"> · {{ row.entityLabel }}</template></span>
        </template>
        <template #cell-details="{ row }">
          <span class="text-xs wrap-break-word text-muted">{{ detailsText(row.details) || '—' }}</span>
        </template>
      </OAdminList>
    </div>
  </div>
</template>
