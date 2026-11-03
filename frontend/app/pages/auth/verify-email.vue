<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'

/**
 * F-AUTH-02. The link from the e-mail opens this page with `?token=…`; the page confirms it.
 * Preview: `?state=verifying|success|error`. Without `state` the demo shows the spinner and then success.
 * Error TOKEN_INVALID (used, wrong or expired link) offers a new letter; the answer is always neutral.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.verify.meta') })

type VerifyState = 'verifying' | 'success' | 'error'

const route = useRoute()
const { toast } = useToast()
const validation = useIdentityValidation()
const resend = useResendTimer()

const queryState = typeof route.query.state === 'string' ? route.query.state : null
const status = ref<VerifyState>(
  queryState === 'success' || queryState === 'error' ? queryState : 'verifying',
)
const requested = ref(false)

onMounted(() => {
  if (queryState === null) {
    // Demo: a real page calls POST /api/auth/email/verify with the token.
    setTimeout(() => {
      status.value = 'success'
    }, 1400)
  }
})

const schema = z.object({ email: validation.email() })
const form = useForm({
  defaultValues: { email: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
    requested.value = true
    resend.restart()
  },
})
</script>

<template>
  <div aria-live="polite">
    <template v-if="status === 'verifying'">
      <OPageHeader
        :title="t('auth.verify.verifyingTitle')"
        :description="t('auth.verify.verifyingDescription')"
      />
      <div class="flex items-center gap-3 rounded-component bg-mint p-4 text-sm text-ink">
        <OSpinner
          :size="24"
          :label="t('auth.verify.verifyingTitle')"
        />
        {{ t('auth.verify.verifyingHint') }}
      </div>
    </template>

    <template v-else-if="status === 'success'">
      <OPageHeader
        :title="t('auth.verify.successTitle')"
        :description="t('auth.verify.successDescription')"
      />
      <div class="flex flex-col gap-6">
        <div class="flex items-center gap-4 rounded-component bg-success-bg p-4">
          <span class="grid size-12 shrink-0 place-items-center rounded-control bg-surface text-success">
            <OIcon
              name="checkcircle"
              :size="24"
            />
          </span>
          <p class="min-w-0 text-sm text-ink">
            {{ t('auth.verify.successHint') }}
          </p>
        </div>
        <OButton
          to="/auth/login"
          block
          size="lg"
        >
          {{ t('auth.verify.signIn') }}
        </OButton>
      </div>
    </template>

    <template v-else>
      <OPageHeader
        :title="t('auth.verify.errorTitle')"
        :description="t('auth.verify.errorDescription')"
      />
      <div class="flex flex-col gap-6">
        <OAlert
          tone="error"
          :title="t('auth.verify.tokenInvalid')"
        >
          {{ t('auth.verify.tokenInvalidBody') }}
        </OAlert>

        <OAlert
          v-if="requested"
          tone="success"
          :title="t('auth.verify.requestedTitle')"
        >
          {{ t('auth.verify.requestedBody') }}
          <template #actions>
            <OButton
              size="sm"
              variant="secondary"
              :disabled="!resend.canResend.value"
              @click="form.handleSubmit()"
            >
              {{ resend.canResend.value ? t('auth.verify.resend') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
            </OButton>
          </template>
        </OAlert>

        <OForm
          v-else
          :form="form"
        >
          <OFormInput
            name="email"
            type="email"
            :label="t('auth.common.email')"
            :hint="t('auth.verify.emailHint')"
            autocomplete="email"
            inputmode="email"
            autocapitalize="none"
            spellcheck="false"
          />
          <OFormSubmit
            block
            size="lg"
          >
            {{ t('auth.verify.sendNew') }}
          </OFormSubmit>
        </OForm>

        <p class="text-center text-sm text-muted">
          <NuxtLink
            to="/auth/login"
            class="font-semibold text-action hover:underline"
          >
            {{ t('auth.common.backToLogin') }}
          </NuxtLink>
        </p>
      </div>
    </template>
  </div>
</template>
