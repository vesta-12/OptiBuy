<script setup lang="ts">
/** D-41 install banner and offline bar, shown in flow. Nothing here installs anything. */
const instructionsOpen = ref(false)
const last = ref('Нажмите кнопку в баннере.')
</script>

<template>
  <ShowcaseSection
    id="pwa"
    title="Приложение (PWA)"
    stories="D-41 · F-X-04"
    description="Баннер установки вверху экрана на телефоне и плашка «Нет сети». В приложении они фиксированы, здесь показаны в потоке."
  >
    <div class="flex flex-col gap-4">
      <h3 class="text-sm font-semibold text-ink">
        Баннер установки: Android и Chromium
      </h3>
      <OInstallPrompt
        variant="android"
        contained
        @install="last = 'install: открылся бы системный диалог'"
        @dismiss="last = 'dismiss: скрыть на 14 дней'"
      />
      <h3 class="text-sm font-semibold text-ink">
        Баннер установки: iOS
      </h3>
      <OInstallPrompt
        variant="ios"
        contained
        @how="instructionsOpen = true"
        @dismiss="last = 'dismiss: скрыть на 14 дней'"
      />
      <p
        class="text-xs text-muted"
        role="status"
      >
        {{ last }}
      </p>
      <OButton
        variant="secondary"
        class="self-start"
        @click="instructionsOpen = true"
      >
        Открыть инструкцию для iOS
      </OButton>
      <OInstallInstructions v-model:open="instructionsOpen" />
      <h3 class="text-sm font-semibold text-ink">
        Плашка «Нет сети»
      </h3>
      <OOfflineBar preview />
    </div>
  </ShowcaseSection>
</template>
