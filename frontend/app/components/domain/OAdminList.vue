<script setup lang="ts" generic="T">
import type { ApiError } from '~/utils/api-client'
import type { TableColumn } from '~/components/ui/OTable.vue'

/**
 * List of an admin screen with its states: loading, error (with «Повторить»), empty, and the rows. From `md` up the rows
 * are a table, below that every row is a card (the first column is the heading, the rest are label/value pairs) so
 * nothing needs a sideways scroll on a phone. Cells come from the slots `#cell-<key>="{ row }"`; `#actions="{ row }"`
 * adds the buttons of a row. Paging is 0-based like the API.
 */
const props = withDefaults(defineProps<{
  columns: TableColumn[]
  rows: T[]
  rowKey: (row: T) => string
  caption: string
  loading?: boolean
  error?: ApiError | null
  page?: number
  size?: number
  total?: number
  emptyTitle?: string
  emptyDescription?: string
}>(), {
  loading: false,
  error: null,
  page: 0,
  size: 20,
  total: 0,
  emptyTitle: undefined,
  emptyDescription: undefined,
})

const emit = defineEmits<{ 'retry': [], 'update:page': [page: number] }>()

defineSlots<{
  actions?: (props: { row: T }) => unknown
  [cell: `cell-${string}`]: (props: { row: T, column: TableColumn }) => unknown
}>()

const first = computed(() => props.columns[0]!)
const rest = computed(() => props.columns.slice(1))
const firstLoad = computed(() => props.loading && props.rows.length === 0)
const hasActions = computed(() => Boolean(useSlots().actions))
const allColumns = computed<TableColumn[]>(() => (hasActions.value ? [...props.columns, { key: '__actions', label: '', align: 'end' }] : props.columns))
</script>

<template>
  <div class="flex min-w-0 flex-col gap-4">
    <div
      v-if="firstLoad"
      class="flex flex-col gap-3"
      aria-busy="true"
    >
      <OSkeleton
        v-for="index in 4"
        :key="index"
        shape="block"
        height="4.5rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>
    <OAlert
      v-else-if="props.error"
      tone="error"
      :title="$t('admin.common.errorTitle')"
    >
      {{ props.error.status === 0 ? $t('errors.network') : $t('admin.common.listError') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="emit('retry')"
        >
          {{ $t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>
    <OEmptyState
      v-else-if="props.rows.length === 0"
      kind="nothing-found"
      :title="props.emptyTitle ?? $t('admin.common.emptyTitle')"
      :description="props.emptyDescription ?? $t('admin.common.emptyDescription')"
    />
    <template v-else>
      <p
        class="text-sm text-muted"
        role="status"
      >
        {{ $t('admin.common.total', { count: props.total }) }}
      </p>
      <div
        class="hidden md:block"
        :aria-busy="props.loading || undefined"
      >
        <OTable
          :columns="allColumns"
          :rows="props.rows"
          :row-key="props.rowKey"
          :caption="props.caption"
        >
          <template
            v-for="column in props.columns"
            :key="column.key"
            #[`cell-${column.key}`]="slotProps"
          >
            <slot
              :name="`cell-${column.key}`"
              v-bind="slotProps"
            >
              {{ (slotProps.row as Record<string, unknown>)[column.key] }}
            </slot>
          </template>
          <template
            v-if="hasActions"
            #cell-__actions="{ row }"
          >
            <div class="flex flex-wrap justify-end gap-2">
              <slot
                name="actions"
                :row="row"
              />
            </div>
          </template>
        </OTable>
      </div>
      <ul
        class="flex flex-col gap-3 md:hidden"
        :aria-label="props.caption"
        :aria-busy="props.loading || undefined"
      >
        <li
          v-for="row in props.rows"
          :key="props.rowKey(row)"
          class="min-w-0"
        >
          <OCard as="article">
            <div class="min-w-0 text-sm font-semibold wrap-break-word text-ink">
              <slot
                :name="`cell-${first.key}`"
                :row="row"
                :column="first"
              >
                {{ (row as Record<string, unknown>)[first.key] }}
              </slot>
            </div>
            <dl class="grid grid-cols-1 gap-2 text-sm">
              <div
                v-for="column in rest"
                :key="column.key"
                class="flex min-w-0 flex-col"
              >
                <dt class="text-xs text-muted">
                  {{ column.label }}
                </dt>
                <dd class="min-w-0 wrap-break-word text-ink">
                  <slot
                    :name="`cell-${column.key}`"
                    :row="row"
                    :column="column"
                  >
                    {{ (row as Record<string, unknown>)[column.key] }}
                  </slot>
                </dd>
              </div>
            </dl>
            <div
              v-if="hasActions"
              class="flex flex-wrap gap-2"
            >
              <slot
                name="actions"
                :row="row"
              />
            </div>
          </OCard>
        </li>
      </ul>
      <OPagination
        v-if="props.total > props.size"
        :page="props.page"
        :size="props.size"
        :total-elements="props.total"
        @update:page="emit('update:page', $event)"
      />
    </template>
  </div>
</template>
