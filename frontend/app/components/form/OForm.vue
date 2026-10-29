<script setup lang="ts">
import type { AnyFormApi } from '@tanstack/vue-form'

/**
 * Form root: puts the TanStack form into `provide` for the `OForm*` fields and wires submit.
 * It deliberately reads no form state, so typing never re-renders it (or its fields) as a whole.
 * Browser validation is off (`novalidate`): rules live in the Zod schema, messages are ours.
 */
const props = defineProps<{
  form: AnyFormApi
}>()

provideForm(props.form)
</script>

<template>
  <form
    class="flex flex-col gap-4"
    novalidate
    @submit.prevent.stop="props.form.handleSubmit()"
  >
    <slot />
  </form>
</template>
