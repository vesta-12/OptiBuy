/**
 * D-41 (PWA), browser only: registers the service worker (/sw.js) in production builds.
 * theme-color lives in plugins/theme-color.ts.
 */
export default defineNuxtPlugin(() => {
  // D-42: the admin panel is not an installable app.
  if (useRuntimeConfig().public.appMode === 'admin') {
    return
  }
  if (!import.meta.dev && 'serviceWorker' in navigator) {
    const register = (): void => {
      navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch((error: unknown) => {
        console.warn('Service worker was not registered', error)
      })
    }
    if (document.readyState === 'complete') {
      register()
    }
    else {
      window.addEventListener('load', register, { once: true })
    }
  }
})
