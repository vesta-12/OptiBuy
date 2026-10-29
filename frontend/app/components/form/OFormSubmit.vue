<script setup lang="ts">
import { useSelector } from '@tanstack/vue-form'

/**
 * Submit button of the surrounding <OForm>: shows the loading state while `isSubmitting`.
 * It is intentionally NOT disabled while the form is invalid — pressing it is how the user
 * reveals every remaining error (a disabled submit hides them). Subscribes to one flag only.
 * Other attrs (variant, size, block, iconLeft…) go to <OButton>.
 */
const props = defineProps<{
  disabled?: boolean
}>()

const form = injectForm()
const isSubmitting = useSelector(form.store, state => state.isSubmitting)
</script>

<template>
  <OButton
    type="submit"
    :loading="isSubmitting"
    :disabled="props.disabled"
  >
    <slot />
  </OButton>
</template>
