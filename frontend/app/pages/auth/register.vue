<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { RadioGroupIndicator, RadioGroupItem, RadioGroupRoot } from 'reka-ui'
import { z } from 'zod'
import type { IconName } from '~/utils/icons'

/**
 * F-AUTH-01 · K-5, D-06. Account type, name, e-mail, password, consent — then «Проверьте почту».
 * Account type is chosen with two large cards because one account never mixes cafe and supplier.
 * EMAIL_TAKEN is shown at the e-mail field, not on a separate page.
 * Preview: `?state=sent` (success screen), `?state=email-taken` (server error on submit).
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.register.meta') })

const route = useRoute()
const { toast } = useToast()
const validation = useIdentityValidation()
const resend = useResendTimer()

const passwordMin = PASSWORD_MIN_LENGTH
const showPassword = ref(false)
const sent = ref(route.query.state === 'sent')
const sentTo = ref(route.query.state === 'sent' ? 'owner@example.test' : '')

const accountTypes = computed<{ value: string, icon: IconName, title: string, description: string }[]>(() => [
  { value: 'CAFE', icon: 'coffee', title: t('auth.accountType.cafe.title'), description: t('auth.accountType.cafe.description') },
  { value: 'SUPPLIER', icon: 'truck', title: t('auth.accountType.supplier.title'), description: t('auth.accountType.supplier.description') },
])

const schema = z.object({
  accountType: validation.accountType(),
  displayName: validation.displayName(),
  email: validation.email(),
  password: validation.newPassword(),
  acceptTerms: validation.accepted(),
})

const form = useForm({
  defaultValues: {
    accountType: null as 'CAFE' | 'SUPPLIER' | null,
    displayName: '',
    email: '',
    password: '',
    acceptTerms: false,
  },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (value.email.trim().toLowerCase() === 'taken@example.test' || route.query.state === 'email-taken') {
      applyServerErrors(form, {
        status: 409,
        code: 'EMAIL_TAKEN',
        errors: [{ field: 'email', message: t('auth.register.emailTaken') }],
      })
      return
    }
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
    sentTo.value = value.email.trim()
    sent.value = true
    resend.restart()
  },
})

onMounted(() => {
  if (sent.value) {
    resend.restart()
  }
})

const resendEmail = () => {
  toast({ title: t('auth.mock.title'), description: t('auth.verify.resent'), tone: 'info' })
  resend.restart()
}

const showDocument = () => {
  toast({ title: t('auth.mock.title'), description: t('auth.register.documentSoon'), tone: 'info' })
}

const lengthOf = (value: unknown) => (typeof value === 'string' ? value.length : 0)
</script>

<template>
  <div v-if="sent">
    <OPageHeader
      :title="t('auth.register.sentTitle')"
      :description="t('auth.register.sentDescription', { email: sentTo })"
    />
    <div class="flex flex-col gap-6">
      <div class="flex items-center gap-4 rounded-component bg-mint p-4">
        <span class="grid size-12 shrink-0 place-items-center rounded-control bg-surface text-action">
          <OIcon
            name="mail"
            :size="24"
          />
        </span>
        <p class="min-w-0 text-sm text-ink">
          {{ t('auth.register.sentHint') }}
        </p>
      </div>
      <div class="flex flex-col gap-3">
        <OButton
          variant="secondary"
          block
          :disabled="!resend.canResend.value"
          @click="resendEmail"
        >
          {{ resend.canResend.value ? t('auth.verify.resend') : t('auth.common.resendIn', { seconds: resend.remaining.value }) }}
        </OButton>
        <OButton
          variant="ghost"
          block
          @click="sent = false"
        >
          {{ t('auth.register.changeEmail') }}
        </OButton>
      </div>
      <p class="text-center text-sm text-muted">
        {{ t('auth.register.demoLink') }}
        <NuxtLink
          to="/auth/verify-email"
          class="font-semibold text-action hover:underline"
        >
          {{ t('auth.register.demoLinkAction') }}
        </NuxtLink>
      </p>
    </div>
  </div>

  <div v-else>
    <OPageHeader
      :title="t('auth.register.title')"
      :description="t('auth.register.description')"
    />
    <div class="flex flex-col gap-6">
      <OForm :form="form">
        <OFormField
          v-slot="field"
          name="accountType"
          :label="t('auth.accountType.label')"
          :hint="t('auth.accountType.hint')"
          required
          fieldset
        >
          <RadioGroupRoot
            :model-value="(field.value as string | null) ?? undefined"
            :aria-labelledby="field.labelId"
            :aria-describedby="field.describedBy"
            :aria-invalid="field.invalid ? 'true' : undefined"
            class="grid gap-3"
            @update:model-value="field.setValue"
          >
            <RadioGroupItem
              v-for="option in accountTypes"
              :id="`${field.id}-${option.value}`"
              :key="option.value"
              :value="option.value"
              :class="[
                'group flex items-start gap-3 rounded-component border bg-surface p-4 text-left transition-colors duration-short',
                'hover:border-action focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
                'data-[state=checked]:border-action data-[state=checked]:bg-mint',
                field.invalid ? 'border-error' : 'border-line-strong',
              ]"
              @blur="field.onBlur"
            >
              <span class="grid size-10 shrink-0 place-items-center rounded-control bg-mint text-action group-data-[state=checked]:bg-surface">
                <OIcon
                  :name="option.icon"
                  :size="20"
                />
              </span>
              <span class="min-w-0 flex-1">
                <span class="block text-sm font-semibold text-ink">{{ option.title }}</span>
                <span class="mt-0.5 block text-xs leading-relaxed text-muted">{{ option.description }}</span>
              </span>
              <span
                class="mt-0.5 grid size-5 shrink-0 place-items-center rounded-full border border-line-strong bg-surface group-data-[state=checked]:border-action"
                aria-hidden="true"
              >
                <RadioGroupIndicator class="block size-2.5 rounded-full bg-action" />
              </span>
            </RadioGroupItem>
          </RadioGroupRoot>
        </OFormField>

        <OFormInput
          name="displayName"
          :label="t('auth.common.displayName')"
          autocomplete="name"
          required
        />
        <OFormInput
          name="email"
          type="email"
          :label="t('auth.common.email')"
          autocomplete="email"
          inputmode="email"
          autocapitalize="none"
          spellcheck="false"
          required
        />
        <OFormField
          v-slot="field"
          name="password"
          :label="t('auth.common.password')"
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
          <p
            :class="['mt-1.5 flex items-center gap-1.5 text-xs', lengthOf(field.value) >= passwordMin ? 'text-success' : 'text-muted']"
            aria-live="polite"
          >
            <OIcon
              :name="lengthOf(field.value) >= passwordMin ? 'checkcircle' : 'dot'"
              :size="14"
            />
            <span>{{ t('auth.register.passwordRule', { min: passwordMin, count: lengthOf(field.value) }) }}</span>
            <span class="sr-only">{{ lengthOf(field.value) >= passwordMin ? t('auth.register.ruleMet') : t('auth.register.ruleNotMet') }}</span>
          </p>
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

        <div>
          <OFormCheckbox
            name="acceptTerms"
            :label="t('auth.register.consent')"
          />
          <p class="mt-1.5 pl-8 text-xs text-muted">
            {{ t('auth.register.consentRead') }}
            <a
              href="#"
              class="font-medium text-action hover:underline"
              @click.prevent="showDocument"
            >{{ t('auth.register.terms') }}</a>
            {{ t('auth.register.and') }}
            <a
              href="#"
              class="font-medium text-action hover:underline"
              @click.prevent="showDocument"
            >{{ t('auth.register.privacy') }}</a>.
          </p>
        </div>

        <OFormSubmit
          block
          size="lg"
        >
          {{ t('auth.register.submit') }}
        </OFormSubmit>
      </OForm>

      <p class="text-center text-sm text-muted">
        {{ t('auth.register.haveAccount') }}
        <NuxtLink
          to="/auth/login"
          class="font-semibold text-action hover:underline"
        >
          {{ t('auth.register.signIn') }}
        </NuxtLink>
      </p>
    </div>
  </div>
</template>
