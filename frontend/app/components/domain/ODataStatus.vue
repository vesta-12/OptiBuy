<script setup lang="ts">
import { formatDate } from '~/utils/format'
import { statusVocabulary, type StatusKind, type StatusMeta } from '~/utils/status'

/**
 * One independent fact (price, availability, delivery, match, document, request…) rendered
 * from the shared vocabulary in utils/status.ts — never a single "everything is fine" badge.
 * `source` and `updatedAt` make the origin of the fact visible (C-09, §7.3).
 */
const props = withDefaults(defineProps<{
  kind: StatusKind
  value: string
  source?: string
  updatedAt?: string
  size?: 'sm' | 'md'
}>(), {
  source: undefined,
  updatedAt: undefined,
  size: 'md',
})

// An unmapped value (e.g. a new backend enum) shows as "unknown", never as a positive state.
const UNMAPPED: StatusMeta = { labelKey: 'common.unknown', tone: 'neutral', icon: 'question' }

const meta = computed<StatusMeta>(() => {
  const vocabulary: Record<string, StatusMeta> = statusVocabulary[props.kind]
  return vocabulary[props.value] ?? UNMAPPED
})
</script>

<template>
  <span class="inline-flex flex-wrap items-center gap-x-2 gap-y-1">
    <OBadge
      :tone="meta.tone"
      :icon="meta.icon"
      :size="props.size"
    >
      {{ $t(meta.labelKey) }}
    </OBadge>
    <span
      v-if="props.source || props.updatedAt"
      class="text-xs text-muted"
    >
      <template v-if="props.source">{{ $t('status.source', { source: props.source }) }}</template>
      <template v-if="props.source && props.updatedAt">, </template>
      <template v-if="props.updatedAt">{{ $t('status.updatedAt', { date: formatDate(props.updatedAt) }) }}</template>
    </span>
  </span>
</template>
