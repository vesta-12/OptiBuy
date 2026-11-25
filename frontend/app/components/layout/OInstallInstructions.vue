<script setup lang="ts">
/** iOS «Как установить» instruction (D-41): reuses OSheet (bottom sheet on mobile). */
const open = defineModel<boolean>('open', { default: false })

const { t } = useI18n()
const steps = [
  { key: 'iosStep1', icon: 'upload' },
  { key: 'iosStep2', icon: 'plus' },
  { key: 'iosStep3', icon: 'check' },
] as const
</script>

<template>
  <OSheet
    v-model:open="open"
    :title="t('pwa.install.iosTitle')"
  >
    <ol class="flex flex-col gap-3">
      <li
        v-for="(step, index) in steps"
        :key="step.key"
        class="flex items-start gap-3"
      >
        <span class="grid size-8 shrink-0 place-items-center rounded-control bg-mint text-xs font-semibold text-action">
          {{ index + 1 }}
        </span>
        <p class="min-w-0 flex-1 pt-1 text-sm leading-relaxed text-ink">
          {{ t(`pwa.install.${step.key}`) }}
        </p>
        <OIcon
          :name="step.icon"
          :size="18"
          class="mt-1.5 shrink-0 text-action"
        />
      </li>
    </ol>
    <template #footer>
      <OButton
        block
        @click="open = false"
      >
        {{ t('pwa.install.iosClose') }}
      </OButton>
    </template>
  </OSheet>
</template>
