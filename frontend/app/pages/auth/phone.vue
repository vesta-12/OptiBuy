<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoProviders } from '~/mocks/org'
import { homePathFor, useDemoSession } from '~/mocks/session'

/**
 * F-AUTH-06, F-AUTH-08 · D-06, K-3. Sign-in and registration by phone: number → 6-digit code.
 * An unknown number ends in REGISTRATION_REQUIRED → /auth/complete. The channel switch appears only when WhatsApp
 * is enabled at this stand (stage 3). Demo codes: 123456 signs in, 000000 starts registration, any other is wrong.
 * Preview: `?step=code`, `?step=code&state=error`, `?providers=whatsapp`.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.phone.meta') })

type Step = 'phone' | 'code'
type Channel = 'SMS' | 'WHATSAPP'

const MAX_ATTEMPTS = 3

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const providers = useDemoProviders()
const validation = useIdentityValidation()
const resend = useResendTimer()

const step = ref<Step>(route.query.step === 'code' ? 'code' : 'phone')
const channel = ref<Channel>('SMS')
const phoneValue = ref(route.query.step === 'code' ? '+7 700 000 00 08' : '')
const attemptsLeft = ref(route.query.state === 'error' ? MAX_ATTEMPTS - 1 : MAX_ATTEMPTS)

const channelOptions = computed(() => [
  { value: 'SMS', label: t('auth.phone.sms') },
  { value: 'WHATSAPP', label: t('auth.phone.whatsapp') },
])
const channelName = computed(() => (channel.value === 'WHATSAPP' ? t('auth.phone.whatsapp') : t('auth.phone.sms')))
const locked = computed(() => attemptsLeft.value <= 0)

const phoneSchema = z.object({ phone: validation.phone() })
const phoneForm = useForm({
  defaultValues: { phone: '+7 ' },
  validators: { onBlur: phoneSchema, onSubmit: phoneSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
    phoneValue.value = value.phone.trim()
    attemptsLeft.value = MAX_ATTEMPTS
    step.value = 'code'
    resend.restart()
  },
})

const codeSchema = z.object({ code: validation.code() })
const codeForm = useForm({
  defaultValues: { code: '' },
  validators: { onBlur: codeSchema, onSubmit: codeSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    if (locked.value) {
      return
    }
    if (value.code === '123456') {
      toast({ title: t('auth.mock.title'), description: t('auth.mock.signedIn'), tone: 'info' })
      await navigateTo(homePathFor(session.kind.value))
      return
    }
    if (value.code === '000000') {
      // REGISTRATION_REQUIRED: the half-finished registration lives in the server session.
      await navigateTo('/auth/complete?source=phone')
      return
    }
    attemptsLeft.value -= 1
    applyServerErrors(codeForm, {
      status: 400,
      code: 'CODE_INVALID',
      errors: [{ field: 'code', message: attemptsLeft.value > 0 ? t('auth.phone.codeInvalid', { n: attemptsLeft.value }) : t('auth.phone.attemptsOver') }],
    })
  },
})

onMounted(() => {
  if (step.value === 'code') {
    resend.restart()
    if (route.query.state === 'error') {
      applyServerErrors(codeForm, {
        status: 400,
        code: 'CODE_INVALID',
        errors: [{ field: 'code', message: t('auth.phone.codeInvalid', { n: attemptsLeft.value }) }],
      })
    }
  }
})

const resendCode = () => {
  toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
  attemptsLeft.value = MAX_ATTEMPTS
  codeForm.reset()
  resend.restart()
}

const changeNumber = () => {
  codeForm.reset()
  step.value = 'phone'
}
</script>

<template>
  <div>
    <template v-if="step === 'phone'">
      <OPageHeader
        :back="{ to: '/auth/login', label: t('auth.common.backToLogin') }"
        :title="t('auth.phone.title')"
        :description="t('auth.phone.description')"
      />
      <OForm :form="phoneForm">
        <OSegmented
          v-if="providers.phone.whatsapp"
          v-model="channel"
          :options="channelOptions"
          :label="t('auth.phone.channelLabel')"
          class="self-start"
        />
        <OFormInput
          name="phone"
          type="tel"
          :label="t('auth.common.phone')"
          :hint="t('auth.common.phoneHint')"
          placeholder="+7 700 000 00 00"
          autocomplete="tel"
          inputmode="tel"
          required
        />
        <p class="text-xs text-muted">
          {{ t('auth.phone.consentHint', { channel: channelName }) }}
        </p>
        <OFormSubmit
          block
          size="lg"
        >
          {{ t('auth.phone.getCode') }}
        </OFormSubmit>
      </OForm>
    </template>

    <template v-else>
      <OPageHeader
        :title="t('auth.phone.codeTitle')"
        :description="t('auth.phone.codeDescription', { channel: channelName, phone: phoneValue })"
      />
      <div class="flex flex-col gap-6">
        <OAlert
          v-if="locked"
          tone="error"
          :title="t('auth.phone.attemptsOver')"
        >
          {{ t('auth.phone.attemptsOverBody') }}
        </OAlert>
        <OForm :form="codeForm">
          <OFormInput
            name="code"
            :label="t('auth.phone.codeLabel')"
            :hint="t('auth.phone.codeHint')"
            placeholder="000000"
            autocomplete="one-time-code"
            inputmode="numeric"
            :maxlength="6"
            :disabled="locked"
            required
          />
          <OFormSubmit
            block
            size="lg"
            :disabled="locked"
          >
            {{ t('auth.phone.submit') }}
          </OFormSubmit>
        </OForm>
        <div class="flex flex-col gap-3">
          <OButton
            variant="secondary"
            block
            :disabled="!resend.canResend.value"
            @click="resendCode"
          >
            {{ resend.canResend.value ? t('auth.phone.resend') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
          </OButton>
          <OButton
            variant="ghost"
            block
            @click="changeNumber"
          >
            {{ t('auth.phone.changeNumber') }}
          </OButton>
        </div>
        <p class="text-center text-xs text-muted">
          {{ t('auth.phone.demoCodes') }}
        </p>
      </div>
    </template>
  </div>
</template>
