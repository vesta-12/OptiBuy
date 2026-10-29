<script setup lang="ts">
import {
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogOverlay,
  DialogPortal,
  DialogRoot,
  DialogTitle,
  DialogTrigger,
} from 'reka-ui'

/**
 * Side panel for secondary detail (supplier profile, history). It is a modal dialog for
 * assistive tech: `title` is required, Esc and the close button dismiss it, focus returns
 * to the opener. Desktop (md+): panel on the right; mobile: bottom sheet.
 */
const open = defineModel<boolean>('open', { default: false })

const props = withDefaults(defineProps<{
  title: string
  description?: string
}>(), {
  description: undefined,
})

const slots = useSlots()

// Reka points aria-describedby at DialogDescription; without a description that id would dangle.
const describedBy = computed(() => (props.description ? {} : { 'aria-describedby': undefined }))

// See ODialog: Reka can only restore focus to its own trigger.
let opener: HTMLElement | null = null
watch(open, (isOpen) => {
  if (isOpen) {
    opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
  }
}, { flush: 'sync' })

const returnFocus = (event: Event) => {
  if (slots.trigger) {
    return
  }
  event.preventDefault()
  opener?.focus()
}
</script>

<template>
  <DialogRoot v-model:open="open">
    <DialogTrigger
      v-if="$slots.trigger"
      as-child
    >
      <slot name="trigger" />
    </DialogTrigger>
    <DialogPortal>
      <DialogOverlay class="fixed inset-0 z-50 bg-darkbrand/60 backdrop-blur-xs transition-opacity duration-panel starting:opacity-0" />
      <DialogContent
        v-bind="describedBy"
        class="fixed inset-x-0 bottom-0 z-50 flex max-h-[85dvh] flex-col rounded-t-panel border border-line bg-surface pb-[env(safe-area-inset-bottom)] text-ink shadow-lift outline-none transition-[opacity,translate] duration-panel starting:translate-y-full starting:opacity-0 md:inset-y-0 md:right-0 md:left-auto md:max-h-none md:w-full md:max-w-md md:rounded-t-none md:rounded-l-panel md:pb-0 md:starting:translate-x-full md:starting:translate-y-0"
        @close-auto-focus="returnFocus"
      >
        <div
          class="mx-auto mt-2 h-1 w-10 shrink-0 rounded-control bg-line-strong md:hidden"
          aria-hidden="true"
        />
        <header class="flex items-start justify-between gap-4 px-5 pt-4 pb-3 md:px-6 md:pt-6">
          <div class="min-w-0">
            <DialogTitle class="font-display text-lg leading-snug font-semibold text-ink">
              {{ props.title }}
            </DialogTitle>
            <DialogDescription
              v-if="props.description"
              class="mt-2 text-sm leading-relaxed text-muted"
            >
              {{ props.description }}
            </DialogDescription>
          </div>
          <DialogClose as-child>
            <OButton
              icon="x"
              variant="ghost"
              size="sm"
              :label="$t('common.close')"
            />
          </DialogClose>
        </header>
        <div class="min-h-0 flex-1 overflow-y-auto px-5 pb-5 text-sm md:px-6">
          <slot />
        </div>
        <footer
          v-if="$slots.footer"
          class="flex flex-col-reverse gap-2 border-t border-line px-5 py-4 sm:flex-row sm:justify-end md:px-6"
        >
          <slot name="footer" />
        </footer>
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>
