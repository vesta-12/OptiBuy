<script setup lang="ts">
// Screen readers and browser translation rely on <html lang> following the chosen language (D-17).
const { locale } = useI18n()
useHead({ htmlAttrs: { lang: locale } })
</script>

<template>
  <NuxtLayout>
    <NuxtPage />
  </NuxtLayout>
  <OToaster />
</template>
