<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { Contact, ContactKind } from '~/utils/api-types-catalog'
import type { AdminSupplier } from '~/utils/api-types-admin-platform'
import { applyServerErrors } from '~/utils/forms'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/suppliers/[supplierId] (D-42): the profile of a supplier. The operator edits the name, legal name, BIN,
 * descriptions (ru/kk), contacts, address and categories, publishes or hides the profile, and goes to its offers.
 * A change carries the version of the profile; a conflict reloads it.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { report } = useAdminErrors()
useOperatorGuard()
const api = useAdminApi()
const categories = useCategories()
const supplierId = computed(() => String(route.params.supplierId))

const remote = useRemote<AdminSupplier>(() => api.suppliers.get(supplierId.value), [supplierId])
const supplier = remote.data
useHead({ title: () => supplier.value?.name ?? t('admin.suppliers.title') })

/* ------------------------------------------------------------------ edit form */

const tooLong = t('admin.accountForm.errors.max')
const max = (_limit: number) => tooLong
const schema = z.object({
  name: z.string().trim().min(1, t('admin.suppliers.errors.name')).max(200, max(200)),
  legalName: z.string().trim().max(300, max(300)),
  bin: z.string().trim().refine(value => value === '' || /^\d{12}$/.test(value), t('admin.suppliers.errors.bin')),
  descriptionRu: z.string().trim().max(2000, max(2000)),
  descriptionKk: z.string().trim().max(2000, max(2000)),
  street: z.string().trim().max(200, max(200)),
  building: z.string().trim().max(50, max(50)),
  unit: z.string().trim().max(50, max(50)),
}).superRefine((value, context) => {
  if ((value.street === '') !== (value.building === '')) {
    context.addIssue({ code: 'custom', path: [value.street === '' ? 'street' : 'building'], message: t('admin.suppliers.errors.address') })
  }
})
const values = (item: AdminSupplier | null) => ({
  name: item?.name ?? '',
  legalName: item?.legalName ?? '',
  bin: item?.bin ?? '',
  descriptionRu: item?.description?.ru ?? '',
  descriptionKk: item?.description?.kk ?? '',
  street: item?.address?.street ?? '',
  building: item?.address?.building ?? '',
  unit: item?.address?.unit ?? '',
})

const contacts = ref<Contact[]>([])
const categoryIds = ref<string[]>([])
const editOpen = ref(false)

const form = useForm({
  defaultValues: values(null),
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const current = supplier.value
    if (!current) {
      return
    }
    const description = value.descriptionRu || value.descriptionKk ? { ru: value.descriptionRu, kk: value.descriptionKk || null } : null
    try {
      await api.suppliers.update(current.id, {
        name: value.name.trim(),
        legalName: value.legalName.trim() || null,
        bin: value.bin.trim() || null,
        description,
        contacts: contacts.value.filter(item => item.value.trim() !== '').map(item => ({ ...item, value: item.value.trim(), label: item.label?.trim() || null })),
        categoryIds: categoryIds.value,
        ...(value.street
          ? { address: { city: 'ALMATY' as const, street: value.street, building: value.building, unit: value.unit || null, comment: current.address?.comment ?? null, location: current.address?.location ?? null } }
          : {}),
        version: current.version,
      })
      editOpen.value = false
      toast({ title: t('admin.suppliers.savedToast'), tone: 'success' })
      await remote.refresh()
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.problem?.errors?.length) {
        applyServerErrors(form, error.problem)
      }
      else if (await report(error, { reload: remote.refresh })) {
        editOpen.value = false
      }
    }
  },
})
const openEdit = () => {
  form.reset(values(supplier.value))
  contacts.value = (supplier.value?.contacts ?? []).map(item => ({ ...item }))
  categoryIds.value = [...(supplier.value?.categoryIds ?? [])]
  editOpen.value = true
}

const contactKinds: ContactKind[] = ['WHATSAPP', 'PHONE', 'EMAIL', 'TELEGRAM', 'WEBSITE', 'INSTAGRAM']
const contactOptions = computed(() => contactKinds.map(value => ({ value, label: t(`admin.suppliers.contactKinds.${value}`) })))
const addContact = () => contacts.value.push({ kind: 'WHATSAPP', value: '', label: null, preferred: false })
const removeContact = (index: number) => contacts.value.splice(index, 1)
const toggleCategory = (id: string, on: boolean | 'indeterminate') => {
  categoryIds.value = on === true ? [...new Set([...categoryIds.value, id])] : categoryIds.value.filter(item => item !== id)
}
const categoryName = (id: string): string => categories.byId(id)?.name ?? id

/* ------------------------------------------------------------------ publish / hide */

const busy = ref(false)
const toggle = async (publish: boolean) => {
  if (!supplier.value || busy.value) {
    return
  }
  busy.value = true
  try {
    await (publish ? api.suppliers.publish(supplier.value.id) : api.suppliers.hide(supplier.value.id))
    toast({ title: publish ? t('admin.suppliers.publishedToast') : t('admin.suppliers.hiddenToast'), tone: 'success' })
    await remote.refresh()
  }
  catch (raised) {
    await report(raised, { reload: remote.refresh })
  }
  finally {
    busy.value = false
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :title="supplier?.name ?? $t('admin.suppliers.title')"
      :eyebrow="$t('admin.suppliers.title')"
      :back="{ to: '/admin/suppliers', label: $t('admin.common.backToList') }"
    >
      <template
        v-if="supplier"
        #actions
      >
        <OButton
          variant="secondary"
          icon-left="settings"
          @click="openEdit"
        >
          {{ $t('admin.suppliers.edit') }}
        </OButton>
        <OButton
          v-if="supplier.publishedAt"
          variant="secondary"
          icon-left="eye"
          :loading="busy"
          @click="toggle(false)"
        >
          {{ $t('admin.suppliers.hide') }}
        </OButton>
        <OButton
          v-else
          icon-left="check"
          :loading="busy"
          @click="toggle(true)"
        >
          {{ $t('admin.suppliers.publish') }}
        </OButton>
      </template>
    </OPageHeader>

    <div
      v-if="remote.pending.value && !supplier"
      class="flex flex-col gap-3"
      aria-busy="true"
    >
      <OSkeleton
        v-for="index in 3"
        :key="index"
        shape="block"
        height="6rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>
    <OEmptyState
      v-else-if="remote.error.value?.status === 404"
      kind="nothing-found"
      :title="$t('admin.suppliers.notFound')"
    />
    <OAlert
      v-else-if="remote.error.value"
      tone="error"
      :title="$t('admin.common.errorTitle')"
    >
      {{ $t('admin.common.listError') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="remote.refresh()"
        >
          {{ $t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="supplier"
      class="flex min-w-0 flex-col gap-5"
    >
      <div class="flex flex-wrap gap-2">
        <OBadge
          v-if="supplier.isDemo"
          icon="spark"
        >
          {{ $t('admin.common.demo') }}
        </OBadge>
        <OBadge :tone="supplier.publishedAt ? 'success' : 'neutral'">
          {{ supplier.publishedAt ? $t('admin.suppliers.published') : $t('admin.suppliers.hidden') }}
        </OBadge>
        <OBadge :tone="supplier.verificationStatus === 'VERIFIED' ? 'success' : 'neutral'">
          {{ $t(`admin.suppliers.verification.${supplier.verificationStatus}`) }}
        </OBadge>
      </div>
      <OCard
        as="section"
        aria-labelledby="supplier-info"
      >
        <h2
          id="supplier-info"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('admin.suppliers.info') }}
        </h2>
        <ODescriptionList
          :items="[
            { term: $t('admin.suppliers.fields.name'), value: supplier.name },
            { term: $t('admin.suppliers.fields.legalName'), value: supplier.legalName },
            { term: $t('admin.suppliers.fields.bin'), value: supplier.bin },
            { term: $t('admin.suppliers.fields.descriptionRu'), value: supplier.description?.ru },
            { term: $t('admin.suppliers.fields.descriptionKk'), value: supplier.description?.kk },
            { term: $t('admin.suppliers.fields.address'), value: supplier.address ? [supplier.address.street, supplier.address.building, supplier.address.unit].filter(Boolean).join(', ') : null },
            { term: $t('admin.suppliers.fields.categories'), value: supplier.categoryIds.length ? supplier.categoryIds.map(categoryName).join(', ') : null },
            { term: $t('admin.suppliers.columns.updated'), value: formatDateTime(supplier.updatedAt) },
          ]"
        />
        <div class="flex min-w-0 flex-col gap-1">
          <h3 class="text-xs font-semibold text-muted">
            {{ $t('admin.suppliers.fields.contacts') }}
          </h3>
          <p
            v-if="supplier.contacts.length === 0"
            class="text-sm text-muted"
          >
            {{ $t('admin.suppliers.noContacts') }}
          </p>
          <ul
            v-else
            class="flex flex-col gap-1 text-sm"
          >
            <li
              v-for="(contact, index) in supplier.contacts"
              :key="index"
              class="wrap-break-word"
            >
              {{ $t(`admin.suppliers.contactKinds.${contact.kind}`) }}: {{ contact.value }}
              <span v-if="contact.label"> ({{ contact.label }})</span>
            </li>
          </ul>
        </div>
        <div>
          <OButton
            variant="tonal"
            icon-left="package"
            :to="`/admin/offers?supplierId=${supplier.id}`"
          >
            {{ $t('admin.suppliers.offers') }}
          </OButton>
        </div>
      </OCard>
    </div>

    <ODialog
      v-model:open="editOpen"
      size="lg"
      :title="$t('admin.suppliers.edit')"
      :description="$t('admin.suppliers.editDescription')"
    >
      <OForm
        id="supplier-edit-form"
        :form="form"
        class="gap-4"
      >
        <OFormInput
          name="name"
          :label="$t('admin.suppliers.fields.name')"
          required
        />
        <OFormInput
          name="legalName"
          :label="$t('admin.suppliers.fields.legalName')"
        />
        <OFormInput
          name="bin"
          inputmode="numeric"
          :label="$t('admin.suppliers.fields.bin')"
          :hint="$t('admin.suppliers.binHint')"
        />
        <OFormTextarea
          name="descriptionRu"
          :rows="3"
          :label="$t('admin.suppliers.fields.descriptionRu')"
        />
        <OFormTextarea
          name="descriptionKk"
          :rows="3"
          :label="$t('admin.suppliers.fields.descriptionKk')"
        />
        <fieldset class="flex min-w-0 flex-col gap-3">
          <legend class="mb-1 text-sm font-semibold text-ink">
            {{ $t('admin.suppliers.fields.address') }}
          </legend>
          <OFormInput
            name="street"
            :label="$t('admin.suppliers.fields.street')"
          />
          <div class="grid grid-cols-2 gap-3">
            <OFormInput
              name="building"
              :label="$t('admin.suppliers.fields.building')"
            />
            <OFormInput
              name="unit"
              :label="$t('admin.suppliers.fields.unit')"
            />
          </div>
        </fieldset>
        <fieldset class="flex min-w-0 flex-col gap-3">
          <legend class="mb-1 text-sm font-semibold text-ink">
            {{ $t('admin.suppliers.fields.contacts') }}
          </legend>
          <div
            v-for="(contact, index) in contacts"
            :key="index"
            class="grid min-w-0 grid-cols-1 items-end gap-2 sm:grid-cols-[10rem_1fr_auto]"
          >
            <OSelect
              :model-value="contact.kind"
              :label="$t('admin.suppliers.contactKind')"
              :options="contactOptions"
              @update:model-value="contact.kind = ($event ?? 'PHONE') as ContactKind"
            />
            <OInput
              v-model="contact.value"
              :label="$t('admin.suppliers.contactValue')"
            />
            <OButton
              variant="ghost"
              icon="trash"
              :label="$t('admin.suppliers.removeContact')"
              @click="removeContact(index)"
            />
          </div>
          <div>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="plus"
              @click="addContact"
            >
              {{ $t('admin.suppliers.addContact') }}
            </OButton>
          </div>
        </fieldset>
        <fieldset class="flex min-w-0 flex-col gap-2">
          <legend class="mb-1 text-sm font-semibold text-ink">
            {{ $t('admin.suppliers.fields.categories') }}
          </legend>
          <OCheckbox
            v-for="category in categories.categories.value"
            :key="category.id"
            :label="category.name"
            :model-value="categoryIds.includes(category.id)"
            @update:model-value="toggleCategory(category.id, $event)"
          />
        </fieldset>
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="editOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="supplier-edit-form"
        >
          {{ $t('admin.common.save') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
