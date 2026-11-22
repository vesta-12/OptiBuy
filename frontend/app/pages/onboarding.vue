<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import type { Organization, OrganizationType } from '~/utils/api-types'
import { createAttemptKey, homePathFor, isOrganizationType } from '~/utils/session'
import { addressPatch, addressSchema, emptyAddressForm, mapAddressErrorField } from '~/utils/supplier-address'

/**
 * F-ORG-01, F-ORG-03 · C-01, S-01, D-07, D-13. First run after registration on the real API:
 * 1. `POST /api/organizations` (with an `Idempotency-Key`, one per attempt) creates the organization;
 * 2. a cafe then creates its first branch (`POST /api/organizations/{id}/branches`): address, delivery zone, contact;
 * 3. the user lands in the cabinet.
 * A supplier's step 2 is the address of the warehouse or office (D-37): `PATCH …/supplier/profile { address, version }`
 * with the version read just before. Contacts, categories and verification documents are not collected here
 * (nothing is asked that could not be saved).
 * The account type is chosen at registration and arrives in the `optibuy-onboarding-type` cookie, so it is NOT asked
 * here. Only when it is unknown (cookie expired, or a user who registered earlier and signs in later) the type
 * choice is shown as a fallback.
 * A cafe that has an organization but no branch, and a supplier whose profile has no address (the browser was closed
 * between the steps), resume at step 2.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.onboarding.meta') })

const api = useApi()
const session = useSession()
const branches = useBranches()
const zones = useDeliveryZones()
const supplierApi = useSupplierApi()
const { handle } = useErrorHandling()
const onboardingType = useCookie<string | null>('optibuy-onboarding-type', { default: () => null, sameSite: 'lax', maxAge: 60 * 60 * 24 })

// The route guard lets a signed-in user in only to finish this step: a cafe without a branch, a supplier without an address.
const resumingCafe = session.kind.value === 'CAFE'
const resumingSupplier = session.kind.value === 'SUPPLIER'
const resuming = resumingCafe || resumingSupplier
const typeKnown = resuming || isOrganizationType(onboardingType.value)
const initialType: OrganizationType = resumingCafe
  ? 'CAFE'
  : resumingSupplier
    ? 'SUPPLIER'
    : isOrganizationType(onboardingType.value) ? onboardingType.value : 'CAFE'

type StepId = 'org' | 'branch' | 'address'
const step = ref<StepId>(resumingCafe ? 'branch' : resumingSupplier ? 'address' : 'org')
const chosenType = ref<OrganizationType>(initialType)
const isSupplier = computed(() => chosenType.value === 'SUPPLIER')

const steps = computed<{ id: StepId, label: string }[]>(() => (isSupplier.value
  ? [
      { id: 'org', label: t('auth.onboarding.supplier.company.label') },
      { id: 'address', label: t('auth.onboarding.supplier.address.label') },
    ]
  : [
      { id: 'org', label: t('auth.onboarding.cafe.org.label') },
      { id: 'branch', label: t('auth.onboarding.cafe.branch.label') },
    ]))
const completed = computed(() => (step.value === 'org' ? [] : ['org']))

onMounted(() => {
  zones.load().catch(() => undefined)
})

/* ------------------------------------------------------------------ 1. organization */

const attempt = createAttemptKey()
const typeOptions = computed(() => [
  { value: 'CAFE', label: t('auth.accountType.cafe.title'), description: t('auth.accountType.cafe.description') },
  { value: 'SUPPLIER', label: t('auth.accountType.supplier.title'), description: t('auth.accountType.supplier.description') },
])

const orgSchema = z.object({
  type: z.enum(['CAFE', 'SUPPLIER']),
  name: z.string().trim().min(1, t('auth.errors.orgNameRequired')).max(200, t('auth.errors.nameMax')),
})
const orgForm = useForm({
  defaultValues: { type: initialType as string, name: '' },
  validators: { onBlur: orgSchema, onSubmit: orgSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const body = { name: value.name.trim(), type: value.type as OrganizationType }
    try {
      const organization = await api<Organization>('/api/organizations', {
        method: 'POST',
        body,
        idempotencyKey: attempt.keyFor(body),
      })
      attempt.done()
      onboardingType.value = null
      await session.refresh()
      session.selectOrganization(organization.id)
      chosenType.value = organization.type
      step.value = organization.type === 'SUPPLIER' ? 'address' : 'branch'
    }
    catch (error) {
      handle(error, { form: orgForm, title: t('auth.onboarding.failedOrg') })
    }
  },
})
const selectedType = useSelector(orgForm.store, state => state.values.type)
watch(selectedType, (type) => {
  chosenType.value = type as OrganizationType
})

/* ------------------------------------------------------------------ 2. supplier address (D-37) */

const supplierAddressSchema = addressSchema({
  streetRequired: t('auth.errors.streetRequired'),
  buildingRequired: t('auth.errors.buildingRequired'),
  max: t('auth.errors.nameMax'),
  commentMax: t('org.branches.errors.commentMax'),
})
const addressForm = useForm({
  defaultValues: emptyAddressForm(),
  validators: { onBlur: supplierAddressSchema, onSubmit: supplierAddressSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    try {
      const profile = await supplierApi.getProfile()
      await supplierApi.patchProfile(addressPatch(value), profile.version)
      await navigateTo(homePathFor('SUPPLIER'), { replace: true })
    }
    catch (error) {
      handle(error, { form: addressForm, title: t('auth.onboarding.failedAddress'), mapField: mapAddressErrorField })
    }
  },
})

/* ------------------------------------------------------------------ 3. first branch of a cafe */

const optionalPhone = z.string().refine(
  value => value.replace(/\D/g, '').length <= 1 || isKazakhstanPhone(value),
  t('auth.errors.phoneInvalid'),
)
const branchSchema = z.object({
  name: z.string().trim().min(1, t('auth.errors.branchNameRequired')).max(200, t('auth.errors.nameMax')),
  street: z.string().trim().min(1, t('auth.errors.streetRequired')).max(200, t('auth.errors.nameMax')),
  building: z.string().trim().min(1, t('auth.errors.buildingRequired')).max(50, t('auth.errors.nameMax')),
  unit: z.string().trim().max(50, t('auth.errors.nameMax')),
  comment: z.string().max(500, t('org.branches.errors.commentMax')),
  zoneId: z.string().nullable(),
  contactName: z.string().trim().max(200, t('auth.errors.nameMax')),
  contactPhone: optionalPhone,
})
const branchForm = useForm({
  defaultValues: {
    name: t('auth.onboarding.cafe.branch.defaultName'),
    street: '',
    building: '',
    unit: '',
    comment: '',
    zoneId: null as string | null,
    contactName: '',
    contactPhone: '+7 ',
  },
  validators: { onBlur: branchSchema, onSubmit: branchSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const phone = value.contactPhone.replace(/\D/g, '').length > 1 ? value.contactPhone.trim() : null
    try {
      await branches.create({
        name: value.name.trim(),
        address: {
          city: 'ALMATY',
          street: value.street.trim(),
          building: value.building.trim(),
          unit: value.unit.trim() || null,
          comment: value.comment.trim() || null,
          location: null,
        },
        deliveryZoneId: value.zoneId,
        contactName: value.contactName.trim() || null,
        contactPhone: phone,
      })
      await navigateTo(homePathFor('CAFE'), { replace: true })
    }
    catch (error) {
      handle(error, {
        form: branchForm,
        title: t('auth.onboarding.failedBranch'),
        mapField: field => (field.startsWith('address.') ? field.slice('address.'.length) : field === 'deliveryZoneId' ? 'zoneId' : field),
      })
    }
  },
})
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('auth.onboarding.eyebrow')"
      :title="isSupplier ? t('auth.onboarding.supplier.title') : t('auth.onboarding.cafe.title')"
      :description="isSupplier ? t('auth.onboarding.supplier.description') : t('auth.onboarding.cafe.description')"
    />

    <div class="flex flex-col gap-6">
      <OStepper
        :steps="steps"
        :current="step"
        :completed="completed"
      />

      <OCard padding="lg">
        <!-- ============ 1. Organization ============ -->
        <section
          v-if="step === 'org'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ isSupplier ? t('auth.onboarding.supplier.company.title') : t('auth.onboarding.cafe.org.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ isSupplier ? t('auth.onboarding.supplier.company.description') : t('auth.onboarding.cafe.org.description') }}
            </p>
          </div>
          <OForm :form="orgForm">
            <OFormRadioGroup
              v-if="!typeKnown"
              name="type"
              :label="t('auth.accountType.label')"
              :hint="t('auth.onboarding.typeHint')"
              :options="typeOptions"
              required
            />
            <OFormInput
              name="name"
              :label="isSupplier ? t('auth.onboarding.supplier.company.name') : t('auth.onboarding.cafe.org.name')"
              :hint="isSupplier ? t('auth.onboarding.supplier.company.nameHint') : t('auth.onboarding.cafe.org.nameHint')"
              autocomplete="organization"
              required
            />
            <OAlert
              v-if="isSupplier"
              tone="info"
              :title="t('auth.onboarding.supplier.laterTitle')"
            >
              {{ t('auth.onboarding.supplier.laterBody') }}
            </OAlert>
            <OFormSubmit
              block
              size="lg"
              class="mt-2"
            >
              {{ t('auth.onboarding.next') }}
            </OFormSubmit>
          </OForm>
        </section>

        <!-- ============ 2. Supplier address (D-37) ============ -->
        <section
          v-else-if="step === 'address'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.supplier.address.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.supplier.address.description') }}
            </p>
          </div>
          <OForm :form="addressForm">
            <OAddressFields />
            <OAlert
              tone="info"
              :title="t('auth.onboarding.supplier.address.visibleTitle')"
            >
              {{ t('auth.onboarding.supplier.address.visibleBody') }}
            </OAlert>
            <OFormSubmit
              block
              size="lg"
              class="mt-2"
            >
              {{ t('auth.onboarding.finish') }}
            </OFormSubmit>
          </OForm>
        </section>

        <!-- ============ 2. First branch ============ -->
        <section
          v-else
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.cafe.branch.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.cafe.branch.description') }}
            </p>
          </div>
          <OForm :form="branchForm">
            <OFormInput
              name="name"
              :label="t('auth.onboarding.cafe.branch.name')"
              required
            />
            <div class="grid gap-4 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
              <OFormInput
                name="street"
                :label="t('auth.onboarding.cafe.branch.street')"
                autocomplete="street-address"
                required
              />
              <OFormInput
                name="building"
                :label="t('auth.onboarding.cafe.branch.building')"
                required
              />
            </div>
            <OFormInput
              name="unit"
              :label="t('org.branches.sheet.unit')"
              :hint="t('auth.onboarding.optional')"
            />
            <OFormSelect
              name="zoneId"
              :label="t('auth.onboarding.cafe.branch.zone')"
              :hint="zones.options.value.length ? t('auth.onboarding.cafe.branch.zoneHint') : t('auth.onboarding.cafe.branch.zoneEmpty')"
              :options="zones.options.value"
              :placeholder="t('auth.onboarding.cafe.branch.zonePlaceholder')"
            />
            <fieldset class="m-0 flex min-w-0 flex-col gap-4 border-0 p-0">
              <legend class="mb-1 p-0 text-xs font-semibold text-ink">
                {{ t('auth.onboarding.cafe.branch.contactTitle') }}
                <span class="font-normal text-muted"> · {{ t('auth.onboarding.optional') }}</span>
              </legend>
              <div class="grid gap-4 sm:grid-cols-2">
                <OFormInput
                  name="contactName"
                  :label="t('auth.onboarding.cafe.branch.contactName')"
                  autocomplete="off"
                />
                <OFormInput
                  name="contactPhone"
                  type="tel"
                  :label="t('auth.common.phone')"
                  autocomplete="off"
                  inputmode="tel"
                  placeholder="+7 700 000 00 00"
                />
              </div>
              <p class="text-xs text-muted">
                {{ t('auth.onboarding.cafe.branch.contactHint') }}
              </p>
            </fieldset>
            <OFormSubmit
              block
              size="lg"
              class="mt-2"
            >
              {{ t('auth.onboarding.finish') }}
            </OFormSubmit>
          </OForm>
        </section>
      </OCard>
    </div>
  </div>
</template>
