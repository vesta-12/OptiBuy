<script setup lang="ts">
/**
 * Full-page calm state while the backend wakes up (Q-05). Announced politely to assistive tech;
 * the only motion is the spinner, which the system reduced-motion setting turns off.
 * Q-06: shows the elapsed time (no fake progress), wakes the backend from the browser while shown, and after
 * the give-up time offers a manual retry.
 */
import { createWaker, formatElapsed } from '~/utils/service-starting'

const { gaveUp, startedAt } = useServiceStarting()
const wakeUrl = String(useRuntimeConfig().public.backendWakeUrl ?? '')

// Counted after mount only, so the server-rendered and the first client render agree.
const elapsedMs = ref(0)
let ticker: ReturnType<typeof setInterval> | null = null
const waker = createWaker(wakeUrl)

const stopTicker = (): void => {
  if (ticker) {
    clearInterval(ticker)
    ticker = null
  }
}

onMounted(() => {
  const began = startedAt.value ?? Date.now()
  const tick = (): void => {
    elapsedMs.value = Date.now() - began
  }
  tick()
  ticker = setInterval(tick, 1000)
  if (!gaveUp.value) {
    waker.start()
  }
})

watch(gaveUp, (value) => {
  if (value) {
    waker.stop()
    stopTicker()
  }
})

onBeforeUnmount(() => {
  waker.stop()
  stopTicker()
})

const retry = (): void => {
  window.location.reload()
}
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
      <template v-if="gaveUp">
        <h1 class="text-xl font-semibold">
          {{ $t('serviceStarting.failedTitle') }}
        </h1>
        <p class="text-muted">
          {{ $t('serviceStarting.failedHint') }}
        </p>
        <OButton
          data-testid="service-starting-retry"
          @click="retry"
        >
          {{ $t('serviceStarting.retry') }}
        </OButton>
      </template>
      <template v-else>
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
        <p
          class="text-sm text-muted tabular-nums"
          data-testid="service-starting-elapsed"
        >
          {{ $t('serviceStarting.elapsed', { time: formatElapsed(elapsedMs) }) }}
        </p>
      </template>
    </section>
  </main>
</template>
