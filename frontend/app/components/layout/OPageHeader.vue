<script setup lang="ts">
/**
 * Page title block: optional back link, eyebrow, the page's ONE <h1>, a short description and
 * actions. On mobile the actions wrap under the title; the primary page action on a phone goes
 * to OMobileAction instead, so it stays reachable above the bottom navigation.
 */
const props = withDefaults(defineProps<{
  title: string
  eyebrow?: string
  description?: string
  back?: { to: string, label: string }
}>(), {
  eyebrow: undefined,
  description: undefined,
  back: undefined,
})
</script>

<template>
  <header class="mb-6 flex flex-col gap-3 @3xl:mb-8">
    <NuxtLink
      v-if="props.back"
      :to="props.back.to"
      class="inline-flex min-h-9 items-center gap-1.5 self-start rounded-control text-sm font-medium text-action hover:underline"
    >
      <OIcon
        name="back"
        :size="18"
      />
      {{ props.back.label }}
    </NuxtLink>
    <div class="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
      <div class="min-w-0 max-w-3xl">
        <p
          v-if="props.eyebrow"
          class="mb-1.5 text-xs font-semibold tracking-widest text-action uppercase"
        >
          {{ props.eyebrow }}
        </p>
        <h1 class="font-display text-2xl leading-tight font-semibold text-balance text-ink @3xl:text-3xl">
          {{ props.title }}
        </h1>
        <p
          v-if="props.description"
          class="mt-2 text-sm text-pretty text-muted @3xl:text-base"
        >
          {{ props.description }}
        </p>
      </div>
      <div
        v-if="$slots.actions"
        class="flex flex-wrap items-center gap-2"
      >
        <slot name="actions" />
      </div>
    </div>
    <slot />
  </header>
</template>
