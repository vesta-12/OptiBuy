<script setup lang="ts">
const { devPages } = useRuntimeConfig().public
const showDevLinks = import.meta.dev || devPages
</script>

<template>
  <main class="mx-auto flex min-h-dvh max-w-3xl flex-col justify-center gap-6 px-4 py-12">
    <OLogo class="h-10 w-auto self-start" />
    <h1 class="font-display text-3xl font-semibold text-ink">
      Каркас OptiBuy
    </h1>
    <p class="text-muted">
      Экраны кафе и поставщика ещё не реализованы. Здесь будет главная после согласования сценариев C-01 и C-12.
    </p>
    <OButton
      v-if="showDevLinks"
      to="/dev/ui-kit"
      icon-right="arrow"
      class="self-start"
    >
      Открыть UI-kit
    </OButton>
  </main>
</template>
