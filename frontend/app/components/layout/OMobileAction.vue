<script setup lang="ts">
/**
 * The page's primary action on phones (UI guide §4): rendered in the app shell directly above the
 * bottom navigation — one combined bar, never a second floating one. Desktop keeps the action in
 * the page itself (e.g. OPageHeader #actions), so the slot is hidden at ≥48rem.
 * The shell shows its action area only while at least one OMobileAction is mounted. Outside a
 * cabinet shell (auth layout, tests) there is no target and nothing is rendered.
 */
const mounted = useState('o-mobile-action-count', () => 0)
const hasTarget = ref(false)

onMounted(() => {
  hasTarget.value = document.getElementById('o-mobile-action') !== null
  if (hasTarget.value) {
    mounted.value += 1
  }
})
onBeforeUnmount(() => {
  if (hasTarget.value) {
    mounted.value = Math.max(0, mounted.value - 1)
  }
})
</script>

<template>
  <Teleport
    v-if="hasTarget"
    to="#o-mobile-action"
  >
    <div class="flex gap-2 [&>*]:flex-1">
      <slot />
    </div>
  </Teleport>
</template>
