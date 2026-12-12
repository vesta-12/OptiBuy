<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'

/**
 * F-AUTH-10 · D-42. Change of the password on the real API (`POST /api/auth/me/password`): the other sessions of the
 * user end and the temporary-password flag goes. With `?first=1` (a temporary password from the team) this is the only
 * open page until the password is changed (the route guard); the person is then taken to the cabinet.
 * Active sessions and sign-in methods have no backend yet and are not shown.
 */
const { t } = useI18n()
useHead({ title: () => t('account.security.meta') })

const route = useRoute()
const api = useApi()
const session = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const validation = useIdentityValidation()

const first = computed(() => route.query.first === '1' || session.me.value?.mustChangePassword === true)
const showPassword = ref(false)

const schema = z.object({
  currentPassword: z.string().min(1, t('auth.errors.passwordRequired')),
  newPassword: validation.newPassword(),
  confirm: z.string().min(1, t('auth.errors.confirmRequired')),
}).refine(value => value.newPassword === value.confirm, {
  path: ['confirm'],
  message: t('auth.errors.passwordMismatch'),
})

const form = useForm({
  defaultValues: { currentPassword: '', newPassword: '', confirm: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    try {
      await api('/api/auth/me/password', {
        method: 'POST',
        body: { currentPassword: value.currentPassword, newPassword: value.newPassword },
      })
      form.reset()
      toast({ title: t('account.security.passwordChanged'), description: t('account.security.passwordChangedBody'), tone: 'success' })
      // The flag comes off: read `me` again (also refreshes the session after the other sessions were closed).
      const me = await session.load(true)
      if (first.value) {
        await navigateTo(session.kind.value ? session.homePath.value : '/onboarding', { replace: true })
      }
      else if (me?.mustChangePassword) {
        await navigateTo({ path: '/account/security', query: { first: '1' } })
      }
    }
    catch (error) {
      handle(error, { form, title: t('account.security.failed') })
    }
  },
})
</script>

<template>
  <div>
    <OPageHeader
      :back="first ? undefined : { to: '/account', label: t('account.security.back') }"
      :title="first ? t('account.security.firstTitle') : t('account.security.title')"
      :description="first ? t('account.security.firstDescription') : t('account.security.description')"
    />

    <div class="grid max-w-3xl gap-6">
      <OAlert
        v-if="first"
        tone="warn"
        :title="t('account.security.firstAlertTitle')"
      >
        {{ t('account.security.firstAlertBody') }}
      </OAlert>

      <OCard
        as="section"
        aria-labelledby="security-password"
        padding="lg"
      >
        <div>
          <h2
            id="security-password"
            class="font-display text-lg font-semibold text-ink"
          >
            {{ t('account.security.passwordTitle') }}
          </h2>
          <p class="mt-1 text-sm text-muted">
            {{ t('account.security.passwordDescription') }}
          </p>
        </div>
        <OForm :form="form">
          <OFormField
            v-slot="field"
            name="currentPassword"
            :label="first ? t('account.security.temporaryPassword') : t('account.security.currentPassword')"
            required
          >
            <OInput
              :id="field.id"
              :model-value="(field.value as string)"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="current-password"
              :described-by="field.describedBy"
              :invalid="field.invalid"
              @update:model-value="field.setValue"
              @blur="field.onBlur"
            />
          </OFormField>
          <OFormField
            v-slot="field"
            name="newPassword"
            :label="t('auth.reset.newPassword')"
            :hint="t('auth.common.passwordRules')"
            required
          >
            <OInput
              :id="field.id"
              :model-value="(field.value as string)"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="new-password"
              :described-by="field.describedBy"
              :invalid="field.invalid"
              @update:model-value="field.setValue"
              @blur="field.onBlur"
            />
          </OFormField>
          <OFormField
            v-slot="field"
            name="confirm"
            :label="t('auth.reset.confirm')"
            required
          >
            <OInput
              :id="field.id"
              :model-value="(field.value as string)"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="new-password"
              :described-by="field.describedBy"
              :invalid="field.invalid"
              @update:model-value="field.setValue"
              @blur="field.onBlur"
            />
          </OFormField>
          <OButton
            variant="ghost"
            size="sm"
            icon-left="eye"
            :aria-pressed="showPassword"
            class="-mt-1 -ml-3 self-start"
            @click="showPassword = !showPassword"
          >
            {{ showPassword ? t('auth.common.hidePassword') : t('auth.common.showPassword') }}
          </OButton>
          <p class="text-xs text-muted">
            {{ t('account.security.passwordNote') }}
          </p>
          <OFormSubmit class="self-start">
            {{ t('account.security.passwordSubmit') }}
          </OFormSubmit>
        </OForm>
      </OCard>
    </div>
  </div>
</template>
