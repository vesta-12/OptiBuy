<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { RadioGroupIndicator, RadioGroupItem, RadioGroupRoot } from 'reka-ui'
import { z } from 'zod'
import { useDemoSession } from '~/mocks/session'
import type { IconName } from '~/utils/icons'

/**
 * F-AUTH-09 · D-06, K-5. Finishing a registration that started with a phone number, Google, Telegram or Apple:
 * the provider already confirmed who you are, so only the name, the account type and consent are asked.
 * The half-finished registration lives in the server session (GET /api/auth/registration → prefill).
 * Preview: `?source=phone|google|telegram|apple`, `?state=error` (REGISTRATION_EXPIRED).
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.complete.meta') })

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const validation = useIdentityValidation()
const onboardingType = useCookie<string | null>('optibuy-onboarding-type', { default: () => null, sameSite: 'lax', maxAge: 60 * 60 * 24 })

type Source = 'phone' | 'google' | 'telegram' | 'apple'
const SOURCES: Source[] = ['phone', 'google', 'telegram', 'apple']

const source = computed<Source>(() => {
  const raw = route.query.source
  return typeof raw === 'string' && SOURCES.includes(raw as Source) ? (raw as Source) : 'google'
})

// Demo prefill: what the provider returned (docs/api/01-identity.md → prefill).
const prefill = computed(() => ({
  displayName: source.value === 'phone' ? '' : 'Айгерим Демо',
  contact: source.value === 'phone' ? '+7 700 000 00 08' : source.value === 'telegram' ? '@aigerim_demo' : 'aigerim.demo@example.test',
}))

const expired = computed(() => route.query.state === 'error')

const accountTypes = computed<{ value: string, icon: IconName, title: string, description: string }[]>(() => [
  { value: 'CAFE', icon: 'coffee', title: t('auth.accountType.cafe.title'), description: t('auth.accountType.cafe.description') },
  { value: 'SUPPLIER', icon: 'truck', title: t('auth.accountType.supplier.title'), description: t('auth.accountType.supplier.description') },
])

const schema = z.object({
  displayName: validation.displayName(),
  accountType: validation.accountType(),
  acceptTerms: validation.accepted(),
})

const form = useForm({
  defaultValues: {
    displayName: prefill.value.displayName,
    accountType: null as 'CAFE' | 'SUPPLIER' | null,
    acceptTerms: false,
  },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
    // Demo only: the chosen type decides which onboarding the reviewer sees.
    session.setRole(value.accountType === 'SUPPLIER' ? 'SUPPLIER_OWNER' : 'CAFE_OWNER')
    onboardingType.value = value.accountType
    await navigateTo('/onboarding')
  },
})

const showDocument = () => {
  toast({ title: t('auth.mock.title'), description: t('auth.register.documentSoon'), tone: 'info' })
}
</script>

<template>
  <div v-if="expired">
    <OPageHeader
      :title="t('auth.complete.expiredTitle')"
      :description="t('auth.complete.expiredDescription')"
    />
    <div class="flex flex-col gap-6">
      <OAlert
        tone="warn"
        :title="t('auth.complete.expiredAlert')"
      >
        {{ t('auth.complete.expiredBody') }}
      </OAlert>
      <OButton
        to="/auth/login"
        block
        size="lg"
      >
        {{ t('auth.complete.signInAgain') }}
      </OButton>
    </div>
  </div>

  <div v-else>
    <OPageHeader
      :title="t('auth.complete.title')"
      :description="t('auth.complete.description')"
    />
    <div class="flex flex-col gap-6">
      <div class="flex items-center gap-3 rounded-component bg-mint p-4">
        <span class="grid size-10 shrink-0 place-items-center rounded-control bg-surface text-action">
          <OIcon
            name="checkcircle"
            :size="20"
          />
        </span>
        <p class="min-w-0 text-sm text-ink">
          {{ t(`auth.complete.via.${source}`) }}
          <span class="block truncate font-semibold">{{ prefill.contact }}</span>
        </p>
      </div>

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
          {{ t('auth.complete.submit') }}
        </OFormSubmit>
      </OForm>
    </div>
  </div>
</template>
