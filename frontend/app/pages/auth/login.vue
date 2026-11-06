<script setup lang="ts">
import type { SignInMethodId } from '~/types/auth'
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoProviders } from '~/mocks/org'
import { homePathFor, useDemoSession } from '~/mocks/session'

/** C-01 · phone-first entry (decisions 06.11.2026).
 * Explicit demo providers until backend integration. No external authentication is performed.
 * Review later methods: ?providers=email,whatsapp; disabled methods: ?providers=none.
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
const emailOpen = ref(providers.value.password && Boolean(problem.value))
watch(() => providers.value.password, (enabled) => {
  if (!enabled) emailOpen.value = false
})
const selectMethod = async (method: SignInMethodId) => {
  if (method === 'email') {
    emailOpen.value = !emailOpen.value
    if (emailOpen.value) {
      await nextTick()
      document.querySelector<HTMLInputElement>('#email-sign-in input')?.focus()
    }
    return
  }
  const review = typeof route.query.providers === 'string' ? route.query.providers : undefined
  if (method === 'sms' || method === 'whatsapp') {
    await navigateTo({ path: '/auth/phone', query: { channel: method === 'sms' ? 'SMS' : 'WHATSAPP', ...(review ? { providers: review } : {}) } })
    return
  }
  // Demo transition only; a real provider will perform its verified callback on the server.
  await navigateTo({ path: '/auth/callback', query: { status: 'registration_required', source: method } })
}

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
</script>

<template>
  <div>
    <OPageHeader
      :title="t('auth.login.title')"
      :description="t('auth.login.description')"
    />

    <div class="flex flex-col gap-6">
      <p
        class="rounded-field bg-mint p-3 text-sm text-ink"
        role="note"
      >
        {{ t('auth.login.demoNotice') }}
      </p>
      <OSignInMethods
        :providers="providers"
        :email-open="emailOpen"
        @select="selectMethod"
      />
      <div
        v-if="providers.password && emailOpen"
        id="email-sign-in"
        class="flex flex-col gap-6"
      >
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
      </div>
      <p
        v-if="providers.password && emailOpen"
        class="text-center text-sm text-muted"
      >
        {{ t('auth.login.noAccount') }}
        <NuxtLink
          to="/auth/register"
          class="font-semibold text-action hover:underline"
        >
          {{ t('auth.login.createAccount') }}
        </NuxtLink>
      </p>
      <p
        v-else
        class="text-center text-sm text-muted"
      >
        {{ t('auth.login.newUserHint') }}
      </p>
    </div>
  </div>
</template>
