<script setup lang="ts">
// Screen readers and browser translation rely on <html lang> following the chosen language (D-17).
const { locale } = useI18n()
useHead({ htmlAttrs: { lang: locale } })
// Q-05: a calm page while the sleeping backend wakes up (the session load retries by itself).
const { starting } = useServiceStarting()
</script>

<template>
  <!-- D-41: the network bar and the install banner sit above every layout (mobile only for the banner). -->
  <OOfflineBar />
  <OInstallBanner v-if="!starting" />
  <OServiceStarting v-if="starting" />
  <NuxtLayout v-else>
    <NuxtPage />
  </NuxtLayout>
  <OToaster />
</template>
