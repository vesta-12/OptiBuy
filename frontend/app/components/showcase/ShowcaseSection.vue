<script setup lang="ts">
/** One block of the /dev/ui-kit preview page. `id` matches the UI kit group id. */
defineProps<{
  id: string
  title: string
  stories?: string
  description?: string
}>()
</script>

<template>
  <section
    :id="id"
    class="scroll-mt-24 rounded-component border border-line bg-surface p-5 shadow-soft md:p-8"
  >
    <header class="mb-6 flex flex-wrap items-baseline justify-between gap-2">
      <div>
        <h2 class="font-display text-lg font-semibold text-ink md:text-xl">
          {{ title }}
        </h2>
        <p
          v-if="description"
          class="mt-1 max-w-prose text-sm text-muted"
        >
          {{ description }}
        </p>
      </div>
      <span
        v-if="stories"
        class="rounded-control bg-mint px-3 py-1 text-xs font-semibold text-action"
      >{{ stories }}</span>
    </header>
    <div class="flex flex-col gap-6">
      <slot />
    </div>
  </section>
</template>
