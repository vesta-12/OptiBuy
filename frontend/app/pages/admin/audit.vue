<script setup lang="ts">
import { auditEntityIcon, dayOf, formatStamp, useAdminData, type AdminAuditEntry, type AuditEntityType } from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { SelectOption } from '~/utils/forms'

/**
 * /admin/audit (F-OPS-06) — who changed what and when. Read-only: entries are never edited.
 * Every decision on the other admin screens appends an entry here during the session.
 * Contract note: docs/api/08-admin.md gives this endpoint to PLATFORM_ADMIN; the mockup opens it
 * to the operator so reviewers can see it.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
useHead({ title: () => t('admin.audit.title') })

const state = useDemoViewState()
const { auditLog } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const ALL = 'all'
const PAGE_SIZE = 10
const ENTITY_TYPES: AuditEntityType[] = ['PRODUCT', 'CATEGORY', 'REFERENCE', 'SUPPLIER', 'VERIFICATION', 'DOCUMENT', 'MATCH', 'IMPORT']

const actorFilter = ref<string | null>(ALL)
const entityFilter = ref<string | null>(ALL)
const from = ref('')
const to = ref('')
const page = ref(0)

const actorOptions = computed<SelectOption[]>(() => {
  const seen = new Map<string, string>()
  for (const entry of auditLog.value) {
    seen.set(entry.actor.id, entry.actor.displayName)
  }
  return [
    { value: ALL, label: t('admin.audit.allActors') },
    ...[...seen].map(([value, label]) => ({ value, label })),
  ]
})
const entityOptions = computed<SelectOption[]>(() => [
  { value: ALL, label: t('admin.audit.allEntities') },
  ...ENTITY_TYPES.map(type => ({ value: type, label: t(`admin.audit.entities.${type}`) })),
])

const periodError = computed(() => (from.value && to.value && from.value > to.value ? t('admin.audit.periodError') : ''))

const filtered = computed<AdminAuditEntry[]>(() => {
  if (state.value === 'empty') {
    return []
  }
  return auditLog.value.filter((entry) => {
    const day = dayOf(entry.at)
    return (actorFilter.value === ALL || entry.actor.id === actorFilter.value)
      && (entityFilter.value === ALL || entry.entityType === entityFilter.value)
      && (!from.value || day >= from.value)
      && (!to.value || day <= to.value)
  })
})

const rows = computed(() => filtered.value.slice(page.value * PAGE_SIZE, (page.value + 1) * PAGE_SIZE))

watch([actorFilter, entityFilter, from, to], () => {
  page.value = 0
})

type FilterChip = { id: 'actor' | 'entity' | 'from' | 'to', label: string }

const chips = computed<FilterChip[]>(() => {
  const list: FilterChip[] = []
  if (actorFilter.value !== ALL) {
    const name = actorOptions.value.find(option => option.value === actorFilter.value)?.label ?? ''
    list.push({ id: 'actor', label: t('admin.audit.chips.actor', { name }) })
  }
  if (entityFilter.value !== ALL) {
    list.push({ id: 'entity', label: t('admin.audit.chips.entity', { name: t(`admin.audit.entities.${entityFilter.value}`) }) })
  }
  if (from.value) {
    list.push({ id: 'from', label: t('admin.audit.chips.from', { date: from.value.split('-').reverse().join('.') }) })
  }
  if (to.value) {
    list.push({ id: 'to', label: t('admin.audit.chips.to', { date: to.value.split('-').reverse().join('.') }) })
  }
  return list
})

const clearFilter = (id: FilterChip['id']) => {
  if (id === 'actor') {
    actorFilter.value = ALL
  }
  else if (id === 'entity') {
    entityFilter.value = ALL
  }
  else if (id === 'from') {
    from.value = ''
  }
  else {
    to.value = ''
  }
}

const resetFilters = () => {
  actorFilter.value = ALL
  entityFilter.value = ALL
  from.value = ''
  to.value = ''
}

const columns = computed(() => [
  { key: 'at', label: t('admin.audit.columns.at'), class: 'whitespace-nowrap' },
  { key: 'actor', label: t('admin.audit.columns.actor') },
  { key: 'action', label: t('admin.audit.columns.action') },
  { key: 'entity', label: t('admin.audit.columns.entity') },
  { key: 'details', label: t('admin.audit.columns.details') },
])

const detailText = (entry: AdminAuditEntry) =>
  entry.details.key ? t(`admin.audit.details.${entry.details.key}`, entry.details.params) : null
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.audit.eyebrow')"
      :title="t('admin.audit.title')"
      :description="t('admin.audit.description')"
    />

    <div class="flex flex-col gap-4">
      <OAlert
        tone="info"
        icon="lock"
      >
        {{ t('admin.audit.roleNote') }}
      </OAlert>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.audit.errorText') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else>
        <OCard>
          <h2 class="text-sm font-semibold text-ink">
            {{ t('admin.audit.filtersTitle') }}
          </h2>
          <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-4">
            <OSelect
              v-model="actorFilter"
              :label="t('admin.audit.actorLabel')"
              :options="actorOptions"
            />
            <OSelect
              v-model="entityFilter"
              :label="t('admin.audit.entityLabel')"
              :options="entityOptions"
            />
            <OInput
              v-model="from"
              type="date"
              :label="t('admin.audit.fromLabel')"
            />
            <OInput
              v-model="to"
              type="date"
              :label="t('admin.audit.toLabel')"
              :error="periodError"
            />
          </div>
          <div
            v-if="chips.length"
            class="flex flex-wrap items-center gap-2"
            role="group"
            :aria-label="t('admin.audit.activeFilters')"
          >
            <OChip
              v-for="chip in chips"
              :key="chip.id"
              removable
              :remove-label="t('admin.common.removeFilter', { name: chip.label })"
              @remove="clearFilter(chip.id)"
            >
              {{ chip.label }}
            </OChip>
            <OButton
              variant="ghost"
              size="sm"
              @click="resetFilters"
            >
              {{ t('admin.common.resetFilters') }}
            </OButton>
          </div>
        </OCard>

        <div
          v-if="state === 'loading'"
          aria-busy="true"
        >
          <OTable
            class="hidden @3xl:block"
            loading
            :loading-rows="6"
            :columns="columns"
            :rows="[]"
            :row-key="(row: AdminAuditEntry) => row.id"
            :caption="t('admin.audit.caption')"
          />
          <div class="flex flex-col gap-3 @3xl:hidden">
            <OSkeleton
              v-for="index in 4"
              :key="index"
              shape="block"
              height="6rem"
            />
            <p
              class="sr-only"
              role="status"
            >
              {{ $t('common.loading') }}
            </p>
          </div>
        </div>

        <OEmptyState
          v-else-if="filtered.length === 0"
          :kind="chips.length ? 'nothing-found' : 'no-data'"
          :title="chips.length ? t('admin.audit.noMatchTitle') : t('admin.audit.emptyTitle')"
          :description="chips.length ? t('admin.audit.noMatchText') : t('admin.audit.emptyText')"
        >
          <template
            v-if="chips.length"
            #actions
          >
            <OButton
              variant="secondary"
              @click="resetFilters"
            >
              {{ t('admin.common.resetFilters') }}
            </OButton>
          </template>
        </OEmptyState>

        <template v-else>
          <p
            class="text-sm text-muted"
            aria-live="polite"
          >
            {{ t('admin.audit.total', { count: filtered.length }) }}
          </p>

          <OTable
            class="hidden @3xl:block"
            :columns="columns"
            :rows="rows"
            :row-key="(row: AdminAuditEntry) => row.id"
            :caption="t('admin.audit.caption')"
          >
            <template #cell-at="{ row }">
              <time
                :datetime="row.at"
                class="whitespace-nowrap tabular-nums"
              >{{ formatStamp(row.at) }}</time>
            </template>
            <template #cell-actor="{ row }">
              <span class="flex items-center gap-2">
                <OAvatar
                  :name="row.actor.displayName"
                  size="sm"
                />
                <span class="min-w-0">
                  <span class="block font-medium">{{ row.actor.displayName }}</span>
                  <span class="block text-xs text-muted">{{ t(`admin.audit.roles.${row.actor.role}`) }}</span>
                </span>
              </span>
            </template>
            <template #cell-action="{ row }">
              <span class="font-medium">{{ t(`admin.audit.actions.${row.action}`) }}</span>
            </template>
            <template #cell-entity="{ row }">
              <span class="flex flex-col items-start gap-1">
                <OBadge
                  size="sm"
                  :icon="auditEntityIcon[row.entityType]"
                >
                  {{ t(`admin.audit.entities.${row.entityType}`) }}
                </OBadge>
                <span class="wrap-break-word">{{ row.entityLabel }}</span>
              </span>
            </template>
            <template #cell-details="{ row }">
              <span
                v-if="detailText(row) || row.details.note"
                class="flex max-w-sm flex-col gap-0.5"
              >
                <span v-if="detailText(row)">{{ detailText(row) }}</span>
                <span
                  v-if="row.details.note"
                  class="text-muted"
                >«{{ row.details.note }}»</span>
              </span>
              <span
                v-else
                class="text-muted"
              >—<span class="sr-only">{{ t('admin.audit.noDetails') }}</span></span>
            </template>
          </OTable>

          <ul class="flex flex-col gap-3 @3xl:hidden">
            <OCard
              v-for="entry in rows"
              :key="entry.id"
              as="li"
            >
              <template #header>
                <div class="flex min-w-0 items-center gap-2">
                  <OAvatar
                    :name="entry.actor.displayName"
                    size="sm"
                  />
                  <div class="min-w-0">
                    <p class="text-sm font-medium wrap-break-word text-ink">
                      {{ entry.actor.displayName }}
                    </p>
                    <p class="text-xs text-muted">
                      <time :datetime="entry.at">{{ formatStamp(entry.at) }}</time>
                    </p>
                  </div>
                </div>
              </template>
              <h3 class="text-sm font-semibold text-ink">
                {{ t(`admin.audit.actions.${entry.action}`) }}
              </h3>
              <div class="flex flex-wrap items-center gap-2">
                <OBadge
                  size="sm"
                  :icon="auditEntityIcon[entry.entityType]"
                >
                  {{ t(`admin.audit.entities.${entry.entityType}`) }}
                </OBadge>
                <span class="min-w-0 text-sm wrap-break-word text-ink">{{ entry.entityLabel }}</span>
              </div>
              <p
                v-if="detailText(entry)"
                class="text-xs text-muted"
              >
                {{ detailText(entry) }}
              </p>
              <p
                v-if="entry.details.note"
                class="text-xs text-muted"
              >
                «{{ entry.details.note }}»
              </p>
            </OCard>
          </ul>

          <OPagination
            v-model:page="page"
            :size="PAGE_SIZE"
            :total-elements="filtered.length"
          />
        </template>
      </template>
    </div>
  </div>
</template>
