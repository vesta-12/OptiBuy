<script setup lang="ts">
/**
 * Approved OptiBuy wordmark (the symbol replaces the first «O»: never add a second O).
 * Static by brand rules — never animate the logo. Theme swap is pure CSS (data-theme).
 */
const props = withDefaults(defineProps<{
  variant?: 'auto' | 'mono' | 'white'
  /** Use the approved raster reference until clean designer vectors are supplied. */
  source?: 'reference' | 'vector'
  label?: string
}>(), {
  variant: 'auto',
  source: 'reference',
  label: 'OptiBuy',
})
</script>

<template>
  <span class="inline-flex">
    <template v-if="props.source === 'reference' && props.variant === 'auto'">
      <!-- Crop by viewBox only: exact approved pixels, no redrawing or distortion of the logo. -->
      <svg
        viewBox="145 98 660 154"
        class="h-full w-auto max-w-full rounded-field dark:hidden"
        role="img"
        :aria-label="props.label"
        focusable="false"
      >
        <image
          href="/brand/Approved_Brandboard_Reference.png"
          width="1774"
          height="887"
        />
      </svg>
      <svg
        viewBox="1070 99 570 154"
        class="hidden h-full w-auto max-w-full rounded-field dark:block"
        role="img"
        :aria-label="props.label"
        focusable="false"
      >
        <image
          href="/brand/Approved_Brandboard_Reference.png"
          width="1774"
          height="887"
        />
      </svg>
    </template>
    <template v-else-if="props.variant === 'auto'">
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
