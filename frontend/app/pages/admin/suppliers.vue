<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  dayOf,
  formatDay,
  formatStamp,
  importStatusMeta,
  supplierVerificationMeta,
  useAdminData,
  type AdminSupplier,
  type SupplierVerification,
} from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { DescriptionItem } from '~/components/ui/ODescriptionList.vue'
import type { SelectOption } from '~/utils/forms'

/**
 * /admin/suppliers (F-OPS-01, O-01, D-07) — supplier profiles. «Управляет сам» profiles belong to a
 * registered supplier and are read-only here; profiles created by the operator (managed: false) can
 * be edited and must carry a source and the date of the data. `verified` means «право управления
 * подтверждено», not a quality mark. F-OPS-07 (data-quality indicator) waits for decision K-1.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.suppliers.title') })

const state = useDemoViewState()
const { suppliers, categories, imports, saveSupplier } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const ALL = 'all'
const VERIFICATIONS: SupplierVerification[] = ['UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED']
const today = dayOf(new Date().toISOString())

const categoryName = (id: string) => categories.value.find(item => item.id === id)?.name.ru ?? id

/* -------------------------------------------------------------- list and filters */

const search = ref('')
const managedFilter = ref<string | null>(ALL)
const verificationFilter = ref<string | null>(ALL)

const managedOptions = computed<SelectOption[]>(() => [
  { value: ALL, label: t('admin.suppliers.managedFilter.all') },
  { value: 'managed', label: t('admin.suppliers.managedFilter.managed') },
  { value: 'unmanaged', label: t('admin.suppliers.managedFilter.unmanaged') },
])
const verificationOptions = computed<SelectOption[]>(() => [
  { value: ALL, label: t('admin.suppliers.allVerifications') },
  ...VERIFICATIONS.map(status => ({ value: status, label: t(`admin.enums.supplierVerification.${status}`) })),
])

const rows = computed<AdminSupplier[]>(() => {
  if (state.value === 'empty') {
    return []
  }
  const query = search.value.trim().toLowerCase()
  return suppliers.value.filter(item =>
    (!query || item.name.toLowerCase().includes(query) || (item.legalName ?? '').toLowerCase().includes(query) || (item.bin ?? '').includes(query))
    && (managedFilter.value === ALL || (managedFilter.value === 'managed' ? item.managed : !item.managed))
    && (verificationFilter.value === ALL || item.verificationStatus === verificationFilter.value))
})

type FilterChip = { id: 'search' | 'managed' | 'verification', label: string }
const chips = computed<FilterChip[]>(() => {
  const list: FilterChip[] = []
  if (search.value.trim()) {
    list.push({ id: 'search', label: t('admin.suppliers.chips.search', { text: search.value.trim() }) })
  }
  if (managedFilter.value !== ALL) {
    list.push({ id: 'managed', label: t(`admin.suppliers.managedFilter.${managedFilter.value}`) })
  }
  if (verificationFilter.value !== ALL) {
    list.push({ id: 'verification', label: t(`admin.enums.supplierVerification.${verificationFilter.value}`) })
  }
  return list
})
const clearFilter = (id: FilterChip['id']) => {
  if (id === 'search') {
    search.value = ''
  }
  else if (id === 'managed') {
    managedFilter.value = ALL
  }
  else {
    verificationFilter.value = ALL
  }
}
const resetFilters = () => {
  search.value = ''
  managedFilter.value = ALL
  verificationFilter.value = ALL
}

const columns = computed(() => [
  { key: 'name', label: t('admin.suppliers.columns.name') },
  { key: 'managed', label: t('admin.suppliers.columns.managed') },
  { key: 'verification', label: t('admin.suppliers.columns.verification') },
  { key: 'source', label: t('admin.suppliers.columns.source') },
  { key: 'offers', label: t('admin.suppliers.columns.offers'), align: 'end' as const },
  { key: 'actions', label: t('admin.common.actions'), align: 'end' as const },
])

/* -------------------------------------------------------------- detail sheet */

const selectedId = computed(() => (typeof route.query.id === 'string' ? route.query.id : null))
const selected = computed(() => suppliers.value.find(item => item.id === selectedId.value) ?? null)

const detailOpen = computed({
  get: () => selected.value !== null,
  set: (open: boolean) => {
    if (!open) {
      router.push({ query: { ...route.query, id: undefined } })
    }
  },
})
const openDetail = (id: string) => router.push({ query: { ...route.query, id } })

const supplierImports = computed(() => imports.value.filter(item => item.supplierId === selected.value?.id))

const detailItems = computed<DescriptionItem[]>(() => {
  const item = selected.value
  if (!item) {
    return []
  }
  return [
    { term: t('admin.suppliers.fields.legalName'), value: item.legalName },
    { term: t('admin.suppliers.fields.bin'), value: item.bin },
    { term: t('admin.suppliers.fields.categories'), value: item.categoryIds.map(categoryName).join(', ') },
    { term: t('admin.suppliers.fields.managed'), value: item.managed ? t('admin.suppliers.managedBadge') : t('admin.suppliers.unmanagedBadge') },
    { term: t('admin.suppliers.fields.verification'), value: t(`admin.enums.supplierVerification.${item.verificationStatus}`), hint: t('admin.suppliers.verificationNote') },
    { term: t('admin.suppliers.fields.source'), value: item.source.label, hint: item.source.url ?? t('admin.suppliers.noUrl') },
    { term: t('admin.suppliers.fields.dataDate'), value: formatDay(item.dataDate) },
    { term: t('admin.suppliers.fields.offers'), value: t('admin.suppliers.offersCount', { count: item.offersCount }) },
  ]
})

const contactLabel = (kind: string) => t(`admin.suppliers.contactKinds.${kind}`)

/* -------------------------------------------------------------- create / edit sheet */

const formOpen = ref(false)
const editingId = ref<string | null>(null)
const editing = computed(() => suppliers.value.find(item => item.id === editingId.value) ?? null)

const categoryOptions = computed(() => categories.value.map(item => ({ id: item.id, name: item.name.ru })))

const optionalEmail = (value: string) => value.trim() === '' || /^\S+@\S+\.\S+$/.test(value.trim())
const optionalUrl = (value: string) => value.trim() === '' || /^https?:\/\/\S+$/.test(value.trim())

const schema = z.object({
  name: z.string().trim().min(2, t('admin.suppliers.form.nameRequired')),
  legalName: z.string(),
  bin: z.string().refine(value => value.trim() === '' || /^\d{12}$/.test(value.trim()), t('admin.suppliers.form.binInvalid')),
  categoryIds: z.array(z.string()).min(1, t('admin.suppliers.form.categoriesRequired')),
  whatsapp: z.string(),
  phone: z.string(),
  email: z.string().refine(optionalEmail, t('admin.suppliers.form.emailInvalid')),
  website: z.string().refine(optionalUrl, t('admin.suppliers.form.urlInvalid')),
  sourceLabel: z.string().trim().min(3, t('admin.suppliers.form.sourceRequired')),
  sourceUrl: z.string().refine(optionalUrl, t('admin.suppliers.form.urlInvalid')),
  dataDate: z.string().min(1, t('admin.suppliers.form.dateRequired')).refine(value => value <= today, t('admin.suppliers.form.dateFuture')),
})

type SupplierFormValues = z.infer<typeof schema>

const emptyValues = (): SupplierFormValues => ({
  name: '', legalName: '', bin: '', categoryIds: [], whatsapp: '', phone: '', email: '', website: '', sourceLabel: '', sourceUrl: '', dataDate: '',
})

const valuesOf = (item: AdminSupplier): SupplierFormValues => {
  const contact = (kind: string) => item.contacts.find(entry => entry.kind === kind)?.value ?? ''
  return {
    name: item.name,
    legalName: item.legalName ?? '',
    bin: item.bin ?? '',
    categoryIds: [...item.categoryIds],
    whatsapp: contact('WHATSAPP'),
    phone: contact('PHONE'),
    email: contact('EMAIL'),
    website: contact('WEBSITE'),
    sourceLabel: item.source.label,
    sourceUrl: item.source.url ?? '',
    dataDate: item.dataDate,
  }
}

const FORM_ID = 'admin-supplier-form'

const form = useForm({
  defaultValues: emptyValues(),
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const saved = saveSupplier({
      name: value.name,
      legalName: value.legalName,
      bin: value.bin,
      categoryIds: value.categoryIds,
      contacts: [
        { kind: 'WHATSAPP', value: value.whatsapp },
        { kind: 'PHONE', value: value.phone },
        { kind: 'EMAIL', value: value.email },
        { kind: 'WEBSITE', value: value.website },
      ],
      sourceLabel: value.sourceLabel,
      sourceUrl: value.sourceUrl,
      dataDate: value.dataDate,
    }, editingId.value)
    toast({
      title: t('admin.common.mockNotSent'),
      description: editingId.value ? t('admin.suppliers.form.doneUpdate', { name: saved.name }) : t('admin.suppliers.form.doneCreate', { name: saved.name }),
      tone: 'info',
    })
    formOpen.value = false
  },
})

const openCreate = () => {
  editingId.value = null
  form.reset(emptyValues())
  formOpen.value = true
}

const openEdit = (item: AdminSupplier) => {
  editingId.value = item.id
  form.reset(valuesOf(item))
  if (selectedId.value) {
    router.push({ query: { ...route.query, id: undefined } })
  }
  formOpen.value = true
}

const toggleCategory = (current: unknown, id: string, pressed: boolean): string[] => {
  const list = Array.isArray(current) ? (current as string[]) : []
  return pressed ? [...list.filter(item => item !== id), id] : list.filter(item => item !== id)
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.suppliers.eyebrow')"
      :title="t('admin.suppliers.title')"
      :description="t('admin.suppliers.description')"
    >
      <template #actions>
        <div class="hidden @3xl:block">
          <OButton
            icon-left="plus"
            @click="openCreate"
          >
            {{ t('admin.suppliers.create') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <OMobileAction>
      <OButton
        block
        icon-left="plus"
        @click="openCreate"
      >
        {{ t('admin.suppliers.create') }}
      </OButton>
    </OMobileAction>

    <div class="flex flex-col gap-4">
      <OAlert
        tone="info"
        icon="info"
      >
        {{ t('admin.suppliers.rule') }}
      </OAlert>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.suppliers.errorText') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <template v-else>
        <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
          <OInput
            v-model="search"
            type="search"
            icon-left="search"
            clearable
            :label="t('admin.suppliers.searchLabel')"
            :placeholder="t('admin.suppliers.searchPlaceholder')"
          />
          <OSelect
            v-model="managedFilter"
            :label="t('admin.suppliers.managedLabel')"
            :options="managedOptions"
          />
          <OSelect
            v-model="verificationFilter"
            :label="t('admin.suppliers.verificationLabel')"
            :options="verificationOptions"
          />
        </div>
        <div
          v-if="chips.length"
          class="flex flex-wrap items-center gap-2"
          role="group"
          :aria-label="t('admin.common.activeFilters')"
        >
          <OChip
            v-for="chip in chips"
            :key="chip.id"
            removable
            :remove-label="t('admin.common.removeFilter', { name: chip.label })"
            @remove="clearFilter(chip.id)"
          >
            {{ chip.label }}
          </OChip>
          <OButton
            variant="ghost"
            size="sm"
            @click="resetFilters"
          >
            {{ t('admin.common.resetFilters') }}
          </OButton>
        </div>

        <div
          v-if="state === 'loading'"
          aria-busy="true"
        >
          <OTable
            class="hidden @3xl:block"
            loading
            :columns="columns"
            :rows="[]"
            :row-key="(row: AdminSupplier) => row.id"
            :caption="t('admin.suppliers.caption')"
          />
          <div class="flex flex-col gap-3 @3xl:hidden">
            <OSkeleton
              v-for="index in 3"
              :key="index"
              shape="block"
              height="8rem"
            />
            <p
              class="sr-only"
              role="status"
            >
              {{ $t('common.loading') }}
            </p>
          </div>
        </div>

        <OEmptyState
          v-else-if="rows.length === 0"
          :kind="chips.length ? 'nothing-found' : 'no-data'"
          :title="chips.length ? t('admin.suppliers.noMatchTitle') : t('admin.suppliers.emptyTitle')"
          :description="chips.length ? t('admin.suppliers.noMatchText') : t('admin.suppliers.emptyText')"
        >
          <template #actions>
            <OButton
              v-if="chips.length"
              variant="secondary"
              @click="resetFilters"
            >
              {{ t('admin.common.resetFilters') }}
            </OButton>
            <OButton
              v-else
              icon-left="plus"
              @click="openCreate"
            >
              {{ t('admin.suppliers.create') }}
            </OButton>
          </template>
        </OEmptyState>

        <template v-else>
          <OTable
            class="hidden @3xl:block"
            :columns="columns"
            :rows="rows"
            :row-key="(row: AdminSupplier) => row.id"
            :caption="t('admin.suppliers.caption')"
          >
            <template #cell-name="{ row }">
              <span class="block font-semibold wrap-break-word">{{ row.name }}</span>
              <span class="block text-xs text-muted">{{ row.bin ? t('admin.suppliers.binShort', { bin: row.bin }) : t('admin.suppliers.binMissing') }}</span>
            </template>
            <template #cell-managed="{ row }">
              <OBadge
                :tone="row.managed ? 'info' : 'neutral'"
                :icon="row.managed ? 'store' : 'user'"
              >
                {{ row.managed ? t('admin.suppliers.managedBadge') : t('admin.suppliers.unmanagedBadge') }}
              </OBadge>
            </template>
            <template #cell-verification="{ row }">
              <OBadge
                :tone="supplierVerificationMeta[row.verificationStatus].tone"
                :icon="supplierVerificationMeta[row.verificationStatus].icon"
              >
                {{ t(`admin.enums.supplierVerification.${row.verificationStatus}`) }}
              </OBadge>
            </template>
            <template #cell-source="{ row }">
              <span class="block max-w-xs wrap-break-word">{{ row.source.label }}</span>
              <span class="block text-xs text-muted">{{ t('admin.suppliers.dataDateShort', { date: formatDay(row.dataDate) }) }}</span>
            </template>
            <template #cell-offers="{ row }">
              <span class="tabular-nums">{{ row.offersCount }}</span>
            </template>
            <template #cell-actions="{ row }">
              <OButton
                variant="ghost"
                size="sm"
                icon-right="chevron"
                @click="openDetail(row.id)"
              >
                {{ t('admin.suppliers.open') }}
              </OButton>
            </template>
          </OTable>

          <ul class="flex flex-col gap-3 @3xl:hidden">
            <OCard
              v-for="item in rows"
              :key="item.id"
              as="li"
            >
              <template #header>
                <div class="min-w-0">
                  <h2 class="text-sm font-semibold wrap-break-word text-ink">
                    {{ item.name }}
                  </h2>
                  <p class="text-xs text-muted">
                    {{ item.bin ? t('admin.suppliers.binShort', { bin: item.bin }) : t('admin.suppliers.binMissing') }}
                  </p>
                </div>
                <OBadge
                  :tone="item.managed ? 'info' : 'neutral'"
                  :icon="item.managed ? 'store' : 'user'"
                >
                  {{ item.managed ? t('admin.suppliers.managedBadge') : t('admin.suppliers.unmanagedBadge') }}
                </OBadge>
              </template>
              <OBadge
                class="self-start"
                :tone="supplierVerificationMeta[item.verificationStatus].tone"
                :icon="supplierVerificationMeta[item.verificationStatus].icon"
              >
                {{ t(`admin.enums.supplierVerification.${item.verificationStatus}`) }}
              </OBadge>
              <p class="text-xs text-muted">
                {{ item.source.label }} · {{ t('admin.suppliers.dataDateShort', { date: formatDay(item.dataDate) }) }}
              </p>
              <p class="text-xs text-muted">
                {{ t('admin.suppliers.offersCount', { count: item.offersCount }) }}
              </p>
              <template #footer>
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-right="chevron"
                  @click="openDetail(item.id)"
                >
                  {{ t('admin.suppliers.open') }}
                </OButton>
              </template>
            </OCard>
          </ul>
        </template>
      </template>
    </div>

    <!-- profile detail -->
    <OSheet
      v-model:open="detailOpen"
      :title="selected?.name ?? ''"
      :description="selected ? (selected.managed ? t('admin.suppliers.detailManaged') : t('admin.suppliers.detailUnmanaged')) : undefined"
    >
      <div
        v-if="selected"
        class="flex flex-col gap-6 pb-4"
      >
        <ODescriptionList
          layout="stacked"
          :items="detailItems"
          :unknown-text="t('admin.suppliers.notSpecified')"
        />

        <section
          class="flex flex-col gap-2"
          aria-labelledby="sup-contacts-heading"
        >
          <h3
            id="sup-contacts-heading"
            class="text-sm font-semibold text-ink"
          >
            {{ t('admin.suppliers.contactsTitle') }}
          </h3>
          <p
            v-if="selected.contacts.length === 0"
            class="text-sm text-muted italic"
          >
            {{ t('admin.suppliers.contactsNone') }}
          </p>
          <ul
            v-else
            class="flex flex-col gap-1 text-sm"
          >
            <li
              v-for="contact in selected.contacts"
              :key="`${contact.kind}-${contact.value}`"
              class="flex gap-2"
            >
              <span class="w-24 shrink-0 text-muted">{{ contactLabel(contact.kind) }}</span>
              <span class="min-w-0 wrap-break-word text-ink">{{ contact.value }}</span>
            </li>
          </ul>
        </section>

        <section
          class="flex flex-col gap-2"
          aria-labelledby="sup-imports-heading"
        >
          <h3
            id="sup-imports-heading"
            class="text-sm font-semibold text-ink"
          >
            {{ t('admin.suppliers.importsTitle') }}
          </h3>
          <p
            v-if="selected.managed"
            class="text-sm text-muted"
          >
            {{ t('admin.suppliers.importsManaged') }}
          </p>
          <template v-else>
            <p
              v-if="supplierImports.length === 0"
              class="text-sm text-muted"
            >
              {{ t('admin.suppliers.importsNone') }}
            </p>
            <ul
              v-else
              class="flex flex-col gap-2"
            >
              <li
                v-for="item in supplierImports"
                :key="item.id"
                class="flex flex-wrap items-center justify-between gap-2 rounded-field border border-line px-3 py-2"
              >
                <span class="min-w-0">
                  <span class="block text-sm font-medium wrap-break-word text-ink">{{ item.fileName }}</span>
                  <span class="block text-xs text-muted">{{ formatStamp(item.createdAt) }}</span>
                </span>
                <OBadge
                  size="sm"
                  :tone="importStatusMeta[item.status].tone"
                  :icon="importStatusMeta[item.status].icon"
                >
                  {{ t(`admin.enums.importStatus.${item.status}`) }}
                </OBadge>
              </li>
            </ul>
            <NuxtLink
              :to="`/admin/imports?supplier=${selected.id}`"
              class="self-start text-sm font-medium text-action hover:underline"
            >
              {{ t('admin.suppliers.importsLink') }}
            </NuxtLink>
          </template>
        </section>

        <section
          class="flex flex-col gap-2"
          aria-labelledby="sup-quality-heading"
        >
          <h3
            id="sup-quality-heading"
            class="text-sm font-semibold text-ink"
          >
            {{ t('admin.suppliers.qualityTitle') }}
          </h3>
          <div>
            <OButton
              variant="secondary"
              size="sm"
              disabled
              aria-describedby="sup-quality-note"
            >
              {{ t('admin.suppliers.qualityButton') }}
            </OButton>
          </div>
          <p
            id="sup-quality-note"
            class="text-xs text-muted"
          >
            {{ t('admin.suppliers.qualityPending') }}
          </p>
        </section>
      </div>
      <template #footer>
        <OButton
          v-if="selected && !selected.managed"
          icon-left="settings"
          @click="openEdit(selected)"
        >
          {{ t('admin.suppliers.edit') }}
        </OButton>
        <p
          v-else-if="selected"
          class="text-xs text-muted sm:self-center"
        >
          {{ t('admin.suppliers.readOnly') }}
        </p>
      </template>
    </OSheet>

    <!-- create / edit -->
    <OSheet
      v-model:open="formOpen"
      :title="editing ? t('admin.suppliers.form.editTitle') : t('admin.suppliers.form.createTitle')"
      :description="t('admin.suppliers.form.description')"
    >
      <OForm
        :id="FORM_ID"
        :form="form"
        class="pb-4"
      >
        <fieldset class="flex flex-col gap-4">
          <legend class="mb-3 text-sm font-semibold text-ink">
            {{ t('admin.suppliers.form.sectionMain') }}
          </legend>
          <OFormInput
            name="name"
            :label="t('admin.suppliers.form.name')"
            required
          />
          <OFormInput
            name="legalName"
            :label="t('admin.suppliers.form.legalName')"
            :hint="t('admin.suppliers.form.optional')"
          />
          <OFormInput
            name="bin"
            :label="t('admin.suppliers.form.bin')"
            :hint="t('admin.suppliers.form.binHint')"
            inputmode="numeric"
            maxlength="12"
          />
          <OFormField
            v-slot="field"
            name="categoryIds"
            :label="t('admin.suppliers.form.categories')"
            fieldset
            required
          >
            <div class="flex flex-wrap gap-2">
              <OChip
                v-for="option in categoryOptions"
                :key="option.id"
                :pressed="Array.isArray(field.value) && field.value.includes(option.id)"
                @update:pressed="field.setValue(toggleCategory(field.value, option.id, $event))"
              >
                {{ option.name }}
              </OChip>
            </div>
          </OFormField>
        </fieldset>

        <fieldset class="flex flex-col gap-4">
          <legend class="mb-3 text-sm font-semibold text-ink">
            {{ t('admin.suppliers.form.sectionContacts') }}
          </legend>
          <p class="-mt-2 text-xs text-muted">
            {{ t('admin.suppliers.form.contactsHint') }}
          </p>
          <OFormInput
            name="whatsapp"
            :label="t('admin.suppliers.contactKinds.WHATSAPP')"
            type="tel"
            placeholder="+7 700 000 00 00"
          />
          <OFormInput
            name="phone"
            :label="t('admin.suppliers.contactKinds.PHONE')"
            type="tel"
          />
          <OFormInput
            name="email"
            :label="t('admin.suppliers.contactKinds.EMAIL')"
            type="email"
          />
          <OFormInput
            name="website"
            :label="t('admin.suppliers.contactKinds.WEBSITE')"
            placeholder="https://"
          />
        </fieldset>

        <fieldset class="flex flex-col gap-4">
          <legend class="mb-3 text-sm font-semibold text-ink">
            {{ t('admin.suppliers.form.sectionSource') }}
          </legend>
          <p class="-mt-2 text-xs text-muted">
            {{ t('admin.suppliers.form.sourceHint') }}
          </p>
          <OFormInput
            name="sourceLabel"
            :label="t('admin.suppliers.form.sourceLabel')"
            :placeholder="t('admin.suppliers.form.sourceLabelPlaceholder')"
            required
          />
          <OFormInput
            name="sourceUrl"
            :label="t('admin.suppliers.form.sourceUrl')"
            :hint="t('admin.suppliers.form.sourceUrlHint')"
            placeholder="https://"
          />
          <OFormInput
            name="dataDate"
            type="date"
            :label="t('admin.suppliers.form.dataDate')"
            :hint="t('admin.suppliers.form.dataDateHint')"
            required
          />
        </fieldset>
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="formOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="FORM_ID"
          icon-left="check"
        >
          {{ editing ? t('admin.suppliers.form.submitEdit') : t('admin.suppliers.form.submitCreate') }}
        </OButton>
      </template>
    </OSheet>
  </div>
</template>
