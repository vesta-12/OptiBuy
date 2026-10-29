/**
 * Developer preview pages (/dev/**) are hidden unless NUXT_PUBLIC_DEV_PAGES=true
 * or the app runs in `nuxt dev`. UI guide §4: demo tooling must not leak into the product.
 */
export default defineNuxtRouteMiddleware(() => {
  const { devPages } = useRuntimeConfig().public
  if (!import.meta.dev && !devPages) {
    return abortNavigation(createError({ statusCode: 404, statusMessage: 'Not Found' }))
  }
})
