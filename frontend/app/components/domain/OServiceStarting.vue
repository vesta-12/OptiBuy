<script setup lang="ts">
/**
 * Full-page calm state while the backend wakes up (Q-05). Announced politely to assistive tech;
 * the only motion is the spinner, which the system reduced-motion setting turns off.
 */
</script>

<template>
  <main
    class="grid min-h-dvh place-items-center bg-canvas px-4 text-ink"
    data-testid="service-starting"
  >
    <section
      role="status"
      aria-live="polite"
      class="flex max-w-md flex-col items-center gap-4 rounded-screen-card bg-surface p-8 text-center"
    >
      <OSpinner
        :size="32"
        :label="$t('serviceStarting.title')"
      />
      <h1 class="text-xl font-semibold">
        {{ $t('serviceStarting.title') }}
      </h1>
      <p class="text-muted">
        {{ $t('serviceStarting.hint') }}
      </p>
    </section>
  </main>
</template>
