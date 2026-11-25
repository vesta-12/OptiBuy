import { appInstalled, deferredInstallPrompt, type BeforeInstallPromptEvent } from '~/composables/useInstallPrompt'

/** D-41: catch `beforeinstallprompt` as early as possible — it can fire before any component mounts. */
export default defineNuxtPlugin(() => {
  window.addEventListener('beforeinstallprompt', (event) => {
    event.preventDefault()
    deferredInstallPrompt.value = event as BeforeInstallPromptEvent
  })
  window.addEventListener('appinstalled', () => {
    deferredInstallPrompt.value = null
    appInstalled.value = true
  })
})
