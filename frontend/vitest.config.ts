import { defineVitestConfig } from '@nuxt/test-utils/config'

export default defineVitestConfig({
  test: {
    environment: 'nuxt',
    environmentOptions: {
      nuxt: {
        domEnvironment: 'happy-dom',
        // D-42: the combined build, like the local stand: a guest at / goes to the sign-in page (no external navigation in tests).
        overrides: { runtimeConfig: { public: { appMode: 'all' } } },
      },
    },
    include: ['test/**/*.test.ts'],
  },
})
