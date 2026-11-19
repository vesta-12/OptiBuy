<script setup lang="ts">
/**
 * The single required-field marker: a visual «*» (hidden from assistive tech) plus a screen-reader
 * «(Обязательное поле)». Every label that can be `required` renders this one component
 * (<OFieldShell>, <OCheckbox>, <OSwitch>), so the marker cannot drift between controls.
 */
</script>

<template>
  <span class="whitespace-nowrap">
    <span
      aria-hidden="true"
      class="text-error"
    > *</span>
    <span class="sr-only"> ({{ $t('common.required') }})</span>
  </span>
</template>
