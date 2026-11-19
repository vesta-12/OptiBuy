<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoOrganizations, type VerificationStatus } from '~/mocks/org'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import type { IconName } from '~/utils/icons'

/**
 * F-ORG-02, F-ORG-08 · D-07, D-14. Requisites of the organization: edited with ORGANIZATION_UPDATE, otherwise read-only.
 * A supplier also sees the status of the manual check of its right to manage the profile (D-07).
 * Transfer of ownership and deletion are P1: visible to the owner, disabled with «Будет позже».
 * Preview: `?state=loading|error`, `?verification=UNVERIFIED|PENDING|VERIFIED|REJECTED` (supplier), `?state=bin-taken`.
 */
const { t } = useI18n()
useHead({ title: () => t('org.settings.meta') })

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const validation = useIdentityValidation()
const viewState = useDemoViewState()

const kind = computed(() => (session.kind.value === 'SUPPLIER' ? 'SUPPLIER' : 'CAFE'))
const organization = computed(() => demoOrganizations[kind.value])
const canEdit = computed(() => session.can('ORGANIZATION_UPDATE'))
const canDelete = computed(() => session.can('ORGANIZATION_DELETE'))

const STATUSES: VerificationStatus[] = ['UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED']
const verification = computed<VerificationStatus>(() => {
  const raw = route.query.verification
  return typeof raw === 'string' && STATUSES.includes(raw.toUpperCase() as VerificationStatus)
    ? (raw.toUpperCase() as VerificationStatus)
    : organization.value.verificationStatus
})
const verificationView: Record<string, { tone: 'neutral' | 'info' | 'success' | 'warn' | 'error', icon: IconName }> = {
  UNVERIFIED: { tone: 'warn', icon: 'question' },
  PENDING: { tone: 'info', icon: 'clock' },
  VERIFIED: { tone: 'success', icon: 'shield' },
  REJECTED: { tone: 'error', icon: 'circlealert' },
}

const optionalEmail = z.string().trim().refine(
  value => value === '' || z.email().safeParse(value).success,
  t('auth.errors.emailInvalid'),
)
const optionalPhone = z.string().refine(
  value => value.replace(/\D/g, '').length <= 1 || isKazakhstanPhone(value),
  t('auth.errors.phoneInvalid'),
)

const schema = z.object({
  name: z.string().trim().min(1, t('auth.errors.orgNameRequired')).max(120, t('auth.errors.nameMax')),
  legalName: z.string().trim().max(160, t('auth.errors.nameMax')),
  bin: validation.bin(kind.value === 'CAFE'),
  legalAddress: z.string().trim().max(250, t('auth.errors.nameMax')),
  contactEmail: optionalEmail,
  contactPhone: optionalPhone,
})

const form = useForm({
  defaultValues: {
    name: organization.value.name,
    legalName: organization.value.legalName ?? '',
    bin: organization.value.bin ?? '',
    legalAddress: organization.value.legalAddress ?? '',
    contactEmail: organization.value.contactEmail ?? '',
    contactPhone: organization.value.contactPhone ?? '+7 ',
  },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    if (route.query.state === 'bin-taken' && kind.value === 'SUPPLIER') {
      // BIN_TAKEN (409): a supplier BIN is unique.
      applyServerErrors(form, { status: 409, code: 'BIN_TAKEN', errors: [{ field: 'bin', message: t('org.settings.binTaken') }] })
      return
    }
    toast({ title: t('org.mock.title'), description: t('org.mock.notSent'), tone: 'info' })
  },
})

const readOnlyItems = computed(() => [
  { term: t('org.settings.fields.name'), value: organization.value.name },
  { term: t('org.settings.fields.legalName'), value: organization.value.legalName },
  { term: t('org.settings.fields.bin'), value: organization.value.bin },
  { term: t('org.settings.fields.legalAddress'), value: organization.value.legalAddress },
  { term: t('org.settings.fields.contactEmail'), value: organization.value.contactEmail },
  { term: t('org.settings.fields.contactPhone'), value: organization.value.contactPhone },
])
</script>

<template>
  <div>
    <OPageHeader
      :title="t('org.settings.title')"
      :description="canEdit ? t('org.settings.description') : t('org.settings.descriptionReadOnly')"
    />

    <OAlert
      v-if="viewState === 'error'"
      tone="error"
      :title="t('org.error.title')"
    >
      {{ t('org.error.body') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          to="/org/settings"
        >
          {{ t('org.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="viewState === 'loading'"
      class="grid max-w-3xl gap-6"
      aria-busy="true"
    >
      <OSpinner
        class="self-start"
        :label="t('org.loading')"
      />
      <OSkeleton
        shape="block"
        height="18rem"
      />
      <OSkeleton
        shape="block"
        height="8rem"
      />
    </div>

    <div
      v-else
      class="grid max-w-3xl gap-6"
    >
      <!-- Requisites -->
      <OCard
        as="section"
        aria-labelledby="org-requisites"
        padding="lg"
      >
        <h2
          id="org-requisites"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('org.settings.requisites') }}
        </h2>

        <OForm
          v-if="canEdit"
          id="org-settings-form"
          :form="form"
        >
          <OFormInput
            name="name"
            :label="t('org.settings.fields.name')"
            :hint="t('org.settings.nameHint')"
            autocomplete="organization"
            required
          />
          <OFormInput
            name="legalName"
            :label="t('org.settings.fields.legalName')"
            autocomplete="off"
          />
          <OFormInput
            name="bin"
            :label="t('org.settings.fields.bin')"
            :hint="kind === 'CAFE' ? t('org.settings.binHintCafe') : t('org.settings.binHintSupplier')"
            inputmode="numeric"
            :maxlength="12"
            placeholder="000000000000"
            :required="kind === 'SUPPLIER'"
          />
          <OFormInput
            name="legalAddress"
            :label="t('org.settings.fields.legalAddress')"
            autocomplete="off"
          />
          <div class="grid gap-4 @3xl:grid-cols-2">
            <OFormInput
              name="contactEmail"
              type="email"
              :label="t('org.settings.fields.contactEmail')"
              autocomplete="off"
              inputmode="email"
              autocapitalize="none"
              spellcheck="false"
            />
            <OFormInput
              name="contactPhone"
              type="tel"
              :label="t('org.settings.fields.contactPhone')"
              autocomplete="off"
              inputmode="tel"
              placeholder="+7 700 000 00 00"
            />
          </div>
          <OFormSubmit class="self-start max-md:hidden">
            {{ t('org.settings.save') }}
          </OFormSubmit>
        </OForm>

        <template v-else>
          <ODescriptionList
            :items="readOnlyItems"
            :unknown-text="t('org.settings.notSpecified')"
          />
          <OAlert
            tone="info"
            icon="lock"
          >
            {{ t('org.settings.readOnlyNote') }}
          </OAlert>
        </template>
      </OCard>

      <!-- Supplier: verification -->
      <OCard
        v-if="kind === 'SUPPLIER'"
        as="section"
        aria-labelledby="org-verification"
        padding="lg"
      >
        <div class="flex flex-wrap items-start justify-between gap-3">
          <h2
            id="org-verification"
            class="font-display text-lg font-semibold text-ink"
          >
            {{ t('org.settings.verification.title') }}
          </h2>
          <OBadge
            :tone="verificationView[verification]!.tone"
            :icon="verificationView[verification]!.icon"
          >
            {{ t(`org.settings.verification.status.${verification}`) }}
          </OBadge>
        </div>
        <p class="text-sm text-ink">
          {{ t(`org.settings.verification.body.${verification}`) }}
        </p>
        <p class="text-xs text-muted">
          {{ t('org.settings.verification.manual') }}
        </p>
        <OButton
          to="/supplier/verification"
          :variant="verification === 'VERIFIED' ? 'secondary' : 'primary'"
          icon-right="arrow"
          class="self-start"
        >
          {{ verification === 'VERIFIED' ? t('org.settings.verification.open') : t('org.settings.verification.go') }}
        </OButton>
      </OCard>

      <!-- Danger zone (P1) -->
      <section
        v-if="canDelete"
        aria-labelledby="org-danger"
        class="flex flex-col gap-4 rounded-component border border-error/40 bg-error-bg p-5 @3xl:p-8"
      >
        <div>
          <h2
            id="org-danger"
            class="font-display text-lg font-semibold text-error"
          >
            {{ t('org.settings.danger.title') }}
          </h2>
          <p class="mt-1 text-sm text-ink">
            {{ t('org.settings.danger.description') }}
          </p>
        </div>
        <ul class="flex flex-col gap-3">
          <li class="flex flex-wrap items-center gap-3">
            <OButton
              variant="secondary"
              disabled
            >
              {{ t('org.settings.danger.transfer') }}
            </OButton>
            <OBadge icon="clock">
              {{ t('org.settings.danger.later') }}
            </OBadge>
          </li>
          <li class="flex flex-wrap items-center gap-3">
            <OButton
              variant="danger"
              icon-left="trash"
              disabled
              class="border-error/40"
            >
              {{ t('org.settings.danger.delete') }}
            </OButton>
            <OBadge icon="clock">
              {{ t('org.settings.danger.later') }}
            </OBadge>
          </li>
        </ul>
      </section>
    </div>

    <OMobileAction v-if="canEdit && viewState === 'ready'">
      <OButton
        block
        type="submit"
        form="org-settings-form"
      >
        {{ t('org.settings.save') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
