<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { SupplierProfile } from '~/utils/api-types-supplier'
import type { SupplierSummary } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'
import { addressLine, addressPatch, addressSchema, addressToForm, emptyAddressForm, mapAddressErrorField } from '~/utils/supplier-address'
import {
  CONTACT_KINDS,
  contactProblem,
  profileFormToPatch,
  profileToForm,
  type ContactDraft,
  type ProfileFormValues,
} from '~/utils/supplier-view'
import type { ContactKind } from '~/utils/api-types-catalog'

/**
 * Профиль компании (S-01, F-SUP-01, F-FIL-01) на настоящем API: описание на ru/kk, категории, контакты.
 * Адрес склада или офиса (D-37) правится отдельной формой со своим сохранением (PATCH `address` с версией профиля),
 * чтобы несохранённые правки описания не сбрасывались. Редактирует только PROFILE_MANAGE. Реквизиты живут в /org/settings. Правка профиля не обновляет
 * даты подтверждения цен и наличия (S-03). Загрузка логотипа отложена вместе с модулем файлов.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.profile.title') })

const { can, activeMembership } = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const categories = useCategories()
const state = useOwnSupplierProfile()
const delivery = useDeliveryTerms()
const editable = computed(() => can('PROFILE_MANAGE'))

const categoryList = computed(() => categories.categories.value)
const verified = computed(() => state.verified.value)
const profile = computed<SupplierProfile | null>(() => state.profile.value)
const loading = computed(() => state.pending.value && profile.value === null)
const failed = computed(() => state.error.value !== null)

useTour('supplier-profile', { ready: () => !loading.value && !failed.value && profile.value !== null && editable.value })

/* ------------------------------------------------------------------ contact rules per kind */

type ContactRule = { type: 'tel' | 'email' | 'url' | 'text', inputmode: 'tel' | 'email' | 'url' | 'text', placeholder: string }

const CONTACT_RULES: Record<ContactKind, ContactRule> = {
  WHATSAPP: { type: 'tel', inputmode: 'tel', placeholder: '+7 700 000 00 00' },
  PHONE: { type: 'tel', inputmode: 'tel', placeholder: '+7 700 000 00 00' },
  EMAIL: { type: 'email', inputmode: 'email', placeholder: 'sales@example.test' },
  TELEGRAM: { type: 'text', inputmode: 'text', placeholder: '@username' },
  WEBSITE: { type: 'url', inputmode: 'url', placeholder: 'https://example.test' },
  INSTAGRAM: { type: 'text', inputmode: 'text', placeholder: '@username' },
}

/** `null` — the value is fine for this kind; otherwise the message for the field. */
const contactError = (contact: ContactDraft): string | null => {
  const problem = contactProblem(contact)
  if (problem === null) {
    return null
  }
  return problem === 'EMPTY' ? t('supplierCabinet.profile.errors.contactEmpty') : t(`supplierCabinet.profile.errors.contact.${contact.kind}`)
}

const schema = z.object({
  descriptionRu: z.string().trim().min(1, t('supplierCabinet.profile.errors.description')).max(600, t('supplierCabinet.profile.errors.descriptionMax')),
  descriptionKk: z.string().max(600, t('supplierCabinet.profile.errors.descriptionMax')),
  categoryIds: z.array(z.string()).min(1, t('supplierCabinet.profile.errors.categories')),
  contacts: z.array(z.object({
    kind: z.enum(CONTACT_KINDS),
    value: z.string(),
    label: z.string().max(60, t('supplierCabinet.profile.errors.label')),
    preferred: z.boolean(),
  })),
}).superRefine((value, ctx) => {
  value.contacts.forEach((contact, index) => {
    const message = contactError(contact)
    if (message) {
      ctx.addIssue({ code: 'custom', path: ['contacts', index, 'value'], message })
    }
  })
})

const blank: ProfileFormValues = { descriptionRu: '', descriptionKk: '', categoryIds: [], contacts: [] }

const form = useForm({
  defaultValues: blank,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    try {
      const saved = await state.save(profileFormToPatch(value))
      form.reset(profileToForm(saved))
      toast({
        title: t('supplierCabinet.profile.saved.title'),
        description: t('supplierCabinet.profile.saved.description'),
        tone: 'success',
      })
    }
    catch (error) {
      const apiError = toApiError(error)
      handle(apiError, { form })
      if (apiError.code === 'CONCURRENT_MODIFICATION') {
        await state.refresh()
      }
    }
  },
})

// The form is filled when the profile arrives (and again after a reload that follows a version conflict).
// Saving the address bumps the version too, but must not wipe the description the user is still typing.
let keepMainForm = false
watch(profile, (value, previous) => {
  if (keepMainForm) {
    keepMainForm = false
    return
  }
  if (value && value.version !== previous?.version) {
    form.reset(profileToForm(value))
  }
}, { immediate: true })

/* ------------------------------------------------------------------ address (D-37) */

const addressValidation = addressSchema({
  streetRequired: t('auth.errors.streetRequired'),
  buildingRequired: t('auth.errors.buildingRequired'),
  max: t('auth.errors.nameMax'),
  commentMax: t('org.branches.errors.commentMax'),
})

const saveAddress = async (patch: ReturnType<typeof addressPatch>): Promise<boolean> => {
  keepMainForm = true
  try {
    const saved = await state.save(patch)
    addressForm.reset(addressToForm(saved.address))
    toast({
      title: saved.address ? t('supplierCabinet.profile.address.saved.title') : t('supplierCabinet.profile.address.cleared.title'),
      description: t('supplierCabinet.profile.address.saved.description'),
      tone: 'success',
    })
    return true
  }
  catch (error) {
    keepMainForm = false
    const apiError = toApiError(error)
    handle(apiError, { form: addressForm, mapField: mapAddressErrorField })
    if (apiError.code === 'CONCURRENT_MODIFICATION') {
      await state.refresh()
    }
    return false
  }
}

const addressForm = useForm({
  defaultValues: emptyAddressForm(),
  validators: { onBlur: addressValidation, onSubmit: addressValidation },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    await saveAddress(addressPatch(value))
  },
})
// Refilled only when the saved address itself changes, not on every profile save.
watch(() => JSON.stringify(profile.value?.address ?? null), () => {
  addressForm.reset(addressToForm(profile.value?.address))
}, { immediate: true })

const clearAddress = async () => {
  await saveAddress(addressPatch(null))
}
const savedAddress = computed(() => profile.value?.address ?? null)
const savedAddressLine = computed(() => (savedAddress.value ? addressLine(savedAddress.value, t('ui.addressFields.cityAlmaty')) : ''))

// Narrow subscriptions: the list re-renders on add/remove or a kind change, not on every keystroke.
const contactCount = useSelector(form.store, state => state.values.contacts.length)
const contactKinds = useSelector(form.store, state => state.values.contacts.map(contact => contact.kind).join(','))
const kindAt = (index: number): ContactKind => (contactKinds.value.split(',')[index] ?? 'PHONE') as ContactKind
const values = useSelector(form.store, state => state.values)

const addContact = () => {
  form.pushFieldValue('contacts', { kind: 'PHONE', value: '', label: '', preferred: false })
}
const removeContact = (index: number) => {
  form.removeFieldValue('contacts', index)
}
/** At most one contact is the main one: turning it on here turns it off elsewhere. */
const setPreferred = (index: number, on: boolean) => {
  values.value.contacts.forEach((_, position) => {
    form.setFieldValue(`contacts[${position}].preferred` as 'contacts[0].preferred', on && position === index)
  })
}

const kindOptions = computed(() => CONTACT_KINDS.map(kind => ({ value: kind, label: t(`supplierCabinet.contactKinds.${kind}`) })))
const descriptionTabs = computed(() => [
  { value: 'ru', label: t('supplierCabinet.profile.descriptionTabs.ru') },
  { value: 'kk', label: t('supplierCabinet.profile.descriptionTabs.kk') },
])
const descriptionTab = ref('ru')

const toggleCategory = (current: unknown, id: string): string[] => {
  const list = Array.isArray(current) ? (current as string[]) : []
  return list.includes(id) ? list.filter(item => item !== id) : [...list, id]
}

/* ------------------------------------------------------------------ «Как вас видят кафе» */

const organizationName = computed(() => activeMembership.value?.organizationName ?? '')
const servedNames = computed(() => (delivery.terms.value?.zones ?? []).map(zone => zone.zoneName ?? '').filter(Boolean))
const knownDelivery = computed(() => (delivery.terms.value?.zones ?? []).some(zone => zone.cost.kind === 'FIXED' || zone.cost.kind === 'FREE_FROM'))
const minimumAmount = computed(() => {
  const minimum = delivery.terms.value?.minimumOrder
  return minimum?.kind === 'AMOUNT' ? minimum.amount : null
})

const channelOf: Partial<Record<ContactKind, 'whatsapp' | 'phone' | 'email'>> = { WHATSAPP: 'whatsapp', PHONE: 'phone', EMAIL: 'email' }

const preview = computed<SupplierSummary>(() => ({
  id: 'preview',
  name: organizationName.value,
  categories: categories.categories.value.filter(category => values.value.categoryIds.includes(category.id)).map(category => category.name),
  deliveryZone: servedNames.value.length > 0 ? servedNames.value.slice(0, 2).join(', ') + (servedNames.value.length > 2 ? ` +${servedNames.value.length - 2}` : '') : undefined,
  minOrder: minimumAmount.value,
  deliveryStatus: knownDelivery.value ? 'known' : 'needs_clarification',
  deliveryCost: null,
  contacts: values.value.contacts.flatMap((contact) => {
    const channel = channelOf[contact.kind]
    return channel && contactError(contact) === null ? [{ channel, value: contact.value.trim() }] : []
  }),
  origin: 'claimed',
  source: t('supplierCabinet.profile.preview.source'),
  updatedAt: profile.value?.updatedAt,
}))

const showPreviewNote = () => {
  toast({ title: t('supplierCabinet.profile.preview.openTitle'), description: t('supplierCabinet.profile.preview.openBody'), tone: 'info' })
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.profile.title')"
      :description="$t('supplierCabinet.profile.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    />

    <div
      v-if="loading"
      class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="26rem"
      />
      <OSkeleton
        shape="block"
        height="18rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="failed"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="state.refresh()"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="profile"
      class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] @4xl:items-start"
    >
      <div class="flex min-w-0 flex-col gap-6">
        <OAlert
          v-if="!editable"
          tone="info"
          :title="$t('supplierCabinet.profile.readOnly.title')"
        >
          {{ $t('supplierCabinet.profile.readOnly.body') }}
        </OAlert>

        <OForm
          v-if="editable"
          id="profile-form"
          :form="form"
          class="gap-6"
        >
          <OCard as="section">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.profile.sections.description') }}
            </h2>
            <OTabs
              v-model="descriptionTab"
              :items="descriptionTabs"
              :label="$t('supplierCabinet.profile.sections.description')"
            >
              <template #panel-ru>
                <OFormTextarea
                  name="descriptionRu"
                  :label="$t('supplierCabinet.profile.fields.descriptionRu')"
                  :hint="$t('supplierCabinet.profile.fields.descriptionHint')"
                  :rows="4"
                  :maxlength="600"
                  counter
                  required
                />
              </template>
              <template #panel-kk>
                <OFormTextarea
                  name="descriptionKk"
                  :label="$t('supplierCabinet.profile.fields.descriptionKk')"
                  :hint="$t('supplierCabinet.profile.fields.descriptionKkHint')"
                  :rows="4"
                  :maxlength="600"
                  counter
                />
              </template>
            </OTabs>
          </OCard>

          <OCard as="section">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.profile.sections.categories') }}
            </h2>
            <OFormField
              v-slot="field"
              name="categoryIds"
              :label="$t('supplierCabinet.profile.fields.categories')"
              :hint="$t('supplierCabinet.profile.fields.categoriesHint')"
              required
              fieldset
            >
              <div class="flex flex-wrap gap-2">
                <OChip
                  v-for="category in categoryList"
                  :key="category.id"
                  :pressed="Array.isArray(field.value) && field.value.includes(category.id)"
                  @update:pressed="field.setValue(toggleCategory(field.value, category.id)); field.onBlur()"
                >
                  {{ category.name }}
                </OChip>
              </div>
            </OFormField>
          </OCard>

          <OCard
            as="section"
            data-tour="profile-contacts"
          >
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.profile.sections.contacts') }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('supplierCabinet.profile.fields.contactsHint') }}
            </p>
            <ul
              v-if="contactCount > 0"
              class="flex flex-col gap-4"
            >
              <li
                v-for="index in contactCount"
                :key="index"
                class="flex flex-col gap-3 rounded-field border border-line p-3"
              >
                <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]">
                  <OFormSelect
                    :name="`contacts[${index - 1}].kind`"
                    :label="$t('supplierCabinet.profile.fields.contactKind')"
                    :options="kindOptions"
                  />
                  <OFormInput
                    :name="`contacts[${index - 1}].value`"
                    :label="$t('supplierCabinet.profile.fields.contactValue')"
                    :type="CONTACT_RULES[kindAt(index - 1)].type"
                    :inputmode="CONTACT_RULES[kindAt(index - 1)].inputmode"
                    :placeholder="CONTACT_RULES[kindAt(index - 1)].placeholder"
                    autocomplete="off"
                    required
                  />
                </div>
                <OFormInput
                  :name="`contacts[${index - 1}].label`"
                  :label="$t('supplierCabinet.profile.fields.contactLabel')"
                  :placeholder="$t('supplierCabinet.profile.fields.contactLabelPlaceholder')"
                />
                <div class="flex flex-wrap items-center justify-between gap-3">
                  <OFormField
                    v-slot="field"
                    :name="`contacts[${index - 1}].preferred`"
                  >
                    <OSwitch
                      :id="field.id"
                      :model-value="Boolean(field.value)"
                      :label="$t('supplierCabinet.profile.fields.contactPreferred')"
                      @update:model-value="setPreferred(index - 1, $event)"
                    />
                  </OFormField>
                  <OButton
                    variant="danger"
                    size="sm"
                    icon-left="trash"
                    @click="removeContact(index - 1)"
                  >
                    {{ $t('supplierCabinet.profile.fields.contactRemove') }}
                  </OButton>
                </div>
              </li>
            </ul>
            <p
              v-else
              class="rounded-field bg-warn-bg p-3 text-sm text-ink"
            >
              {{ $t('supplierCabinet.profile.fields.contactsNone') }}
            </p>
            <div>
              <OButton
                variant="secondary"
                icon-left="plus"
                @click="addContact"
              >
                {{ $t('supplierCabinet.profile.fields.contactAdd') }}
              </OButton>
            </div>
          </OCard>

          <div class="flex flex-col items-start gap-2">
            <OFormSubmit class="max-md:hidden">
              {{ $t('supplierCabinet.profile.save') }}
            </OFormSubmit>
            <p class="text-xs text-muted">
              {{ $t('supplierCabinet.profile.s03Note') }}
            </p>
          </div>
        </OForm>

        <OCard
          v-else
          as="section"
        >
          <h2 class="font-display text-base font-semibold text-ink">
            {{ $t('supplierCabinet.profile.sections.description') }}
          </h2>
          <p class="text-sm break-words text-ink">
            {{ profile?.description?.ru }}
          </p>
        </OCard>

        <OCard
          as="section"
          aria-labelledby="profile-address-title"
          data-test="address-section"
        >
          <h2
            id="profile-address-title"
            class="font-display text-base font-semibold text-ink"
          >
            {{ $t('supplierCabinet.profile.sections.address') }}
          </h2>
          <p class="text-sm text-muted">
            {{ $t('supplierCabinet.profile.address.hint') }}
          </p>
          <OAlert
            v-if="!savedAddress"
            tone="warn"
          >
            {{ $t('supplierCabinet.profile.address.none') }}
          </OAlert>
          <OForm
            v-if="editable"
            :form="addressForm"
            class="gap-4"
          >
            <OAddressFields />
            <div class="flex flex-wrap items-center gap-3">
              <OFormSubmit>
                {{ $t('supplierCabinet.profile.address.save') }}
              </OFormSubmit>
              <OButton
                v-if="savedAddress"
                variant="danger"
                size="sm"
                icon-left="trash"
                @click="clearAddress"
              >
                {{ $t('supplierCabinet.profile.address.clear') }}
              </OButton>
            </div>
          </OForm>
          <p
            v-else-if="savedAddress"
            class="text-sm break-words text-ink"
          >
            {{ savedAddressLine }}
          </p>
          <OSupplierMap
            v-if="savedAddress"
            :line="savedAddressLine"
            :location="savedAddress.location"
            :title="organizationName"
          />
        </OCard>
      </div>

      <aside
        class="flex min-w-0 flex-col gap-4 @4xl:sticky @4xl:top-4"
        :aria-label="$t('supplierCabinet.profile.preview.title')"
      >
        <h2 class="font-display text-base font-semibold text-ink">
          {{ $t('supplierCabinet.profile.preview.title') }}
        </h2>
        <p class="-mt-2 text-sm text-muted">
          {{ $t('supplierCabinet.profile.preview.description') }}
        </p>
        <OAlert
          v-if="!verified"
          tone="warn"
        >
          {{ $t('supplierCabinet.profile.preview.notPublished') }}
        </OAlert>
        <OSupplierCard
          :supplier="preview"
          @open="showPreviewNote"
        />
        <OCard>
          <h3 class="text-sm font-semibold text-ink">
            {{ $t('supplierCabinet.profile.requisites.title') }}
          </h3>
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.profile.requisites.note') }}
          </p>
          <template
            v-if="can('ORGANIZATION_UPDATE')"
            #footer
          >
            <OButton
              to="/org/settings"
              variant="ghost"
              size="sm"
              icon-right="arrow"
            >
              {{ $t('supplierCabinet.profile.requisites.edit') }}
            </OButton>
          </template>
        </OCard>
        <p class="text-xs text-muted">
          {{ $t('supplierCabinet.profile.preview.updated', { date: formatDate(profile?.updatedAt ?? '') }) }}
        </p>
      </aside>
    </div>

    <OMobileAction v-if="editable && profile">
      <OButton
        type="submit"
        form="profile-form"
        block
      >
        {{ $t('supplierCabinet.profile.save') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
