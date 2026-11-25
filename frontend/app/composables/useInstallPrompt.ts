/**
 * D-41: install banner state. `beforeinstallprompt` can fire before any component mounts, so the event is kept
 * in a module-level ref (not serializable, so not useState) that plugins/install-prompt.client.ts fills.
 */
import { DISMISS_KEY, dismissValue, isDismissed, isIos, isStandalone } from '~/utils/install-platform'

export type BeforeInstallPromptEvent = Event & {
  prompt: () => Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
}

export const deferredInstallPrompt = shallowRef<BeforeInstallPromptEvent | null>(null)
export const appInstalled = ref(false)

/** Delay after mount so the banner does not jump on first paint. */
const APPEAR_DELAY_MS = 1500

const readDismissed = (): boolean => {
  try {
    return isDismissed(localStorage.getItem(DISMISS_KEY), Date.now())
  }
  catch {
    return false
  }
}

export const useInstallPrompt = () => {
  const online = useOnline()
  const ready = ref(false)
  const dismissed = ref(false)
  const environment = ref({ coarse: false, standalone: true, ios: false })
  let timer: ReturnType<typeof setTimeout> | undefined

  onMounted(() => {
    environment.value = {
      coarse: window.matchMedia('(pointer: coarse)').matches,
      standalone: isStandalone(
        window.matchMedia('(display-mode: standalone)').matches,
        (navigator as Navigator & { standalone?: boolean }).standalone,
      ),
      ios: isIos(navigator.userAgent, navigator.maxTouchPoints, navigator.platform),
    }
    dismissed.value = readDismissed()
    timer = setTimeout(() => {
      ready.value = true
    }, APPEAR_DELAY_MS)
  })
  onBeforeUnmount(() => clearTimeout(timer))

  const variant = computed<'android' | 'ios' | null>(() => {
    if (deferredInstallPrompt.value) {
      return 'android'
    }
    return environment.value.ios ? 'ios' : null
  })

  const visible = computed(() =>
    ready.value
    && environment.value.coarse
    && !environment.value.standalone
    && !dismissed.value
    && !appInstalled.value
    && online.value
    && variant.value !== null,
  )

  const dismiss = (): void => {
    dismissed.value = true
    try {
      localStorage.setItem(DISMISS_KEY, dismissValue(Date.now()))
    }
    catch {
      // Storage is blocked: the banner stays hidden for this page load only.
    }
  }

  const install = async (): Promise<void> => {
    const event = deferredInstallPrompt.value
    if (!event) {
      return
    }
    // The event is single-use whatever the user answers.
    deferredInstallPrompt.value = null
    await event.prompt()
    const { outcome } = await event.userChoice
    if (outcome === 'accepted') {
      appInstalled.value = true
      return
    }
    dismiss()
  }

  return { variant, visible, install, dismiss }
}
