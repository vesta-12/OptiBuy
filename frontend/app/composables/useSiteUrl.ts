/** Public address of the site for sign-in links: `runtimeConfig.public.siteUrl`, else the current origin. */
export const useSiteUrl = (): string => {
  const configured = (useRuntimeConfig().public as Record<string, unknown>).siteUrl
  if (typeof configured === 'string' && configured.trim() !== '') {
    return configured.trim().replace(/\/+$/, '')
  }
  return import.meta.client ? window.location.origin : ''
}
