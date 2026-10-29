<script setup lang="ts">
import type { IconName } from '~/utils/icons'

/**
 * Light / dark / system switch. It sets the colour-mode PREFERENCE (what the user chose);
 * «system» keeps following the OS. Icon buttons are named by `theme.*` labels and expose
 * `aria-pressed`.
 */
const colorMode = useColorMode()

// The stored preference is only known in the browser: render «system» until mounted so the
// server HTML and the first client render agree.
const mounted = useMounted()
const current = computed(() => (mounted.value ? colorMode.preference : 'system'))

const options: { value: 'light' | 'dark' | 'system', icon: IconName, labelKey: string }[] = [
  { value: 'light', icon: 'sun', labelKey: 'theme.light' },
  { value: 'dark', icon: 'moon', labelKey: 'theme.dark' },
  { value: 'system', icon: 'monitor', labelKey: 'theme.system' },
]
</script>

<template>
  <div
    role="group"
    :aria-label="$t('overlays.themeGroup')"
    class="inline-flex gap-1 rounded-control border border-line bg-surface p-1"
  >
    <OButton
      v-for="option in options"
      :key="option.value"
      size="sm"
      :icon="option.icon"
      :label="$t(option.labelKey)"
      :variant="current === option.value ? 'tonal' : 'ghost'"
      :aria-pressed="current === option.value"
      @click="colorMode.preference = option.value"
    />
  </div>
</template>
