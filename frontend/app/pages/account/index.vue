<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import type { Me } from '~/utils/api-types'

/**
 * F-AUTH-10 · D-17, D-42. Profile of the person (not of the organization), on the real API:
 * name and phone (`PATCH /api/auth/me`), interface language and colour theme (kept in this browser), the e-mail
 * (read-only: accounts are created by the team) and the anonymous statistics switch (D-40).
 * Sign-in methods, e-mail change and account deletion have no backend yet and are not shown.
 */
const { t, locale } = useI18n()
const { switchTo } = useLocaleSwitch()
useHead({ title: () => t('account.meta') })

const api = useApi()
const session = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const validation = useIdentityValidation()
const colorMode = useColorMode()
const { enabled: analyticsEnabled, setEnabled: setAnalyticsEnabled } = useAnalyticsPreference()

const me = computed(() => session.me.value)

const optionalPhone = z.string().refine(
  value => value.replace(/\D/g, '').length <= 1 || isKazakhstanPhone(value),
  t('auth.errors.phoneInvalid'),
)
const schema = z.object({
  displayName: validation.displayName(),
  phone: optionalPhone,
  locale: z.enum(['ru', 'kk']),
  theme: z.enum(['system', 'light', 'dark']),
})

const form = useForm({
  defaultValues: {
    displayName: me.value?.displayName ?? '',
    phone: me.value?.phone ?? '',
    locale: (locale.value === 'kk' ? 'kk' : 'ru') as string,
    theme: colorMode.preference as string,
  },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const phone = value.phone.replace(/\D/g, '').length > 1 ? value.phone.trim() : null
    try {
      const body: { displayName: string, phone?: string | null } = { displayName: value.displayName.trim() }
      if (phone !== (me.value?.phone ?? null)) {
        body.phone = phone
      }
      session.me.value = await api<Me>('/api/auth/me', { method: 'PATCH', body })
      colorMode.preference = value.theme
      toast({ title: t('account.profile.saved'), tone: 'success' })
      if (value.locale !== locale.value) {
        // The page reloads in the new language.
        await switchTo(value.locale === 'kk' ? 'kk' : 'ru')
      }
    }
    catch (error) {
      handle(error, { form, title: t('account.profile.failed') })
    }
  },
})

const localeOptions = [
  { value: 'ru', label: 'Русский' },
  { value: 'kk', label: 'Қазақша' },
]
const themeOptions = computed(() => [
  { value: 'system', label: t('account.profile.themes.system') },
  { value: 'light', label: t('account.profile.themes.light') },
  { value: 'dark', label: t('account.profile.themes.dark') },
])
</script>

<template>
  <div>
    <OPageHeader
      :title="t('account.title')"
      :description="t('account.description')"
    >
      <template #actions>
        <OButton
          to="/account/security"
          variant="secondary"
          icon-left="lock"
        >
          {{ t('account.toSecurity') }}
        </OButton>
      </template>
    </OPageHeader>

    <div class="grid max-w-3xl gap-6">
      <OCard
        as="section"
        aria-labelledby="account-profile"
        padding="lg"
      >
        <h2
          id="account-profile"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.profile.title') }}
        </h2>
        <OForm :form="form">
          <OFormInput
            name="displayName"
            :label="t('account.profile.displayName')"
            :hint="t('account.profile.displayNameHint')"
            autocomplete="name"
            required
          />
          <OFormInput
            name="phone"
            type="tel"
            :label="t('account.contacts.phone')"
            :hint="t('account.profile.phoneHint')"
            placeholder="+7 700 000 00 00"
            autocomplete="tel"
            inputmode="tel"
          />
          <OFormSelect
            name="locale"
            :label="t('account.profile.locale')"
            :hint="t('account.profile.localeHint')"
            :options="localeOptions"
          />
          <OFormSelect
            name="theme"
            :label="t('account.profile.theme')"
            :options="themeOptions"
          />
          <OFormSubmit class="self-start">
            {{ t('account.profile.save') }}
          </OFormSubmit>
        </OForm>
      </OCard>

      <OCard
        as="section"
        aria-labelledby="account-email"
        padding="lg"
      >
        <h2
          id="account-email"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.contacts.title') }}
        </h2>
        <div class="flex items-center gap-4">
          <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action">
            <OIcon
              name="mail"
              :size="20"
            />
          </span>
          <div class="min-w-0">
            <p class="text-xs text-muted">
              {{ t('account.contacts.email') }}
            </p>
            <p class="truncate text-sm font-medium text-ink">
              {{ me?.email }}
            </p>
          </div>
        </div>
        <p class="text-xs text-muted">
          {{ t('account.contacts.emailFixed') }}
        </p>
      </OCard>

      <OCard
        as="section"
        aria-labelledby="account-analytics"
        padding="lg"
      >
        <h2
          id="account-analytics"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('account.analytics.title') }}
        </h2>
        <OSwitch
          :model-value="analyticsEnabled"
          :label="t('account.analytics.switchLabel')"
          :description="t('account.analytics.description')"
          data-test="analytics-switch"
          @update:model-value="setAnalyticsEnabled"
        />
        <p class="text-xs text-muted">
          {{ t('account.analytics.deviceNote') }} {{ t('account.analytics.activityNote') }}
        </p>
      </OCard>
    </div>
  </div>
</template>
