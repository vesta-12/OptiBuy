<script setup lang="ts">
/**
 * Sign-in, registration, invitations and onboarding: one focused card on a calm canvas.
 * Desktop adds the brand panel beside it; on phones only the form remains (no decoration
 * pushes the fields below the fold).
 */
const { locale, setLocale } = useI18n()
</script>

<template>
  <div class="grid min-h-dvh bg-canvas text-ink lg:grid-cols-[minmax(0,1fr)_minmax(0,32rem)]">
    <aside class="relative hidden overflow-hidden bg-brand p-12 text-white lg:flex lg:flex-col lg:justify-between">
      <OLogo
        variant="white"
        class="h-9 w-auto self-start"
      />
      <div class="max-w-md">
        <p class="font-display text-4xl leading-tight font-semibold text-balance">
          {{ $t('auth.brand.title') }}
        </p>
        <p class="mt-4 text-base opacity-90">
          {{ $t('auth.brand.subtitle') }}
        </p>
      </div>
      <p class="text-sm opacity-80">
        {{ $t('auth.brand.footer') }}
      </p>
    </aside>
    <main class="flex flex-col px-4 py-8 sm:px-8">
      <div class="mb-8 flex flex-wrap items-center justify-between gap-3">
        <NuxtLink
          to="/"
          class="lg:invisible"
          :aria-label="$t('auth.brand.home')"
        >
          <OLogo class="h-8 w-auto" />
        </NuxtLink>
        <div class="ml-auto flex items-center gap-2">
          <div
            role="group"
            :aria-label="$t('auth.common.language')"
            class="flex gap-1"
          >
            <OButton
              size="sm"
              :variant="locale === 'ru' ? 'secondary' : 'ghost'"
              :aria-pressed="locale === 'ru'"
              lang="ru"
              aria-label="Русский"
              @click="setLocale('ru')"
            >
              RU
            </OButton>
            <OButton
              size="sm"
              :variant="locale === 'kk' ? 'secondary' : 'ghost'"
              :aria-pressed="locale === 'kk'"
              lang="kk"
              aria-label="Қазақша"
              @click="setLocale('kk')"
            >
              ҚАЗ
            </OButton>
          </div>
          <OThemeToggle />
        </div>
      </div>
      <div class="mx-auto flex w-full max-w-md flex-1 flex-col justify-center">
        <slot />
      </div>
    </main>
  </div>
</template>
