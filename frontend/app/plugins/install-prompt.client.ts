import { appInstalled, deferredInstallPrompt, type BeforeInstallPromptEvent } from '~/composables/useInstallPrompt'

/** D-41: catch `beforeinstallprompt` as early as possible — it can fire before any component mounts. */
export default defineNuxtPlugin(() => {
  // D-42: the admin panel is not an installable app.
  if (useRuntimeConfig().public.appMode === 'admin') {
    return
  }
  window.addEventListener('beforeinstallprompt', (event) => {
    event.preventDefault()
    deferredInstallPrompt.value = event as BeforeInstallPromptEvent
  })
  window.addEventListener('appinstalled', () => {
    deferredInstallPrompt.value = null
    appInstalled.value = true
  })
})
