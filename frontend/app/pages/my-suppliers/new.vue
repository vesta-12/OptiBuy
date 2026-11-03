<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoCategories } from '~/mocks/catalog'
import {
  CONTACT_KINDS,
  contactInputMode,
  contactValueIssue,
  useDemoSupplierBook,
  type PersonalContactKind,
} from '~/mocks/relationships'
import { useDemoSession } from '~/mocks/session'

/**
 * Personal record about a supplier outside the platform (C-05, F-REL-02). One task: give the
 * record a name and, if known, how to reach the supplier. Only the name is required.
 * The record is visible only to this cafe and is never published to the catalog.
 * MOCKUP: nothing is sent; the record is added to the in-memory demo list.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('mySuppliers.new.title') })

const router = useRouter()
const { toast } = useToast()
const { can } = useDemoSession()
const { createPrivate } = useDemoSupplierBook()

const canManage = computed(() => can('SUPPLIERS_MANAGE'))

type ContactRow = { id: string, kind: PersonalContactKind, value: string, label: string }

const contactSchema = z.object({
  id: z.string(),
  kind: z.enum(['whatsapp', 'phone', 'email', 'telegram']),
  value: z.string(),
  label: z.string().max(60, t('mySuppliers.errors.labelMax')),
}).superRefine((contact, ctx) => {
  const issue = contactValueIssue(contact.kind, contact.value)
  if (issue) {
    ctx.addIssue({ code: 'custom', path: ['value'], message: t(`mySuppliers.errors.contact.${issue}`) })
  }
})

const schema = z.object({
  name: z.string().trim().min(1, t('mySuppliers.new.errors.nameRequired')).max(120, t('mySuppliers.new.errors.nameMax')),
  categoryIds: z.array(z.string()),
  contacts: z.array(contactSchema).max(10, t('mySuppliers.new.errors.contactsMax')),
  note: z.string().max(500, t('mySuppliers.errors.noteMax')),
})

const form = useForm({
  defaultValues: {
    name: '',
    categoryIds: [] as string[],
    contacts: [] as ContactRow[],
    note: '',
  },
  validators: { onBlur: schema, onSubmit: schema },
  // The submit button stays active so an incomplete form reveals every error.
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const record = createPrivate({
      name: value.name,
      categoryIds: value.categoryIds,
      contacts: value.contacts.map(contact => ({
        kind: contact.kind,
        value: contact.value.trim(),
        label: contact.label.trim() || null,
      })),
      note: value.note.trim() || null,
    })
    toast({
      title: t('mySuppliers.mockToast'),
      description: t('mySuppliers.new.createdDemo', { name: record.name }),
      tone: 'info',
    })
    return router.push(`/my-suppliers/${record.id}`)
  },
})

const isSubmitting = useSelector(form.store, state => state.isSubmitting)

/* ---------------------------------------------------------------- contacts editor */

// Only ids and kinds are subscribed to: typing in a value does not re-render the whole editor.
const rowKeys = useSelector(form.store, state => state.values.contacts.map(contact => `${contact.id}:${contact.kind}`).join('|'))
const rows = computed(() => (rowKeys.value
  ? rowKeys.value.split('|').map((item) => {
      const [id, kind] = item.split(':')
      return { id: id ?? '', kind: (kind ?? 'whatsapp') as PersonalContactKind }
    })
  : []))

let rowCounter = 0
const addContact = () => {
  rowCounter += 1
  form.pushFieldValue('contacts', { id: `new-contact-${rowCounter}`, kind: 'whatsapp', value: '', label: '' })
}
const removeContact = (index: number) => {
  form.removeFieldValue('contacts', index)
}

const kindOptions = computed(() => CONTACT_KINDS.map(kind => ({ value: kind, label: t(`mySuppliers.contactKind.${kind}`) })))

const valuePlaceholder: Record<PersonalContactKind, string> = {
  whatsapp: '+7 700 000 00 00',
  phone: '+7 700 000 00 00',
  email: 'name@example.test',
  telegram: '@username',
}

/* ---------------------------------------------------------------- categories */

const toggleCategory = (current: unknown, id: string, setValue: (value: unknown) => void) => {
  const list = Array.isArray(current) ? (current as string[]) : []
  setValue(list.includes(id) ? list.filter(item => item !== id) : [...list, id])
}
const isCategorySelected = (current: unknown, id: string): boolean =>
  Array.isArray(current) && (current as string[]).includes(id)
</script>

<template>
  <div>
    <OPageHeader
      :title="t('mySuppliers.new.title')"
      :description="t('mySuppliers.new.description')"
      :back="{ to: '/my-suppliers', label: t('mySuppliers.back') }"
    />

    <OEmptyState
      v-if="!canManage"
      icon="lock"
      :title="t('mySuppliers.noAccessTitle')"
      :description="t('mySuppliers.noAccessText')"
    >
      <template #actions>
        <OButton
          variant="secondary"
          to="/my-suppliers"
        >
          {{ t('mySuppliers.back') }}
        </OButton>
      </template>
    </OEmptyState>

    <div
      v-else
      class="flex max-w-3xl flex-col gap-6"
    >
      <OPrivacyNote variant="private-price">
        {{ t('mySuppliers.new.privacyDetail') }}
      </OPrivacyNote>

      <OForm
        id="new-supplier-form"
        :form="form"
        class="gap-6"
      >
        <OCard as="section">
          <h2 class="font-display text-base font-semibold text-ink">
            {{ t('mySuppliers.new.aboutHeading') }}
          </h2>
          <OFormInput
            name="name"
            :label="t('mySuppliers.new.name')"
            :hint="t('mySuppliers.new.nameHint')"
            required
            autocomplete="off"
            :maxlength="120"
          />
          <OFormField
            v-slot="field"
            name="categoryIds"
            :label="t('mySuppliers.new.categories')"
            :hint="t('mySuppliers.new.categoriesHint')"
            fieldset
          >
            <div
              class="flex flex-wrap gap-2"
              role="group"
              :aria-labelledby="field.labelId"
            >
              <OChip
                v-for="category in demoCategories"
                :key="category.id"
                :pressed="isCategorySelected(field.value, category.id)"
                @update:pressed="toggleCategory(field.value, category.id, field.setValue)"
              >
                {{ category.name }}
              </OChip>
            </div>
          </OFormField>
        </OCard>

        <OCard as="section">
          <div class="flex flex-col gap-1">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ t('mySuppliers.new.contactsHeading') }}
            </h2>
            <p class="text-sm text-muted">
              {{ t('mySuppliers.new.contactsDescription') }}
            </p>
          </div>

          <ul
            v-if="rows.length"
            class="flex flex-col gap-3"
          >
            <li
              v-for="(row, index) in rows"
              :key="`${row.id}-${index}`"
              class="flex flex-col gap-3 rounded-field border border-line bg-canvas p-3 @3xl:p-4"
            >
              <div class="flex items-center justify-between gap-2">
                <h3 class="text-sm font-semibold text-ink">
                  {{ t('mySuppliers.new.contactN', { n: index + 1 }) }}
                </h3>
                <OButton
                  icon="trash"
                  variant="ghost"
                  size="sm"
                  :label="t('mySuppliers.new.removeContact', { n: index + 1 })"
                  @click="removeContact(index)"
                />
              </div>
              <div class="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-[minmax(0,12rem)_minmax(0,1fr)_minmax(0,1fr)]">
                <OFormSelect
                  :name="`contacts[${index}].kind`"
                  :options="kindOptions"
                  :label="t('mySuppliers.new.contactKind')"
                />
                <OFormInput
                  :name="`contacts[${index}].value`"
                  :label="t('mySuppliers.new.contactValue')"
                  :type="contactInputMode[row.kind]"
                  :inputmode="contactInputMode[row.kind]"
                  :placeholder="valuePlaceholder[row.kind]"
                  autocomplete="off"
                  autocapitalize="none"
                  :spellcheck="false"
                />
                <OFormInput
                  :name="`contacts[${index}].label`"
                  :label="t('mySuppliers.new.contactLabel')"
                  :hint="t('mySuppliers.new.contactLabelHint')"
                  :maxlength="60"
                  autocomplete="off"
                />
              </div>
            </li>
          </ul>
          <p
            v-else
            class="rounded-field bg-canvas p-3 text-sm text-muted"
          >
            {{ t('mySuppliers.new.contactsNone') }}
          </p>

          <OButton
            variant="secondary"
            icon-left="plus"
            class="self-start"
            @click="addContact"
          >
            {{ t('mySuppliers.new.addContact') }}
          </OButton>
        </OCard>

        <OCard as="section">
          <h2 class="font-display text-base font-semibold text-ink">
            {{ t('mySuppliers.new.noteHeading') }}
          </h2>
          <OFormTextarea
            name="note"
            :label="t('mySuppliers.new.note')"
            :hint="t('mySuppliers.new.noteHint')"
            :rows="3"
            :maxlength="500"
            counter
          />
        </OCard>

        <div class="flex flex-wrap items-center gap-3 max-md:hidden">
          <OFormSubmit>{{ t('mySuppliers.new.submit') }}</OFormSubmit>
          <OButton
            variant="ghost"
            to="/my-suppliers"
          >
            {{ t('mySuppliers.cancel') }}
          </OButton>
        </div>
      </OForm>
    </div>

    <OMobileAction v-if="canManage">
      <OButton
        type="submit"
        form="new-supplier-form"
        block
        :loading="isSubmitting"
      >
        {{ t('mySuppliers.new.submit') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
