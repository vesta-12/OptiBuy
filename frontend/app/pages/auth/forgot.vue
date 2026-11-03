<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'

/**
 * F-AUTH-04, F-AUTH-06 · D-06. Recovery by e-mail (link) or phone (SMS code + new password on the same page).
 * The answer is ALWAYS the same neutral message: the screen never reveals whether the account exists.
 * Preview: `?channel=phone`, `?state=sent`.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.forgot.meta') })

type Channel = 'email' | 'phone'
type Phase = 'request' | 'sent' | 'done'

const route = useRoute()
const { toast } = useToast()
const validation = useIdentityValidation()
const resend = useResendTimer()

const channel = ref<Channel>(route.query.channel === 'phone' ? 'phone' : 'email')
const phase = ref<Phase>(route.query.state === 'sent' ? 'sent' : route.query.state === 'done' ? 'done' : 'request')
const sentTo = ref(route.query.state === 'sent' ? (channel.value === 'phone' ? '+7 700 000 00 08' : 'owner@example.test') : '')
const showPassword = ref(false)

const channelOptions = computed(() => [
  { value: 'email', label: t('auth.forgot.byEmail'), icon: 'mail' as const },
  { value: 'phone', label: t('auth.forgot.byPhone'), icon: 'phone' as const },
])

const notSent = () => toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })

const sendRequest = (target: string) => {
  notSent()
  sentTo.value = target.trim()
  phase.value = 'sent'
  resend.restart()
}

const emailSchema = z.object({ email: validation.email() })
const emailForm = useForm({
  defaultValues: { email: '' },
  validators: { onBlur: emailSchema, onSubmit: emailSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => sendRequest(value.email),
})

const phoneSchema = z.object({ phone: validation.phone() })
const phoneForm = useForm({
  defaultValues: { phone: '+7 ' },
  validators: { onBlur: phoneSchema, onSubmit: phoneSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => sendRequest(value.phone),
})

// Phone path: SMS code and the new password are entered on the same page (POST …/password/reset-by-phone).
const resetSchema = z.object({
  code: validation.code(),
  password: validation.newPassword(),
  confirm: z.string().min(1, t('auth.errors.confirmRequired')),
}).refine(value => value.password === value.confirm, {
  path: ['confirm'],
  message: t('auth.errors.passwordMismatch'),
})
const resetForm = useForm({
  defaultValues: { code: '', password: '', confirm: '' },
  validators: { onBlur: resetSchema, onSubmit: resetSchema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    notSent()
    phase.value = 'done'
  },
})

onMounted(() => {
  if (phase.value === 'sent') {
    resend.restart()
  }
})

const resendRequest = () => {
  notSent()
  resend.restart()
}
</script>

<template>
  <div>
    <!-- Request -->
    <template v-if="phase === 'request'">
      <OPageHeader
        :back="{ to: '/auth/login', label: t('auth.common.backToLogin') }"
        :title="t('auth.forgot.title')"
        :description="t('auth.forgot.description')"
      />
      <div class="flex flex-col gap-6">
        <OSegmented
          v-model="channel"
          :options="channelOptions"
          :label="t('auth.forgot.channelLabel')"
          class="self-start"
        />

        <div v-show="channel === 'email'">
          <OForm :form="emailForm">
            <OFormInput
              name="email"
              type="email"
              :label="t('auth.common.email')"
              autocomplete="email"
              inputmode="email"
              autocapitalize="none"
              spellcheck="false"
            />
            <OFormSubmit
              block
              size="lg"
            >
              {{ t('auth.forgot.sendLink') }}
            </OFormSubmit>
          </OForm>
        </div>

        <div v-show="channel === 'phone'">
          <OForm :form="phoneForm">
            <OFormInput
              name="phone"
              type="tel"
              :label="t('auth.common.phone')"
              :hint="t('auth.common.phoneHint')"
              placeholder="+7 700 000 00 00"
              autocomplete="tel"
              inputmode="tel"
            />
            <OFormSubmit
              block
              size="lg"
            >
              {{ t('auth.forgot.sendCode') }}
            </OFormSubmit>
          </OForm>
        </div>
      </div>
    </template>

    <!-- Sent: same neutral answer for every case -->
    <template v-else-if="phase === 'sent'">
      <OPageHeader
        :title="t('auth.forgot.sentTitle')"
        :description="channel === 'email' ? t('auth.forgot.sentEmail', { target: sentTo }) : t('auth.forgot.sentPhone', { target: sentTo })"
      />
      <div class="flex flex-col gap-6">
        <template v-if="channel === 'email'">
          <OButton
            variant="secondary"
            block
            :disabled="!resend.canResend.value"
            @click="resendRequest"
          >
            {{ resend.canResend.value ? t('auth.forgot.resendLink') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
          </OButton>
          <p class="text-center text-sm text-muted">
            {{ t('auth.register.demoLink') }}
            <NuxtLink
              to="/auth/reset"
              class="font-semibold text-action hover:underline"
            >
              {{ t('auth.register.demoLinkAction') }}
            </NuxtLink>
          </p>
        </template>

        <template v-else>
          <OForm :form="resetForm">
            <OFormInput
              name="code"
              :label="t('auth.phone.codeLabel')"
              :hint="t('auth.phone.codeHint')"
              placeholder="000000"
              autocomplete="one-time-code"
              inputmode="numeric"
              :maxlength="6"
            />
            <OFormField
              v-slot="field"
              name="password"
              :label="t('auth.reset.newPassword')"
              :hint="t('auth.common.passwordRules')"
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
              class="-mt-2 -ml-3 self-start"
              @click="showPassword = !showPassword"
            >
              {{ showPassword ? t('auth.common.hidePassword') : t('auth.common.showPassword') }}
            </OButton>
            <OFormSubmit
              block
              size="lg"
            >
              {{ t('auth.forgot.savePassword') }}
            </OFormSubmit>
          </OForm>
          <OButton
            variant="secondary"
            block
            :disabled="!resend.canResend.value"
            @click="resendRequest"
          >
            {{ resend.canResend.value ? t('auth.forgot.resendCode') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
          </OButton>
        </template>

        <OButton
          variant="ghost"
          block
          @click="phase = 'request'"
        >
          {{ t('auth.forgot.changeTarget') }}
        </OButton>
      </div>
    </template>

    <!-- Phone path finished -->
    <template v-else>
      <OPageHeader
        :title="t('auth.reset.doneTitle')"
        :description="t('auth.reset.doneDescription')"
      />
      <OButton
        to="/auth/login"
        block
        size="lg"
      >
        {{ t('auth.verify.signIn') }}
      </OButton>
    </template>
  </div>
</template>
