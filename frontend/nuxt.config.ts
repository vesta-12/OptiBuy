import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'

const fromRoot = (path: string): string => fileURLToPath(new URL(path, import.meta.url))

const I18N_AREAS = [
  'base', 'ui', 'shell', 'auth', 'account', 'org', 'home', 'catalog-pages',
  'cart', 'purchases', 'my-suppliers', 'reports', 'supplier', 'admin', 'tour', 'pwa',
]

export default defineNuxtConfig({

  modules: [
    '@nuxt/eslint',
    '@nuxt/fonts',
    '@nuxt/test-utils/module',
    '@nuxtjs/color-mode',
    '@nuxtjs/i18n',
    '@vueuse/nuxt',
  ],

  // O-prefixed component names are part of the file name (OButton.vue → <OButton>),
  // so they are greppable and identical in templates and imports.
  components: [
    { path: '~/components', pathPrefix: false },
  ],
  devtools: { enabled: true },

  app: {
    head: {
      htmlAttrs: { lang: 'ru' },
      title: 'OptiBuy',
      meta: [
        { name: 'viewport', content: 'width=device-width, initial-scale=1, viewport-fit=cover' },
        { name: 'color-scheme', content: 'light dark' },
        // D-41 (PWA): theme-color comes from plugins/theme-color.ts (tokens.css), not from here.
        { name: 'mobile-web-app-capable', content: 'yes' },
        { name: 'apple-mobile-web-app-capable', content: 'yes' },
        { name: 'apple-mobile-web-app-title', content: 'OptiBuy' },
        { name: 'apple-mobile-web-app-status-bar-style', content: 'default' },
      ],
      link: [
        { rel: 'icon', type: 'image/svg+xml', href: '/brand/OptiBuy_App_Icon.svg' },
        { rel: 'manifest', href: '/manifest.webmanifest' },
        { rel: 'apple-touch-icon', href: '/icons/apple-touch-icon.png' },
      ],
    },
  },

  css: ['~/assets/css/main.css'],

  // tokens.css switches themes by [data-theme], so color-mode writes data-theme on <html>.
  colorMode: {
    dataValue: 'theme',
    classSuffix: '',
    preference: 'system',
    fallback: 'light',
    storageKey: 'optibuy-color-mode',
  },

  runtimeConfig: {
    // Server-only: where the Nitro proxy forwards /api/** (override with NUXT_API_PROXY_TARGET).
    apiProxyTarget: 'http://localhost:8080',
    // Largest non-multipart body the proxy forwards (NUXT_API_MAX_BODY_BYTES); equal to the backend's MAX_REQUEST_BODY_SIZE.
    apiMaxBodyBytes: 1048576,
    // How long the proxy waits for a sleeping backend (Render free plan) before 503 SERVICE_STARTING (NUXT_API_COLD_START_WAIT_MS); 0 = off.
    apiColdStartWaitMs: 20000,
    public: {
      // D-42: which side this build serves (NUXT_PUBLIC_APP_MODE): 'public' (cafes and suppliers, landing, no /admin),
      // 'admin' (staff panel only) or 'all' (local stand and tests: everything together).
      appMode: 'public',
      // Public address of the site / of the admin panel (NUXT_PUBLIC_SITE_URL, NUXT_PUBLIC_ADMIN_URL); empty = unknown.
      siteUrl: '',
      adminUrl: '',
      // Shows /dev/** preview pages in production builds (test stand only): NUXT_PUBLIC_DEV_PAGES=true.
      devPages: false,
      // Q-06: the browser pings this URL (no-cors, every 20 s) while the starting page is shown, to wake a sleeping backend
      // (NUXT_PUBLIC_BACKEND_WAKE_URL; empty = off). On Render: the backend's public URL + /api/auth/csrf.
      backendWakeUrl: '',
      // D-37: map provider order for the supplier address (NUXT_PUBLIC_MAP_PROVIDERS): twogis needs a key and a point, yandex and google are keyless.
      mapProviders: 'twogis,yandex,google',
      // 2GIS MapGL key (NUXT_PUBLIC_TWOGIS_MAP_KEY); empty = 2GIS is skipped. A browser key, it is public by design.
      twogisMapKey: '',
    },
  },

  // D-42: self-registration is closed; the old address leads to the application form on the landing page.
  routeRules: {
    // Files of the landing have no hash in their names: the browser must ask whether they changed.
    '/landing/script.js': { headers: { 'cache-control': 'no-cache' } },
    '/landing/styles.css': { headers: { 'cache-control': 'no-cache' } },
    '/landing/apply.js': { headers: { 'cache-control': 'no-cache' } },
    '/landing/apply.css': { headers: { 'cache-control': 'no-cache' } },
    '/auth/register': { redirect: { to: '/#apply', statusCode: 302 } },
  },
  compatibilityDate: '2026-10-01',

  // D-41: /offline.html is built at runtime from the app's own tokens, texts and logo (no copies).
  nitro: {
    serverAssets: [
      { baseName: 'pwa-css', dir: fromRoot('./app/assets/css') },
      { baseName: 'pwa-locales', dir: fromRoot('./i18n/locales') },
      { baseName: 'pwa-brand', dir: fromRoot('./public/brand') },
      // D-42: the landing page, served as the answer of `/` for a visitor without a session (server/middleware/landing.ts).
      { baseName: 'landing', dir: fromRoot('./server/assets/landing') },
    ],
  },

  vite: {
    plugins: [tailwindcss()],
  },

  eslint: {
    config: {
      stylistic: true,
    },
  },

  fonts: {
    defaults: {
      weights: [400, 500, 600, 700],
      subsets: ['cyrillic', 'latin'],
    },
    families: [
      { name: 'Onest', provider: 'google' },
      { name: 'Unbounded', provider: 'google' },
    ],
  },

  // One message file per area (i18n/locales/<locale>/<area>.json) so screens can be built in
  // parallel without editing one shared file. Each file owns its own top-level keys.
  // kk (D-17) falls back to ru until the translation lands (i18n.config.ts).
  i18n: {
    defaultLocale: 'ru',
    strategy: 'no_prefix',
    detectBrowserLanguage: { useCookie: true, cookieKey: 'optibuy-locale', redirectOn: 'root' },
    locales: [
      { code: 'ru', language: 'ru-RU', name: 'Русский', files: I18N_AREAS.map(area => `ru/${area}.json`) },
      { code: 'kk', language: 'kk-KZ', name: 'Қазақша', files: I18N_AREAS.map(area => `kk/${area}.json`) },
    ],
  },
})
