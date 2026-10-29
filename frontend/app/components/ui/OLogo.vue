<script setup lang="ts">
/**
 * Approved OptiBuy wordmark (the symbol replaces the first «O»: never add a second O).
 * Static by brand rules — never animate the logo. Theme swap is pure CSS (data-theme).
 */
const props = withDefaults(defineProps<{
  variant?: 'auto' | 'mono' | 'white'
  label?: string
}>(), {
  variant: 'auto',
  label: 'OptiBuy',
})
</script>

<template>
  <span class="inline-flex">
    <template v-if="props.variant === 'auto'">
      <img
        src="/brand/OptiBuy_Logo_Light.svg"
        :alt="props.label"
        class="h-full w-auto dark:hidden"
      >
      <img
        src="/brand/OptiBuy_Logo_Dark.svg"
        :alt="props.label"
        class="hidden h-full w-auto dark:block"
      >
    </template>
    <img
      v-else
      :src="props.variant === 'white' ? '/brand/OptiBuy_Logo_White.svg' : '/brand/OptiBuy_Logo_Monochrome.svg'"
      :alt="props.label"
      class="h-full w-auto"
    >
  </span>
</template>
