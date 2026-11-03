<script setup lang="ts">
/**
 * Key/value facts as a semantic <dl> (supplier terms, delivery rules, document details).
 * A missing value is NEVER left blank and never shown as 0: `null`/`undefined`/empty text
 * renders `unknownText` in muted italic, so "unknown" stays distinct from "zero" or "free".
 * `layout="inline"` puts the term left and the value right from `sm` up; `stacked` always stacks.
 * The `value` slot (`{ item, index }`) replaces the default value rendering for rich content.
 */
export type DescriptionItem = {
  term: string
  value?: string | null
  /** Muted note under the value (source, date, caveat). */
  hint?: string
}

const props = withDefaults(defineProps<{
  items: DescriptionItem[]
  layout?: 'stacked' | 'inline'
  /** Shown instead of a missing value; defaults to the shared «Неизвестно». */
  unknownText?: string
}>(), {
  layout: 'inline',
  unknownText: undefined,
})

const { t } = useI18n()

const fallbackText = computed(() => props.unknownText ?? t('common.unknown'))
const hasValue = (item: DescriptionItem) => typeof item.value === 'string' && item.value.trim() !== ''
</script>

<template>
  <dl class="divide-y divide-line">
    <div
      v-for="(item, index) in props.items"
      :key="`${index}-${item.term}`"
      :class="[
        'grid gap-1 py-3 first:pt-0 last:pb-0',
        props.layout === 'inline' && 'sm:grid-cols-[minmax(0,2fr)_minmax(0,3fr)] sm:gap-x-6',
      ]"
    >
      <dt class="text-sm text-muted">
        {{ item.term }}
      </dt>
      <dd class="min-w-0 text-sm leading-relaxed wrap-break-word text-ink">
        <slot
          name="value"
          :item="item"
          :index="index"
        >
          <template v-if="hasValue(item)">
            {{ item.value }}
          </template>
          <span
            v-else
            class="text-muted italic"
          >{{ fallbackText }}</span>
        </slot>
        <span
          v-if="item.hint"
          class="mt-0.5 block text-xs text-muted"
        >{{ item.hint }}</span>
      </dd>
    </div>
  </dl>
</template>
