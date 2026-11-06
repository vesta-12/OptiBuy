<script setup lang="ts">
/**
 * Sign-in, registration, invitations and onboarding: one focused card on a calm canvas.
 * Desktop adds the brand panel beside it; on phones only the form remains (no decoration
 * pushes the fields below the fold).
 */
const { locale, setLocale } = useI18n()
</script>

<template>
  <div class="auth-canvas min-h-dvh bg-canvas px-4 py-5 text-ink sm:px-7 lg:px-10 lg:py-7">
    <header class="mx-auto mb-6 flex max-w-[1440px] flex-wrap items-center justify-between gap-3 lg:mb-8">
      <NuxtLink
        to="/"
        :aria-label="$t('auth.brand.home')"
        class="inline-flex shrink-0 rounded-field"
      >
        <OLogo class="h-8 w-auto sm:h-10" />
      </NuxtLink>
      <div class="ml-auto flex items-center gap-2 sm:gap-4">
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
    </header>
    <div class="mx-auto grid max-w-[1440px] items-start gap-5 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,1fr)] lg:gap-8">
      <OAuthStory class="lg:sticky lg:top-7" />
      <main class="relative flex min-w-0 flex-col rounded-panel border border-line bg-surface px-5 py-7 shadow-soft sm:px-9 sm:py-9 lg:min-h-[650px] lg:justify-center lg:px-10 xl:px-14">
        <div class="mb-6 flex items-center gap-3">
          <OIcon
            name="spark"
            tone="mint"
            :size="20"
          />
          <span class="text-xs font-medium tracking-wide text-muted">{{ $t('auth.common.welcome') }}</span>
          <span
            class="ml-auto size-2 rounded-full bg-pear"
            aria-hidden="true"
          />
        </div>
        <slot />
      </main>
    </div>
  </div>
</template>

<style scoped>
.auth-canvas { background-image: radial-gradient(var(--line) 0.7px, transparent 0.7px); background-size: 18px 18px; }
</style>
