/**
 * Shared toast queue. `toast()` pushes into a `useState` list; `<OToaster />` (mounted once in app.vue)
 * renders it with Reka UI Toast. Call `toast()` only in response to a user action or a real event:
 * a toast must never claim success the server has not confirmed (contract §9).
 */

export type ToastTone = 'info' | 'success' | 'warn' | 'error'

export type ToastAction = {
  label: string
  onClick: () => void
}

export type ToastInput = {
  title: string
  description?: string
  tone?: ToastTone
  /** Milliseconds; defaults to 5 s, 8 s for errors and 10 s when there is an action to reach. */
  duration?: number
  action?: ToastAction
}

export type ToastItem = ToastInput & {
  id: string
  tone: ToastTone
  duration: number
}

const DEFAULT_DURATION = 5_000
const ERROR_DURATION = 8_000
const ACTION_DURATION = 10_000

const defaultDuration = (input: ToastInput): number => {
  if (input.action) {
    return ACTION_DURATION
  }
  return input.tone === 'error' ? ERROR_DURATION : DEFAULT_DURATION
}

export const useToast = () => {
  const toasts = useState<ToastItem[]>('optibuy:toasts', () => [])
  const sequence = useState<number>('optibuy:toast-sequence', () => 0)

  /** Adds a toast and returns its id (pass it to `dismiss`). */
  const toast = (input: ToastInput): string => {
    sequence.value += 1
    const id = `toast-${sequence.value}`
    toasts.value = [
      ...toasts.value,
      { ...input, id, tone: input.tone ?? 'info', duration: input.duration ?? defaultDuration(input) },
    ]
    return id
  }

  const dismiss = (id: string): void => {
    toasts.value = toasts.value.filter(item => item.id !== id)
  }

  return { toasts, toast, dismiss }
}
