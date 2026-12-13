/** D-42: which side of OptiBuy this build serves (runtimeConfig.public.appMode, NUXT_PUBLIC_APP_MODE). */
export type AppMode = 'public' | 'admin' | 'all'

export const parseAppMode = (value: unknown): AppMode => (value === 'admin' || value === 'all' ? value : 'public')

/** Name of the backend's session cookie (docs/api/README.md). */
export const SESSION_COOKIE = 'OPTIBUY_SESSION'
