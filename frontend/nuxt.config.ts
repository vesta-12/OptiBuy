import tailwindcss from '@tailwindcss/vite'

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
      ],
      link: [{ rel: 'icon', type: 'image/svg+xml', href: '/brand/OptiBuy_App_Icon.svg' }],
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
    public: {
      // Shows /dev/** preview pages in production builds (test stand only): NUXT_PUBLIC_DEV_PAGES=true.
      devPages: false,
    },
  },
  compatibilityDate: '2026-10-01',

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

  i18n: {
    defaultLocale: 'ru',
    strategy: 'no_prefix',
    locales: [{ code: 'ru', language: 'ru-RU', file: 'ru.json', name: 'Русский' }],
  },
})
