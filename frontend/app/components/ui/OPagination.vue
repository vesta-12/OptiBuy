<script setup lang="ts">
import {
  PaginationEllipsis,
  PaginationList,
  PaginationListItem,
  PaginationNext,
  PaginationPrev,
  PaginationRoot,
} from 'reka-ui'

/**
 * Pagination for the backend PageResponse: `page` is 0-based (as the API returns it) and
 * `update:page` emits a 0-based page too. Reka Pagination is 1-based, so the mapping lives
 * here and nowhere else. Number buttons appear from the `sm` breakpoint; on mobile the
 * «Страница N из M» label and prev/next are enough.
 */
const props = defineProps<{
  /** Current page, 0-based. */
  page: number
  /** Page size requested from the API. */
  size: number
  /** Total number of elements across all pages. */
  totalElements: number
}>()

const emit = defineEmits<{
  'update:page': [page: number]
}>()

const totalPages = computed(() => Math.max(1, Math.ceil(props.totalElements / Math.max(1, props.size))))
const humanPage = computed(() => Math.min(Math.max(props.page, 0), totalPages.value - 1) + 1)

const change = (humanPageNumber: number) => {
  emit('update:page', humanPageNumber - 1)
}

const navButton = 'inline-flex size-11 items-center justify-center rounded-control border border-line bg-surface text-ink transition-colors duration-short hover:not-disabled:bg-canvas disabled:cursor-not-allowed disabled:opacity-50'
</script>

<template>
  <PaginationRoot
    :page="humanPage"
    :items-per-page="Math.max(1, props.size)"
    :total="props.totalElements"
    :sibling-count="1"
    show-edges
    class="flex flex-wrap items-center justify-between gap-3"
    @update:page="change"
  >
    <p
      class="text-sm text-muted"
      aria-live="polite"
    >
      {{ $t('common.page', { page: humanPage, total: totalPages }) }}
    </p>
    <div class="flex items-center gap-1">
      <PaginationPrev
        :class="navButton"
        :aria-label="$t('common.previous')"
      >
        <OIcon
          name="back"
          :size="18"
        />
      </PaginationPrev>
      <PaginationList
        v-slot="{ items }"
        class="hidden items-center gap-1 sm:flex"
      >
        <template
          v-for="(item, index) in items"
          :key="index"
        >
          <PaginationListItem
            v-if="item.type === 'page'"
            :value="item.value"
            :aria-label="$t('common.page', { page: item.value, total: totalPages })"
            class="inline-flex size-11 items-center justify-center rounded-control text-sm font-semibold text-ink transition-colors duration-short hover:bg-canvas data-[selected=true]:bg-pear data-[selected=true]:text-pear-ink"
          >
            {{ item.value }}
          </PaginationListItem>
          <PaginationEllipsis
            v-else
            class="inline-flex size-11 items-center justify-center text-muted"
          >
            …
          </PaginationEllipsis>
        </template>
      </PaginationList>
      <PaginationNext
        :class="navButton"
        :aria-label="$t('common.next')"
      >
        <OIcon
          name="chevron"
          :size="18"
        />
      </PaginationNext>
    </div>
  </PaginationRoot>
</template>
