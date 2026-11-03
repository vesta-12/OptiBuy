<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoCategories } from '~/mocks/catalog'
import { demoZones, rolesFor } from '~/mocks/org'
import { useDemoSession } from '~/mocks/session'

/**
 * F-ORG-01, F-ORG-03, F-ORG-06 · C-01, S-01, D-07, D-13. First run after registration: a short guided flow
 * that creates the organization of the account's type. Cafe: organization → first branch → team (optional).
 * Supplier: company → categories and contacts → confirmation of the right to manage (checked by an operator by hand).
 * Entered data stays when the user goes back. The server creates the organization from the account type (`POST /api/organizations`).
 * Preview: `?step=2|3`; the account type follows the demo role (`?demoRole=SUPPLIER_OWNER`).
 */
definePageMeta({ layout: 'auth' })

const { t } = useI18n()
useHead({ title: () => t('auth.onboarding.meta') })

const route = useRoute()
const { toast } = useToast()
const session = useDemoSession()
const validation = useIdentityValidation()

const isSupplier = computed(() => session.kind.value === 'SUPPLIER')

type StepId = 'org' | 'branch' | 'team' | 'company' | 'contacts' | 'verify'

const steps = computed<{ id: StepId, label: string, description?: string }[]>(() => (isSupplier.value
  ? [
      { id: 'company', label: t('auth.onboarding.supplier.company.label') },
      { id: 'contacts', label: t('auth.onboarding.supplier.contacts.label') },
      { id: 'verify', label: t('auth.onboarding.supplier.verify.label') },
    ]
  : [
      { id: 'org', label: t('auth.onboarding.cafe.org.label') },
      { id: 'branch', label: t('auth.onboarding.cafe.branch.label') },
      { id: 'team', label: t('auth.onboarding.cafe.team.label'), description: t('auth.onboarding.optional') },
    ]))

const startIndex = Math.min(Math.max(Number(route.query.step ?? 1) - 1, 0), 2)
const index = ref(Number.isFinite(startIndex) ? startIndex : 0)
const current = computed(() => steps.value[index.value] ?? steps.value[0]!)

const next = () => {
  index.value = Math.min(index.value + 1, steps.value.length - 1)
}
const back = () => {
  index.value = Math.max(index.value - 1, 0)
}

const finish = async () => {
  toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
  await navigateTo(isSupplier.value ? '/supplier' : '/')
}

/* ------------------------------------------------------------------ cafe */

const orgSchema = z.object({
  name: z.string().trim().min(1, t('auth.errors.orgNameRequired')).max(120, t('auth.errors.nameMax')),
  bin: validation.bin(true),
})
const orgForm = useForm({
  defaultValues: { name: '', bin: '' },
  validators: { onBlur: orgSchema, onSubmit: orgSchema },
  canSubmitWhenInvalid: true,
  onSubmit: next,
})

const optionalPhone = z.string().refine(
  value => value.replace(/\D/g, '').length <= 1 || isKazakhstanPhone(value),
  t('auth.errors.phoneInvalid'),
)
const branchSchema = z.object({
  name: z.string().trim().min(1, t('auth.errors.branchNameRequired')).max(80, t('auth.errors.nameMax')),
  street: z.string().trim().min(1, t('auth.errors.streetRequired')),
  building: z.string().trim().min(1, t('auth.errors.buildingRequired')),
  zoneId: z.string().nullable(),
  contactName: z.string().trim().max(80, t('auth.errors.nameMax')),
  contactPhone: optionalPhone,
})
const branchForm = useForm({
  defaultValues: {
    name: t('auth.onboarding.cafe.branch.defaultName'),
    street: '',
    building: '',
    zoneId: null as string | null,
    contactName: '',
    contactPhone: '+7 ',
  },
  validators: { onBlur: branchSchema, onSubmit: branchSchema },
  canSubmitWhenInvalid: true,
  onSubmit: next,
})
const zoneOptions = demoZones.map(zone => ({ value: zone.id, label: zone.name }))

const inviteRoleOptions = computed(() => rolesFor('CAFE')
  .filter(role => role !== 'OWNER')
  .map(role => ({ value: role, label: t(`org.roles.${role}`) })))
const invited = ref<{ contact: string, role: string }[]>([])
const inviteSchema = z.object({
  contact: z.string().trim()
    .min(1, t('auth.errors.contactRequired'))
    .refine(value => z.email().safeParse(value).success || isKazakhstanPhone(value), t('auth.errors.contactInvalid')),
  role: z.string().min(1, t('auth.errors.roleRequired')),
})
const inviteForm = useForm({
  defaultValues: { contact: '', role: 'PURCHASER' },
  validators: { onBlur: inviteSchema, onSubmit: inviteSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    invited.value = [...invited.value, { contact: value.contact.trim(), role: value.role }]
    inviteForm.reset()
    toast({ title: t('auth.mock.title'), description: t('auth.mock.notSent'), tone: 'info' })
  },
})
const removeInvited = (contact: string) => {
  invited.value = invited.value.filter(item => item.contact !== contact)
}

/* ------------------------------------------------------------------ supplier */

const companySchema = z.object({
  name: z.string().trim().min(1, t('auth.errors.companyNameRequired')).max(120, t('auth.errors.nameMax')),
  legalName: z.string().trim().max(160, t('auth.errors.nameMax')),
  bin: validation.bin(false),
})
const companyForm = useForm({
  defaultValues: { name: '', legalName: '', bin: '' },
  validators: { onBlur: companySchema, onSubmit: companySchema },
  canSubmitWhenInvalid: true,
  onSubmit: next,
})

const contactsSchema = z.object({
  categories: z.array(z.string()).min(1, t('auth.errors.categoriesRequired')),
  contactEmail: validation.email(),
  contactPhone: optionalPhone,
  contactPerson: z.string().trim().max(80, t('auth.errors.nameMax')),
})
const contactsForm = useForm({
  defaultValues: { categories: [] as string[], contactEmail: '', contactPhone: '+7 ', contactPerson: '' },
  validators: { onBlur: contactsSchema, onSubmit: contactsSchema },
  canSubmitWhenInvalid: true,
  onSubmit: next,
})
const toggleCategory = (current: unknown, id: string): string[] => {
  const list = Array.isArray(current) ? (current as string[]) : []
  return list.includes(id) ? list.filter(item => item !== id) : [...list, id]
}

const verifySchema = z.object({
  confirmRight: z.boolean().refine(value => value, t('auth.errors.confirmRight')),
})
const verifyForm = useForm({
  defaultValues: { confirmRight: false },
  validators: { onBlur: verifySchema, onSubmit: verifySchema },
  canSubmitWhenInvalid: true,
  onSubmit: finish,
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
        :current="current.id"
      />

      <OCard padding="lg">
        <!-- ============ Cafe · 1. Organization ============ -->
        <section
          v-if="current.id === 'org'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.cafe.org.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.cafe.org.description') }}
            </p>
          </div>
          <OForm :form="orgForm">
            <OFormInput
              name="name"
              :label="t('auth.onboarding.cafe.org.name')"
              :hint="t('auth.onboarding.cafe.org.nameHint')"
              autocomplete="organization"
              required
            />
            <OFormInput
              name="bin"
              :label="t('auth.onboarding.bin')"
              :hint="t('auth.onboarding.cafe.org.binHint')"
              inputmode="numeric"
              :maxlength="12"
              placeholder="000000000000"
            />
            <OFormSubmit
              block
              size="lg"
              class="mt-2"
            >
              {{ t('auth.onboarding.next') }}
            </OFormSubmit>
          </OForm>
        </section>

        <!-- ============ Cafe · 2. First branch ============ -->
        <section
          v-else-if="current.id === 'branch'"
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
            <OFormSelect
              name="zoneId"
              :label="t('auth.onboarding.cafe.branch.zone')"
              :hint="t('auth.onboarding.cafe.branch.zoneHint')"
              :options="zoneOptions"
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
            <div class="mt-2 flex flex-col-reverse gap-3 sm:flex-row sm:justify-between">
              <OButton
                variant="ghost"
                icon-left="back"
                @click="back"
              >
                {{ t('auth.onboarding.back') }}
              </OButton>
              <OFormSubmit size="lg">
                {{ t('auth.onboarding.next') }}
              </OFormSubmit>
            </div>
          </OForm>
        </section>

        <!-- ============ Cafe · 3. Team ============ -->
        <section
          v-else-if="current.id === 'team'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.cafe.team.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.cafe.team.description') }}
            </p>
          </div>
          <OForm :form="inviteForm">
            <OFormInput
              name="contact"
              :label="t('auth.onboarding.cafe.team.contact')"
              :hint="t('auth.onboarding.cafe.team.contactHint')"
              autocomplete="off"
              autocapitalize="none"
              spellcheck="false"
            />
            <OFormSelect
              name="role"
              :label="t('auth.onboarding.cafe.team.role')"
              :hint="t('auth.onboarding.cafe.team.roleHint')"
              :options="inviteRoleOptions"
            />
            <OFormSubmit
              variant="secondary"
              icon-left="plus"
              class="self-start"
            >
              {{ t('auth.onboarding.cafe.team.add') }}
            </OFormSubmit>
          </OForm>

          <ul
            v-if="invited.length"
            class="flex flex-col divide-y divide-line rounded-component border border-line"
            :aria-label="t('auth.onboarding.cafe.team.listLabel')"
          >
            <li
              v-for="item in invited"
              :key="item.contact"
              class="flex items-center gap-3 px-4 py-3"
            >
              <span class="grid size-9 shrink-0 place-items-center rounded-control bg-mint text-action">
                <OIcon
                  name="mail"
                  :size="18"
                />
              </span>
              <span class="min-w-0 flex-1">
                <span class="block truncate text-sm font-medium text-ink">{{ item.contact }}</span>
                <span class="block text-xs text-muted">{{ t(`org.roles.${item.role}`) }}</span>
              </span>
              <OButton
                icon="x"
                variant="ghost"
                size="sm"
                :label="t('auth.onboarding.cafe.team.remove', { contact: item.contact })"
                @click="removeInvited(item.contact)"
              />
            </li>
          </ul>

          <div class="mt-2 flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between">
            <OButton
              variant="ghost"
              icon-left="back"
              @click="back"
            >
              {{ t('auth.onboarding.back') }}
            </OButton>
            <div class="flex flex-col-reverse gap-3 sm:flex-row">
              <OButton
                v-if="!invited.length"
                variant="ghost"
                @click="finish"
              >
                {{ t('auth.onboarding.skip') }}
              </OButton>
              <OButton
                size="lg"
                @click="finish"
              >
                {{ t('auth.onboarding.finish') }}
              </OButton>
            </div>
          </div>
        </section>

        <!-- ============ Supplier · 1. Company ============ -->
        <section
          v-else-if="current.id === 'company'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.supplier.company.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.supplier.company.description') }}
            </p>
          </div>
          <OForm :form="companyForm">
            <OFormInput
              name="name"
              :label="t('auth.onboarding.supplier.company.name')"
              :hint="t('auth.onboarding.supplier.company.nameHint')"
              autocomplete="organization"
              required
            />
            <OFormInput
              name="legalName"
              :label="t('auth.onboarding.supplier.company.legalName')"
              :hint="t('auth.onboarding.optional')"
            />
            <OFormInput
              name="bin"
              :label="t('auth.onboarding.bin')"
              :hint="t('auth.onboarding.supplier.company.binHint')"
              inputmode="numeric"
              :maxlength="12"
              placeholder="000000000000"
              required
            />
            <OFormSubmit
              block
              size="lg"
              class="mt-2"
            >
              {{ t('auth.onboarding.next') }}
            </OFormSubmit>
          </OForm>
        </section>

        <!-- ============ Supplier · 2. Categories and contacts ============ -->
        <section
          v-else-if="current.id === 'contacts'"
          aria-labelledby="onb-title"
          class="flex flex-col gap-5"
        >
          <div>
            <h2
              id="onb-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('auth.onboarding.supplier.contacts.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.supplier.contacts.description') }}
            </p>
          </div>
          <OForm :form="contactsForm">
            <OFormField
              v-slot="field"
              name="categories"
              :label="t('auth.onboarding.supplier.contacts.categories')"
              :hint="t('auth.onboarding.supplier.contacts.categoriesHint')"
              required
              fieldset
            >
              <div class="flex flex-wrap gap-2">
                <OChip
                  v-for="category in demoCategories"
                  :key="category.id"
                  :icon="category.icon"
                  :pressed="Array.isArray(field.value) && field.value.includes(category.id)"
                  @update:pressed="field.setValue(toggleCategory(field.value, category.id)); field.onBlur()"
                >
                  {{ category.name }}
                </OChip>
              </div>
            </OFormField>
            <OFormInput
              name="contactEmail"
              type="email"
              :label="t('auth.onboarding.supplier.contacts.email')"
              autocomplete="off"
              inputmode="email"
              autocapitalize="none"
              spellcheck="false"
              required
            />
            <div class="grid gap-4 sm:grid-cols-2">
              <OFormInput
                name="contactPhone"
                type="tel"
                :label="t('auth.common.phone')"
                :hint="t('auth.onboarding.optional')"
                autocomplete="off"
                inputmode="tel"
                placeholder="+7 700 000 00 00"
              />
              <OFormInput
                name="contactPerson"
                :label="t('auth.onboarding.supplier.contacts.person')"
                :hint="t('auth.onboarding.optional')"
                autocomplete="off"
              />
            </div>
            <div class="mt-2 flex flex-col-reverse gap-3 sm:flex-row sm:justify-between">
              <OButton
                variant="ghost"
                icon-left="back"
                @click="back"
              >
                {{ t('auth.onboarding.back') }}
              </OButton>
              <OFormSubmit size="lg">
                {{ t('auth.onboarding.next') }}
              </OFormSubmit>
            </div>
          </OForm>
        </section>

        <!-- ============ Supplier · 3. Right to manage ============ -->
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
              {{ t('auth.onboarding.supplier.verify.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ t('auth.onboarding.supplier.verify.description') }}
            </p>
          </div>
          <OAlert
            tone="info"
            :title="t('auth.onboarding.supplier.verify.manualTitle')"
          >
            {{ t('auth.onboarding.supplier.verify.manualBody') }}
          </OAlert>
          <OForm :form="verifyForm">
            <OFormCheckbox
              name="confirmRight"
              :label="t('auth.onboarding.supplier.verify.confirm')"
              :description="t('auth.onboarding.supplier.verify.confirmHint')"
            />
            <p class="text-sm text-muted">
              {{ t('auth.onboarding.supplier.verify.documents') }}
              <NuxtLink
                to="/supplier/verification"
                class="font-semibold text-action hover:underline"
              >
                {{ t('auth.onboarding.supplier.verify.documentsLink') }}
              </NuxtLink>
            </p>
            <div class="mt-2 flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between">
              <OButton
                variant="ghost"
                icon-left="back"
                @click="back"
              >
                {{ t('auth.onboarding.back') }}
              </OButton>
              <div class="flex flex-col-reverse gap-3 sm:flex-row">
                <OButton
                  variant="ghost"
                  @click="finish"
                >
                  {{ t('auth.onboarding.supplier.verify.later') }}
                </OButton>
                <OFormSubmit size="lg">
                  {{ t('auth.onboarding.finish') }}
                </OFormSubmit>
              </div>
            </div>
          </OForm>
        </section>
      </OCard>
    </div>
  </div>
</template>
