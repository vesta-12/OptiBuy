<script setup lang="ts">
/**
 * D-41: «Нет сети» strip above every layout. Client-only: nothing is rendered on the server or before
 * mount, so markup never differs on hydration. When connectivity returns, one toast says so.
 * `preview` keeps it visible and in normal flow (UI-kit showcase).
 */
const props = withDefaults(defineProps<{ preview?: boolean }>(), { preview: false })

const { t } = useI18n()
const { toast } = useToast()
const online = useOnline()
const mounted = ref(false)
onMounted(() => {
  mounted.value = true
})

const visible = computed(() => mounted.value && (props.preview || !online.value))

watch(online, (now, before) => {
  if (now && !before && !props.preview) {
    toast({ title: t('pwa.network.back'), tone: 'success' })
  }
})
</script>

<template>
  <Transition
    enter-active-class="transition duration-200 ease-out motion-reduce:transition-none"
    enter-from-class="-translate-y-full opacity-0 motion-reduce:translate-y-0"
    leave-active-class="transition duration-150 ease-in motion-reduce:transition-none"
    leave-to-class="-translate-y-full opacity-0 motion-reduce:translate-y-0"
  >
    <div
      v-if="visible"
      role="status"
      aria-live="polite"
      class="flex items-center justify-center gap-2 bg-warn-bg px-4 py-2 text-sm font-medium text-warn"
      :class="props.preview ? 'rounded-component' : 'fixed inset-x-0 top-0 z-50 pt-[max(0.5rem,env(safe-area-inset-top))]'"
    >
      <OIcon
        name="wifi"
        :size="18"
      />
      <span>{{ t('pwa.network.offline') }}</span>
    </div>
  </Transition>
</template>
