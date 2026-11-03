<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoProviders } from '~/mocks/org'
import { homePathFor, useDemoSession } from '~/mocks/session'

/**
 * F-AUTH-03, F-AUTH-05, F-AUTH-07, F-AUTH-08 · C-01.
 * One short form (e-mail + password) and the other ways in below it. Wrong credentials always get the
 * same message (INVALID_CREDENTIALS): the screen never says whether the e-mail exists.
 * Preview: `?state=error` (wrong pair), `?state=unverified` (EMAIL_NOT_VERIFIED), `?providers=apple,whatsapp`.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.login.meta') })

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const providers = useDemoProviders()
const validation = useIdentityValidation()
const resend = useResendTimer()

type LoginProblem = 'invalid' | 'unverified' | null
const problem = ref<LoginProblem>(
  route.query.state === 'error' ? 'invalid' : route.query.state === 'unverified' ? 'unverified' : null,
)
const showPassword = ref(false)

const schema = z.object({
  email: validation.email(),
  password: z.string().min(1, t('auth.errors.passwordRequired')),
})

const form = useForm({
  defaultValues: { email: '', password: '' },
  validators: { onBlur: schema, onSubmit: schema },
  // The button stays active: pressing it is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: async () => {
    problem.value = null
    toast({ title: t('auth.mock.title'), description: t('auth.mock.signedIn'), tone: 'info' })
    await navigateTo(homePathFor(session.kind.value))
  },
})

const resendEmail = () => {
  toast({ title: t('auth.mock.title'), description: t('auth.login.unverified.sent'), tone: 'info' })
  resend.restart()
}

const hasOtherWays = computed(() =>
  providers.value.phone.sms || providers.value.phone.whatsapp || providers.value.google
  || providers.value.telegram.enabled || providers.value.apple)
</script>

<template>
  <div>
    <OPageHeader
      :title="t('auth.login.title')"
      :description="t('auth.login.description')"
    />

    <div class="flex flex-col gap-6">
      <OAlert
        v-if="problem === 'invalid'"
        tone="error"
        :title="t('auth.login.invalid.title')"
      >
        {{ t('auth.login.invalid.body') }}
      </OAlert>
      <OAlert
        v-else-if="problem === 'unverified'"
        tone="warn"
        :title="t('auth.login.unverified.title')"
      >
        {{ t('auth.login.unverified.body') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="mail"
            :disabled="!resend.canResend.value"
            @click="resendEmail"
          >
            {{ resend.canResend.value ? t('auth.login.unverified.resend') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
          </OButton>
        </template>
      </OAlert>

      <OForm :form="form">
        <OFormInput
          name="email"
          type="email"
          :label="t('auth.common.email')"
          autocomplete="email"
          inputmode="email"
          autocapitalize="none"
          spellcheck="false"
        />
        <OFormField
          v-slot="field"
          name="password"
          :label="t('auth.common.password')"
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
        <div class="-mt-1 flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <OButton
            variant="ghost"
            size="sm"
            icon-left="eye"
            :aria-pressed="showPassword"
            class="-ml-3"
            @click="showPassword = !showPassword"
          >
            {{ showPassword ? t('auth.common.hidePassword') : t('auth.common.showPassword') }}
          </OButton>
          <NuxtLink
            to="/auth/forgot"
            class="inline-flex min-h-9 items-center rounded-control text-sm font-medium text-action hover:underline"
          >
            {{ t('auth.login.forgot') }}
          </NuxtLink>
        </div>
        <OFormSubmit
          block
          size="lg"
        >
          {{ t('auth.login.submit') }}
        </OFormSubmit>
      </OForm>

      <template v-if="hasOtherWays">
        <p class="flex items-center gap-3 text-xs text-muted before:h-px before:flex-1 before:bg-line after:h-px after:flex-1 after:bg-line">
          {{ t('auth.common.or') }}
        </p>
        <div class="flex flex-col gap-3">
          <OButton
            v-if="providers.phone.sms || providers.phone.whatsapp"
            to="/auth/phone"
            variant="secondary"
            icon-left="phone"
            block
          >
            {{ t('auth.login.withPhone') }}
          </OButton>
          <OButton
            v-if="providers.google"
            to="/auth/callback?status=signed_in"
            variant="secondary"
            block
          >
            {{ t('auth.login.withGoogle') }}
          </OButton>
          <OButton
            v-if="providers.telegram.enabled"
            to="/auth/callback?status=registration_required&source=telegram"
            variant="secondary"
            block
          >
            {{ t('auth.login.withTelegram') }}
          </OButton>
          <OButton
            v-if="providers.apple"
            to="/auth/callback?status=signed_in"
            variant="secondary"
            block
          >
            {{ t('auth.login.withApple') }}
          </OButton>
        </div>
      </template>

      <p class="text-center text-sm text-muted">
        {{ t('auth.login.noAccount') }}
        <NuxtLink
          to="/auth/register"
          class="font-semibold text-action hover:underline"
        >
          {{ t('auth.login.createAccount') }}
        </NuxtLink>
      </p>
    </div>
  </div>
</template>
