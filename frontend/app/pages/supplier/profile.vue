<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoCategories } from '~/mocks/catalog'
import { useDemoSession } from '~/mocks/session'
import {
  CONTACT_KINDS,
  demoDelivery,
  demoSupplierProfile,
  kzt,
  useDemoRetry,
  useDemoVerification,
  type ContactDraft,
  type ContactKind,
} from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import type { SupplierSummary } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'

/**
 * Профиль компании (S-01, F-SUP-01, F-FIL-01): описание на ru/kk, категории, контакты, логотип.
 * Редактирует только PROFILE_MANAGE. Реквизиты живут в /org/settings. Правка профиля не обновляет
 * даты подтверждения цен и наличия (S-03). Макет: данные не отправляются.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.profile.title') })

const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()
const verification = useDemoVerification()
const editable = computed(() => can('PROFILE_MANAGE'))
const profile = demoSupplierProfile
const delivery = demoDelivery()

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

const isPhone = (value: string) => /^\+?[\d\s()-]+$/.test(value) && value.replace(/\D/g, '').length >= 10 && value.replace(/\D/g, '').length <= 15

/** `null` — the value is fine for this kind; otherwise the message for the field. */
const contactError = (contact: ContactDraft): string | null => {
  const value = contact.value.trim()
  if (value === '') {
    return t('supplierCabinet.profile.errors.contactEmpty')
  }
  const valid: Record<ContactKind, boolean> = {
    WHATSAPP: isPhone(value),
    PHONE: isPhone(value),
    EMAIL: z.email().safeParse(value).success,
    TELEGRAM: /^@[A-Za-z0-9_]{5,32}$/.test(value),
    WEBSITE: /^https?:\/\/[^\s.]+\.\S+$/.test(value),
    INSTAGRAM: /^(@[A-Za-z0-9._]{1,30}|https?:\/\/(www\.)?instagram\.com\/\S+)$/.test(value),
  }
  return valid[contact.kind] ? null : t(`supplierCabinet.profile.errors.contact.${contact.kind}`)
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

const form = useForm({
  defaultValues: {
    descriptionRu: profile.descriptionRu,
    descriptionKk: profile.descriptionKk,
    categoryIds: [...profile.categoryIds],
    contacts: profile.contacts.map(contact => ({ ...contact })),
  },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    toast({
      title: t('supplierCabinet.profile.saved.title'),
      description: t('supplierCabinet.profile.saved.description'),
      tone: 'info',
    })
  },
})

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

/* ------------------------------------------------------------------ logo */

const logoFile = ref<File | null>(null)
const onLogo = (files: File[]) => {
  logoFile.value = files[0] ?? null
}
const sizeKb = (size: number) => Math.max(1, Math.round(size / 1024))

/* ------------------------------------------------------------------ «Как вас видят кафе» */

const servedNames = delivery.zones.filter(zone => zone.served).map(zone => zone.zoneName)
const knownDelivery = delivery.zones.some(zone => zone.served && (zone.costKind === 'FIXED' || zone.costKind === 'FREE_FROM'))

const channelOf: Partial<Record<ContactKind, 'whatsapp' | 'phone' | 'email'>> = { WHATSAPP: 'whatsapp', PHONE: 'phone', EMAIL: 'email' }

const preview = computed<SupplierSummary>(() => ({
  id: 'preview',
  name: profile.organizationName,
  categories: demoCategories.filter(category => values.value.categoryIds.includes(category.id)).map(category => category.name),
  deliveryZone: servedNames.length > 0 ? servedNames.slice(0, 2).join(', ') + (servedNames.length > 2 ? ` +${servedNames.length - 2}` : '') : undefined,
  minOrder: delivery.minimumOrder.kind === 'AMOUNT' && delivery.minimumOrder.amount !== null ? kzt(delivery.minimumOrder.amount) : null,
  deliveryStatus: knownDelivery ? 'known' : 'needs_clarification',
  deliveryCost: null,
  contacts: values.value.contacts.flatMap((contact) => {
    const channel = channelOf[contact.kind]
    return channel && contactError(contact) === null ? [{ channel, value: contact.value.trim() }] : []
  }),
  origin: 'claimed',
  source: t('supplierCabinet.profile.preview.source'),
  updatedAt: profile.updatedAt,
}))

const requisites = computed(() => [
  { term: t('supplierCabinet.profile.requisites.legalName'), value: profile.requisites.legalName },
  { term: t('supplierCabinet.profile.requisites.bin'), value: profile.requisites.bin },
  { term: t('supplierCabinet.profile.requisites.address'), value: profile.requisites.address },
])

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
      v-if="viewState === 'loading'"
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
      v-else-if="viewState === 'error'"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else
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
          </OCard>

          <OCard as="section">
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

          <OCard as="section">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('supplierCabinet.profile.sections.logo') }}
            </h2>
            <div
              v-if="logoFile"
              class="flex min-w-0 flex-wrap items-center gap-3"
            >
              <OAvatar
                :name="profile.organizationName"
                size="lg"
              />
              <p class="min-w-0 flex-1 text-sm break-all text-ink">
                {{ logoFile.name }}
                <span class="block text-xs text-muted">{{ $t('supplierCabinet.profile.logo.size', { size: sizeKb(logoFile.size) }) }}</span>
              </p>
              <OButton
                variant="secondary"
                size="sm"
                icon-left="x"
                @click="logoFile = null"
              >
                {{ $t('supplierCabinet.profile.logo.remove') }}
              </OButton>
            </div>
            <OFileUpload
              v-else
              accept=".jpg,.jpeg,.png"
              :max-size-mb="2"
              :label="$t('supplierCabinet.profile.logo.label')"
              :hint="$t('supplierCabinet.profile.logo.hint')"
              @select="onLogo"
            />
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
            {{ profile.descriptionRu }}
          </p>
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
          v-if="verification !== 'VERIFIED'"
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
          <ODescriptionList
            :items="requisites"
            layout="stacked"
          />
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
          {{ $t('supplierCabinet.profile.preview.updated', { date: formatDate(profile.updatedAt) }) }}
        </p>
      </aside>
    </div>

    <OMobileAction v-if="editable && viewState === 'ready'">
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
