<script setup lang="ts" generic="T">
/**
 * Data table. Cells are rendered through named slots `#cell-<key>="{ row, column }"`;
 * without a slot the raw value of `row[key]` is shown and a missing value is shown as
 * «Неизвестно» — never as 0. `loading` shows skeleton rows, `#empty` replaces the empty text.
 * On narrow screens the table scrolls horizontally inside a focusable region (keyboard scroll).
 */
export type TableColumn = {
  key: string
  label: string
  align?: 'start' | 'end' | 'center'
  /** Extra classes for the header and body cells of this column (widths, nowrap…). */
  class?: string
}

const props = withDefaults(defineProps<{
  columns: TableColumn[]
  rows: T[]
  rowKey: (row: T) => string
  /** Accessible title of the table (visually hidden). */
  caption: string
  loading?: boolean
  /** Number of skeleton rows while loading. */
  loadingRows?: number
}>(), {
  loading: false,
  loadingRows: 4,
})

defineSlots<{
  empty?: () => unknown
  [cell: `cell-${string}`]: (props: { row: T, column: TableColumn }) => unknown
}>()

const captionId = useId()

const alignClass = {
  start: 'text-start',
  end: 'text-end',
  center: 'text-center',
} as const

const rawValue = (row: T, key: string): unknown =>
  typeof row === 'object' && row !== null ? (row as Record<string, unknown>)[key] : undefined

const isMissing = (value: unknown) => value === null || value === undefined || value === ''
</script>

<template>
  <div
    role="region"
    :aria-labelledby="captionId"
    tabindex="0"
    class="overflow-x-auto rounded-component border border-line bg-surface"
  >
    <table
      class="w-full min-w-max border-collapse text-sm"
      :aria-busy="props.loading ? 'true' : undefined"
    >
      <caption
        :id="captionId"
        class="sr-only"
      >
        {{ props.caption }}
      </caption>
      <thead>
        <tr class="bg-canvas">
          <th
            v-for="column in props.columns"
            :key="column.key"
            scope="col"
            class="px-4 py-3 text-xs font-semibold whitespace-nowrap text-muted"
            :class="[alignClass[column.align ?? 'start'], column.class]"
          >
            {{ column.label }}
          </th>
        </tr>
      </thead>
      <tbody>
        <template v-if="props.loading">
          <tr
            v-for="index in props.loadingRows"
            :key="`skeleton-${index}`"
            class="border-t border-line"
            aria-hidden="true"
          >
            <td
              v-for="column in props.columns"
              :key="column.key"
              class="px-4 py-4"
            >
              <div
                class="h-4 animate-pulse rounded-control bg-line"
                :class="column.align === 'end' ? 'ms-auto w-16' : 'w-3/4'"
              />
            </td>
          </tr>
        </template>
        <tr v-else-if="props.rows.length === 0">
          <td
            :colspan="props.columns.length"
            class="border-t border-line px-4 py-10 text-center text-sm text-muted"
          >
            <slot name="empty">
              {{ $t('overlays.tableEmpty') }}
            </slot>
          </td>
        </tr>
        <template v-else>
          <tr
            v-for="row in props.rows"
            :key="props.rowKey(row)"
            class="border-t border-line align-top"
          >
            <td
              v-for="column in props.columns"
              :key="column.key"
              class="px-4 py-3 text-ink"
              :class="[alignClass[column.align ?? 'start'], column.class]"
            >
              <slot
                :name="`cell-${column.key}`"
                :row="row"
                :column="column"
              >
                <span v-if="isMissing(rawValue(row, column.key))">{{ $t('common.unknown') }}</span>
                <template v-else>
                  {{ rawValue(row, column.key) }}
                </template>
              </slot>
            </td>
          </tr>
        </template>
      </tbody>
    </table>
    <p
      v-if="props.loading"
      class="sr-only"
      role="status"
    >
      {{ $t('common.loading') }}
    </p>
  </div>
</template>
