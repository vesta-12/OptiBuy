<script setup lang="ts">
/** D-41: the global install banner. Shows OInstallPrompt per useInstallPrompt; iOS instruction in a sheet. */
const { variant, visible, install, dismiss } = useInstallPrompt()
const instructionsOpen = ref(false)
</script>

<template>
  <Transition
    enter-active-class="transition-[opacity,translate] duration-short ease-out motion-reduce:transition-opacity"
    enter-from-class="-translate-y-3 opacity-0 motion-reduce:translate-y-0"
    leave-active-class="transition-opacity duration-short"
    leave-to-class="opacity-0"
  >
    <OInstallPrompt
      v-if="visible && variant"
      :variant="variant"
      @install="install"
      @dismiss="dismiss"
      @how="instructionsOpen = true"
    />
  </Transition>
  <OInstallInstructions
    v-if="variant === 'ios'"
    v-model:open="instructionsOpen"
  />
</template>
