<script setup lang="ts">
/**
 * Presentational install banner (D-41). The logic lives in OInstallBanner / useInstallPrompt.
 * Android/Chromium: one «Установить» button; iOS has no programmatic install, so «Как установить» opens the instruction.
 * Fixed at the top of the screen; `contained` renders it in normal flow (showcase). Never steals focus.
 */
const props = withDefaults(defineProps<{
  variant: 'android' | 'ios'
  contained?: boolean
}>(), {
  contained: false,
})

const emit = defineEmits<{ install: [], dismiss: [], how: [] }>()

const { t } = useI18n()
const actionLabel = computed(() => (props.variant === 'ios' ? t('pwa.install.how') : t('pwa.install.action')))

const act = () => {
  if (props.variant === 'ios') {
    emit('how')
    return
  }
  emit('install')
}
</script>

<template>
  <section
    :aria-label="t('pwa.install.region')"
    :class="props.contained ? 'w-full max-w-md' : 'pointer-events-none fixed inset-x-3 top-[calc(env(safe-area-inset-top)+0.5rem)] z-40 mx-auto max-w-md'"
  >
    <div class="pointer-events-auto flex min-w-0 flex-col gap-3 rounded-component border border-line bg-surface p-3 text-ink shadow-lift">
      <div class="flex min-w-0 items-start gap-3">
        <img
          src="/icons/icon-192.png"
          alt=""
          width="40"
          height="40"
          class="size-10 shrink-0 rounded-control"
        >
        <div class="min-w-0 flex-1">
          <p class="text-sm leading-snug font-semibold">
            {{ t('pwa.install.title') }}
          </p>
          <p class="mt-0.5 text-xs leading-snug text-muted">
            {{ t('pwa.install.text') }}
          </p>
        </div>
      </div>
      <div class="flex flex-wrap items-center justify-end gap-2">
        <OButton
          variant="ghost"
          size="sm"
          @click="emit('dismiss')"
        >
          {{ t('pwa.install.dismiss') }}
        </OButton>
        <OButton
          size="sm"
          @click="act"
        >
          {{ actionLabel }}
        </OButton>
      </div>
    </div>
  </section>
</template>
