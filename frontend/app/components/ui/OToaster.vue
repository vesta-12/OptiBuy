<script setup lang="ts">
import {
  ToastAction,
  ToastClose,
  ToastDescription,
  ToastProvider,
  ToastRoot,
  ToastTitle,
  ToastViewport,
} from 'reka-ui'
import type { IconName } from '~/utils/icons'
import type { ToastTone } from '~/composables/useToast'

/**
 * Renders the `useToast()` queue. Mount ONCE (app.vue).
 * Viewport: bottom-center on mobile, bottom-right from `md`. F8 moves focus into it;
 * hover/focus pauses the timer; swipe right or Escape dismisses. Errors and warnings are
 * announced assertively, the rest politely.
 */
const { t } = useI18n()
const { toasts, dismiss } = useToast()

const toneIcons: Record<ToastTone, { icon: IconName, backdrop: 'mint' | 'success' | 'warn' | 'error' }> = {
  info: { icon: 'info', backdrop: 'mint' },
  success: { icon: 'checkcircle', backdrop: 'success' },
  warn: { icon: 'question', backdrop: 'warn' },
  error: { icon: 'circlealert', backdrop: 'error' },
}

const viewportLabel = (hotkey: string) => t('feedback.notifications', { hotkey })
</script>

<template>
  <ToastProvider
    :label="$t('feedback.notification')"
    swipe-direction="right"
  >
    <ToastRoot
      v-for="item in toasts"
      :key="item.id"
      :open="true"
      :type="item.tone === 'error' || item.tone === 'warn' ? 'foreground' : 'background'"
      :duration="item.duration"
      class="pointer-events-auto flex w-full items-start gap-3 rounded-component border border-line-strong bg-surface p-3.5 text-ink shadow-lift transition-[opacity,translate] duration-panel select-none starting:translate-y-2 starting:opacity-0 data-[swipe=cancel]:translate-x-0 data-[swipe=end]:translate-x-(--reka-toast-swipe-end-x) data-[swipe=move]:translate-x-(--reka-toast-swipe-move-x) data-[swipe=move]:transition-none"
      @update:open="(open: boolean) => { if (!open) dismiss(item.id) }"
    >
      <OIcon
        :name="toneIcons[item.tone].icon"
        :tone="toneIcons[item.tone].backdrop"
        :size="18"
      />
      <div class="min-w-0 flex-1 pt-1">
        <ToastTitle class="text-sm leading-snug font-semibold">
          {{ item.title }}
        </ToastTitle>
        <ToastDescription
          v-if="item.description"
          class="mt-0.5 text-sm leading-relaxed text-muted"
        >
          {{ item.description }}
        </ToastDescription>
        <ToastAction
          v-if="item.action"
          as-child
          :alt-text="item.action.label"
        >
          <OButton
            size="sm"
            variant="tonal"
            class="mt-3"
            @click="item.action.onClick()"
          >
            {{ item.action.label }}
          </OButton>
        </ToastAction>
      </div>
      <ToastClose as-child>
        <OButton
          icon="x"
          :label="$t('common.close')"
          variant="ghost"
          size="sm"
          class="-my-1 -mr-1.5 shrink-0"
        />
      </ToastClose>
    </ToastRoot>
    <ToastViewport
      :label="viewportLabel"
      class="pointer-events-none fixed inset-x-0 bottom-0 z-60 m-0 flex list-none flex-col gap-2 p-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] outline-none md:inset-x-auto md:right-0 md:w-[26rem] md:p-6"
    />
  </ToastProvider>
</template>
