<script setup lang="ts">
/**
 * Real-loading indicator (the only place infinite motion is allowed).
 * Announces `common.loading` — or a custom `label` — to assistive tech; the icon is decorative.
 * Color follows `currentColor`, default `text-action`; override with a class.
 */
const props = withDefaults(defineProps<{
  size?: number
  /** Replaces the default «Загрузка…» for assistive tech, e.g. «Проверяем предложения». */
  label?: string
}>(), {
  size: 20,
  label: undefined,
})
</script>

<template>
  <span
    role="status"
    class="inline-flex items-center justify-center text-action"
  >
    <OIcon
      name="loader"
      :size="props.size"
      class="animate-spin"
    />
    <span class="sr-only">{{ props.label ?? $t('common.loading') }}</span>
  </span>
</template>
