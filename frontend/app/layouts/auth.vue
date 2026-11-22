<script setup lang="ts">
/**
 * Sign-in, registration, invitations and onboarding: one focused card on a calm canvas.
 * Desktop adds the brand panel beside it; on phones only the form remains (no decoration
 * pushes the fields below the fold).
 */

const { locale } = useI18n()
const { switchTo } = useLocaleSwitch()
const languages: { code: 'ru' | 'kk', label: string }[] = [
  { code: 'ru', label: 'Рус' },
  { code: 'kk', label: 'Қаз' },
]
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
      <div class="mb-8 flex items-center justify-between gap-4">
        <NuxtLink
          to="/"
          class="lg:invisible"
          :aria-label="$t('auth.brand.home')"
        >
          <OLogo class="h-8 w-auto" />
        </NuxtLink>
        <div class="flex flex-wrap items-center justify-end gap-2">
          <div
            role="group"
            :aria-label="$t('auth.brand.language')"
            class="inline-flex gap-1 rounded-control border border-line bg-surface p-1"
          >
            <OButton
              v-for="option in languages"
              :key="option.code"
              size="sm"
              :lang="option.code"
              :variant="locale === option.code ? 'tonal' : 'ghost'"
              :aria-pressed="locale === option.code"
              @click="switchTo(option.code)"
            >
              {{ option.label }}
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
