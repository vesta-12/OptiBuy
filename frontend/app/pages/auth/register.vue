<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { RadioGroupIndicator, RadioGroupItem, RadioGroupRoot } from 'reka-ui'
import { z } from 'zod'
import { useDemoRole } from '~/mocks/session'
import { toApiError } from '~/utils/api-client'
import type { IconName } from '~/utils/icons'

/**
 * F-AUTH-01 · K-5, D-06. Account type, name, e-mail, password, consent — on the real API
 * (`POST /api/auth/register`), then the user is signed in and goes to onboarding.
 * Two steps on one page: 1) «Кто вы?» — account type (two large cards, one account never mixes cafe and
 * supplier); 2) name, e-mail, password, consent, with the chosen type shown on top and «Изменить» back to
 * step 1. The type is asked here only: onboarding does not ask it again.
 * The backend takes the type only when the organization is created, so it is carried to onboarding.
 * EMAIL_TAKEN is shown at the e-mail field, not on a separate page. E-mail confirmation is not
 * implemented on the server yet, so there is no «check your mail» step.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.register.meta') })

const { toast } = useToast()
const session = useSession()
const demo = useDemoRole()
const { handle } = useErrorHandling()
const validation = useIdentityValidation()
const onboardingType = useCookie<string | null>('optibuy-onboarding-type', { default: () => null, sameSite: 'lax', maxAge: 60 * 60 * 24 })

type RegisterStep = 'type' | 'details'
const step = ref<RegisterStep>('type')
const stepHeading = useTemplateRef<HTMLElement>('stepHeading')

const passwordMin = PASSWORD_MIN_LENGTH
const showPassword = ref(false)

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
  onSubmit: async ({ value }) => {
    try {
      demo.set(null)
      await session.register({ email: value.email.trim(), password: value.password, displayName: value.displayName.trim() })
      onboardingType.value = value.accountType
      await navigateTo('/onboarding', { replace: true })
    }
    catch (error) {
      const failure = toApiError(error)
      if (failure.code === 'EMAIL_TAKEN') {
        applyServerErrors(form, { status: 409, code: 'EMAIL_TAKEN', errors: [{ field: 'email', message: t('auth.register.emailTaken') }] })
        return
      }
      handle(failure, { form, title: t('auth.register.failed') })
    }
  },
})

const goTo = async (next: RegisterStep) => {
  step.value = next
  await nextTick()
  stepHeading.value?.focus()
}

// Step 1 → 2: only the account type is validated; the other fields stay untouched.
const continueToDetails = async () => {
  await form.validateField('accountType', 'submit')
  const chosen = schema.shape.accountType.safeParse(form.state.values.accountType).success
  if (chosen) {
    await goTo('details')
    return
  }
  // The error shows once the field counts as touched.
  form.setFieldMeta('accountType', meta => ({ ...meta, isTouched: true }))
}

// Enter on step 1 must not submit the whole form: it only moves on.
const onFormSubmit = (event: Event) => {
  if (step.value === 'type') {
    event.preventDefault()
    event.stopImmediatePropagation()
    void continueToDetails()
  }
}

const selectedType = useSelector(form.store, state => state.values.accountType)
const chosenType = computed(() => accountTypes.value.find(option => option.value === selectedType.value) ?? null)

const showDocument = () => {
  toast({ title: t('auth.register.documentSoonTitle'), description: t('auth.register.documentSoon'), tone: 'info' })
}

const lengthOf = (value: unknown) => (typeof value === 'string' ? value.length : 0)
</script>

<template>
  <div>
    <OPageHeader
      :title="step === 'type' ? t('auth.register.typeTitle') : t('auth.register.detailsTitle')"
      :description="step === 'type' ? t('auth.register.typeDescription') : t('auth.register.detailsDescription')"
    />
    <div class="flex flex-col gap-6">
      <OForm
        :form="form"
        @submit.capture="onFormSubmit"
      >
        <h2
          ref="stepHeading"
          tabindex="-1"
          class="sr-only"
        >
          {{ step === 'type' ? t('auth.register.typeTitle') : t('auth.register.detailsTitle') }}
        </h2>
        <div
          v-if="step === 'details' && chosenType"
          class="flex items-center gap-3 rounded-component bg-mint p-3"
        >
          <span class="grid size-10 shrink-0 place-items-center rounded-control bg-surface text-action">
            <OIcon
              :name="chosenType.icon"
              :size="20"
            />
          </span>
          <p class="min-w-0 flex-1 text-sm">
            <span class="block text-xs text-muted">{{ t('auth.register.chosenType') }}</span>
            <span class="block truncate font-semibold text-ink">{{ chosenType.title }}</span>
          </p>
          <OButton
            variant="ghost"
            size="sm"
            @click="goTo('type')"
          >
            {{ t('auth.register.change') }}
          </OButton>
        </div>
        <OFormField
          v-show="step === 'type'"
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

        <template v-if="step === 'details'">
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
        </template>
        <OButton
          v-else
          block
          size="lg"
          @click="continueToDetails"
        >
          {{ t('auth.register.next') }}
        </OButton>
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
