<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { homePathFor } from '~/utils/session'
import { addressPatch, addressSchema, emptyAddressForm, mapAddressErrorField } from '~/utils/supplier-address'

/**
 * F-ORG-03 · C-01, S-01, D-13, D-37, D-42. First run of an account that arrives WITH an organization (the team
 * creates it when an application is approved), so there is no step that creates one:
 * - a cafe creates its first branch (`POST /api/organizations/{id}/branches`): address, delivery zone, contact;
 * - a supplier gives the address of the warehouse or office (D-37): `PATCH …/supplier/profile { address, version }`
 *   with the version read just before.
 * A user without an organization (and without a staff role) gets a plain explanation and the sign-out button.
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.onboarding.meta') })

const session = useSession()
const branches = useBranches()
const zones = useDeliveryZones()
const supplierApi = useSupplierApi()
const { handle } = useErrorHandling()

// The route guard lets a signed-in user in only to finish this step: a cafe without a branch, a supplier without an address.
const noOrganization = computed(() => session.kind.value === null || session.kind.value === 'STAFF')
const isSupplier = computed(() => session.kind.value === 'SUPPLIER')
type StepId = 'branch' | 'address'
const step = computed<StepId>(() => (isSupplier.value ? 'address' : 'branch'))
const steps = computed<{ id: StepId, label: string }[]>(() => (isSupplier.value
  ? [{ id: 'address', label: t('auth.onboarding.supplier.address.label') }]
  : [{ id: 'branch', label: t('auth.onboarding.cafe.branch.label') }]))

onMounted(() => {
  zones.load().catch(() => undefined)
})

const signOut = async () => {
  await session.logout().catch(() => undefined)
  await navigateTo('/welcome', { external: true, replace: true })
}

/* ------------------------------------------------------------------ supplier address (D-37) */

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
    <OCard
      v-if="noOrganization"
      padding="lg"
    >
      <OEmptyState
        icon="store"
        :title="t('auth.onboarding.noOrganization.title')"
        :description="t('auth.onboarding.noOrganization.body')"
      >
        <template #actions>
          <OButton
            icon-left="external"
            @click="signOut"
          >
            {{ t('auth.onboarding.noOrganization.signOut') }}
          </OButton>
        </template>
      </OEmptyState>
    </OCard>

    <template v-else>
      <OPageHeader
        :eyebrow="t('auth.onboarding.eyebrow')"
        :title="isSupplier ? t('auth.onboarding.supplier.title') : t('auth.onboarding.cafe.title')"
        :description="isSupplier ? t('auth.onboarding.supplier.description') : t('auth.onboarding.cafe.description')"
      />

      <div class="flex flex-col gap-6">
        <OStepper
          :steps="steps"
          :current="step"
          :completed="[]"
        />

        <OCard padding="lg">
          <!-- ============ 2. Supplier address (D-37) ============ -->
          <section
            v-if="step === 'address'"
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
    </template>
  </div>
</template>
