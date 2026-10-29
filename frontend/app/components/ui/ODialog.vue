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
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Modal dialog. `title` is required: it is the accessible name (DialogTitle).
 * Esc, the close button and a click on the overlay close it; focus is trapped inside and
 * returns to whatever opened it. Desktop: centred; mobile: bottom-aligned, full width.
 * Footer actions go to slot `#footer` (primary action last on desktop).
 */
const dialog = tv({
  base: [
    'fixed z-50 flex max-h-[85dvh] flex-col border border-line bg-surface text-ink shadow-lift outline-none',
    'inset-x-0 bottom-0 rounded-t-panel pb-[env(safe-area-inset-bottom)]',
    'md:inset-auto md:top-1/2 md:left-1/2 md:w-[calc(100%-2rem)] md:-translate-x-1/2 md:-translate-y-1/2 md:rounded-panel md:pb-0',
    'transition-opacity duration-panel starting:opacity-0',
  ],
  variants: {
    size: {
      sm: 'md:max-w-sm',
      md: 'md:max-w-lg',
      lg: 'md:max-w-2xl',
    },
  },
  defaultVariants: { size: 'md' },
})

type DialogVariants = VariantProps<typeof dialog>

const open = defineModel<boolean>('open', { default: false })

const props = withDefaults(defineProps<{
  title: string
  description?: string
  size?: DialogVariants['size']
}>(), {
  description: undefined,
  size: 'md',
})

const slots = useSlots()

// Reka points aria-describedby at DialogDescription; without a description that id would dangle.
const describedBy = computed(() => (props.description ? {} : { 'aria-describedby': undefined }))

// When the dialog is opened by a button outside the component (v-model:open), Reka has no
// trigger to give focus back to — remember the opener ourselves.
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
        :class="dialog({ size: props.size })"
        v-bind="describedBy"
        @close-auto-focus="returnFocus"
      >
        <header class="flex items-start justify-between gap-4 px-5 pt-5 pb-3 md:px-6 md:pt-6">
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
        <div
          v-if="$slots.default"
          class="min-h-0 flex-1 overflow-y-auto px-5 pb-5 text-sm md:px-6"
        >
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
