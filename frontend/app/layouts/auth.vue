<script setup lang="ts">
/**
 * Sign-in, registration, invitations and onboarding: one focused form on a calm canvas.
 * Desktop (lg+): an illustrated brand panel beside the form. Below lg: the mobile illustration
 * is the page background; the form starts under its products (spacer keeps fields clear of them).
 * Each <picture> loads its file only inside its own breakpoint (the fallback <img> is a 1px gif).
 */

const BLANK_PIXEL = 'data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=='

const { locale } = useI18n()
const { switchTo } = useLocaleSwitch()
const languages: { code: 'ru' | 'kk', label: string }[] = [
  { code: 'ru', label: 'Рус' },
  { code: 'kk', label: 'Қаз' },
]
</script>

<template>
  <div class="relative isolate grid min-h-dvh overflow-x-clip bg-canvas text-ink lg:grid-cols-[minmax(0,1.6fr)_minmax(24rem,32rem)]">
    <!-- Phones and tablets: illustration as the page background (decorative). -->
    <picture
      class="pointer-events-none absolute inset-0 -z-10 mx-auto block max-w-xl min-[576px]:[mask-image:linear-gradient(to_right,transparent,black_14%,black_86%,transparent)] lg:hidden"
      aria-hidden="true"
    >
      <source
        media="(max-width: 1023px)"
        srcset="/banners/auth-mobile.webp"
        type="image/webp"
      >
      <img
        :src="BLANK_PIXEL"
        alt=""
        width="851"
        height="1848"
        class="size-full object-cover object-top opacity-100 dark:opacity-[0.16]"
      >
    </picture>

    <!-- Desktop: the aside always uses light tokens, because the illustration is light in both themes. -->
    <aside
      data-theme="light"
      class="relative hidden overflow-hidden bg-canvas text-ink lg:flex lg:flex-col lg:justify-between"
    >
      <picture
        class="pointer-events-none absolute inset-0 -z-0 block"
        aria-hidden="true"
      >
        <source
          media="(min-width: 1024px)"
          srcset="/banners/auth-wide.webp"
          type="image/webp"
        >
        <img
          :src="BLANK_PIXEL"
          alt=""
          width="1666"
          height="944"
          class="size-full object-cover object-[45%_bottom]"
        >
      </picture>
      <div class="relative flex min-h-dvh flex-col justify-between p-12">
        <!-- The coloured logo: the light-theme file is used directly, since the aside is always light. -->
        <span class="inline-flex h-9 self-start">
          <img
            src="/brand/OptiBuy_Logo_Light.svg"
            alt="OptiBuy"
            class="h-full w-auto"
          >
        </span>
        <div class="max-w-lg">
          <p class="font-display text-4xl leading-tight font-semibold text-balance text-ink">
            {{ $t('auth.brand.title') }}
          </p>
          <p class="mt-4 max-w-[28rem] text-base text-muted">
            {{ $t('auth.brand.subtitle') }}
          </p>
        </div>
        <p class="text-sm font-medium text-white [text-shadow:0_1px_3px_rgb(0_0_0/0.45)]">
          {{ $t('auth.brand.footer') }}
        </p>
      </div>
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
        <div class="flex flex-wrap items-center justify-end gap-2 min-[380px]:flex-nowrap">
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
      <!-- Below lg the form starts under the illustration's products (about 90% of its width). -->
      <div
        class="h-[max(0px,calc(min(100vw,36rem)*0.9-6.5rem))] shrink-0 lg:hidden"
        aria-hidden="true"
      />
      <div class="mx-auto flex w-full max-w-md flex-1 flex-col justify-center">
        <slot />
      </div>
    </main>
  </div>
</template>
