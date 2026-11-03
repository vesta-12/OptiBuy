<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { formatStamp, importStatusMeta, useAdminData, type AdminImport, type ImportStatus } from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { SelectOption } from '~/utils/forms'

/**
 * /admin/imports (F-OPS-05, O-01, D-20) — public price lists imported on behalf of suppliers the
 * operator created (managed: false). Row review and publishing reuse the supplier-cabinet flow
 * (F-SUP-06) later; here only the list and the upload dialog exist.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.imports.title') })

const state = useDemoViewState()
const { imports, suppliers, addImport } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const ALL = 'all'
const STATUSES: ImportStatus[] = ['UPLOADED', 'PARSING', 'NEEDS_MAPPING', 'READY_FOR_REVIEW', 'PUBLISHING', 'PUBLISHED', 'FAILED', 'CANCELLED']

const unmanaged = computed(() => suppliers.value.filter(item => !item.managed))
const supplierOptions = computed<SelectOption[]>(() => unmanaged.value.map(item => ({ value: item.id, label: item.name })))

const initialSupplier = typeof route.query.supplier === 'string' ? route.query.supplier : ALL
const supplierFilter = ref<string | null>(initialSupplier)
const statusFilter = ref<string | null>(ALL)

const filterSupplierOptions = computed<SelectOption[]>(() => [{ value: ALL, label: t('admin.imports.allSuppliers') }, ...supplierOptions.value])
const filterStatusOptions = computed<SelectOption[]>(() => [
  { value: ALL, label: t('admin.imports.allStatuses') },
  ...STATUSES.map(status => ({ value: status, label: t(`admin.enums.importStatus.${status}`) })),
])

const rows = computed<AdminImport[]>(() => {
  if (state.value === 'empty') {
    return []
  }
  return imports.value.filter(item =>
    (supplierFilter.value === ALL || item.supplierId === supplierFilter.value)
    && (statusFilter.value === ALL || item.status === statusFilter.value))
})

type FilterChip = { id: 'supplier' | 'status', label: string }
const chips = computed<FilterChip[]>(() => {
  const list: FilterChip[] = []
  if (supplierFilter.value !== ALL) {
    const name = supplierOptions.value.find(option => option.value === supplierFilter.value)?.label ?? ''
    list.push({ id: 'supplier', label: t('admin.imports.chips.supplier', { name }) })
  }
  if (statusFilter.value !== ALL) {
    list.push({ id: 'status', label: t('admin.imports.chips.status', { name: t(`admin.enums.importStatus.${statusFilter.value}`) }) })
  }
  return list
})
const clearFilter = (id: FilterChip['id']) => {
  if (id === 'supplier') {
    supplierFilter.value = ALL
  }
  else {
    statusFilter.value = ALL
  }
}
const resetFilters = () => {
  supplierFilter.value = ALL
  statusFilter.value = ALL
}

const columns = computed(() => [
  { key: 'file', label: t('admin.imports.columns.file') },
  { key: 'supplier', label: t('admin.imports.columns.supplier') },
  { key: 'status', label: t('admin.imports.columns.status') },
  { key: 'rows', label: t('admin.imports.columns.rows') },
  { key: 'created', label: t('admin.imports.columns.created'), class: 'whitespace-nowrap' },
  { key: 'actions', label: t('admin.common.actions'), align: 'end' as const },
])

/** Row counters that are really known; an import that was not parsed yet has none. */
const statLines = (item: AdminImport): string[] => {
  if (item.status === 'FAILED') {
    return []
  }
  if (item.status === 'UPLOADED' || item.status === 'PARSING') {
    return [t('admin.imports.stats.parsing')]
  }
  if (item.status === 'NEEDS_MAPPING') {
    return [t('admin.imports.stats.needsMapping', { count: item.stats.total })]
  }
  const { valid, warnings, errors, excluded, published } = item.stats
  const lines = [
    t('admin.imports.stats.total', { count: item.stats.total }),
    t('admin.imports.stats.valid', { count: valid }),
    t('admin.imports.stats.warnings', { count: warnings }),
    t('admin.imports.stats.errors', { count: errors }),
  ]
  if (excluded > 0) {
    lines.push(t('admin.imports.stats.excluded', { count: excluded }))
  }
  if (item.status === 'PUBLISHED') {
    lines.push(t('admin.imports.stats.published', { count: published }))
  }
  return lines
}

const canReview = (item: AdminImport) => ['NEEDS_MAPPING', 'READY_FOR_REVIEW', 'PUBLISHED'].includes(item.status)

const openReview = (item: AdminImport) => {
  toast({ title: t('admin.imports.reviewToast'), description: t('admin.imports.reviewToastText', { file: item.fileName }), tone: 'info' })
}

/* -------------------------------------------------------------- new import dialog */

const dialogOpen = ref(false)
const FORM_ID = 'admin-import-form'

const schema = z.object({
  supplierId: z.string().nullable().refine(value => Boolean(value), t('admin.imports.form.supplierRequired')),
  file: z.custom<File | null>(value => value instanceof File, t('admin.imports.form.fileRequired')),
})

const form = useForm({
  defaultValues: { supplierId: null as string | null, file: null as File | null },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (!value.supplierId || !value.file) {
      return
    }
    addImport(value.supplierId, value.file.name)
    toast({ title: t('admin.common.mockNotSent'), description: t('admin.imports.form.done'), tone: 'info' })
    dialogOpen.value = false
  },
})

const openDialog = () => {
  form.reset()
  dialogOpen.value = true
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.imports.eyebrow')"
      :title="t('admin.imports.title')"
      :description="t('admin.imports.description')"
    >
      <template #actions>
        <div class="hidden @3xl:block">
          <OButton
            icon-left="upload"
            @click="openDialog"
          >
            {{ t('admin.imports.new') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <OMobileAction>
      <OButton
        block
        icon-left="upload"
        @click="openDialog"
      >
        {{ t('admin.imports.new') }}
      </OButton>
    </OMobileAction>

    <div class="flex flex-col gap-4">
      <OAlert
        tone="info"
        icon="info"
      >
        {{ t('admin.imports.scopeNote') }}
      </OAlert>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.imports.errorText') }}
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
        <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
          <OSelect
            v-model="supplierFilter"
            :label="t('admin.imports.supplierFilter')"
            :options="filterSupplierOptions"
          />
          <OSelect
            v-model="statusFilter"
            :label="t('admin.imports.statusFilter')"
            :options="filterStatusOptions"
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
            :row-key="(row: AdminImport) => row.id"
            :caption="t('admin.imports.caption')"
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
          :title="chips.length ? t('admin.imports.noMatchTitle') : t('admin.imports.emptyTitle')"
          :description="chips.length ? t('admin.imports.noMatchText') : t('admin.imports.emptyText')"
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
              icon-left="upload"
              @click="openDialog"
            >
              {{ t('admin.imports.new') }}
            </OButton>
          </template>
        </OEmptyState>

        <template v-else>
          <OTable
            class="hidden @3xl:block"
            :columns="columns"
            :rows="rows"
            :row-key="(row: AdminImport) => row.id"
            :caption="t('admin.imports.caption')"
          >
            <template #cell-file="{ row }">
              <span class="font-medium wrap-break-word">{{ row.fileName }}</span>
            </template>
            <template #cell-supplier="{ row }">
              <NuxtLink
                :to="`/admin/suppliers?id=${row.supplierId}`"
                class="font-medium text-action hover:underline"
              >
                {{ row.supplierName }}
              </NuxtLink>
            </template>
            <template #cell-status="{ row }">
              <OBadge
                :tone="importStatusMeta[row.status].tone"
                :icon="importStatusMeta[row.status].icon"
              >
                {{ t(`admin.enums.importStatus.${row.status}`) }}
              </OBadge>
              <p
                v-if="row.failure"
                class="mt-1 max-w-xs text-xs text-error"
              >
                {{ row.failure.message }}
              </p>
            </template>
            <template #cell-rows="{ row }">
              <ul class="flex max-w-sm flex-wrap gap-x-3 gap-y-0.5 text-xs text-muted">
                <li
                  v-for="line in statLines(row)"
                  :key="line"
                >
                  {{ line }}
                </li>
              </ul>
            </template>
            <template #cell-created="{ row }">
              <span class="block tabular-nums">{{ formatStamp(row.createdAt) }}</span>
              <span class="block text-xs text-muted">{{ row.createdBy }}</span>
            </template>
            <template #cell-actions="{ row }">
              <OButton
                v-if="canReview(row)"
                variant="ghost"
                size="sm"
                icon-right="arrow"
                @click="openReview(row)"
              >
                {{ t('admin.imports.openReview') }}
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
                <h2 class="min-w-0 text-sm font-semibold wrap-break-word text-ink">
                  {{ item.fileName }}
                </h2>
                <OBadge
                  :tone="importStatusMeta[item.status].tone"
                  :icon="importStatusMeta[item.status].icon"
                >
                  {{ t(`admin.enums.importStatus.${item.status}`) }}
                </OBadge>
              </template>
              <p class="text-sm text-ink">
                {{ item.supplierName }}
              </p>
              <p
                v-if="item.failure"
                class="text-xs text-error"
              >
                {{ item.failure.message }}
              </p>
              <ul class="flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-muted">
                <li
                  v-for="line in statLines(item)"
                  :key="line"
                >
                  {{ line }}
                </li>
              </ul>
              <p class="text-xs text-muted">
                {{ t('admin.common.byWhen', { name: item.createdBy, date: formatStamp(item.createdAt) }) }}
              </p>
              <template
                v-if="canReview(item)"
                #footer
              >
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-right="arrow"
                  @click="openReview(item)"
                >
                  {{ t('admin.imports.openReview') }}
                </OButton>
              </template>
            </OCard>
          </ul>
          <p class="text-xs text-muted">
            {{ t('admin.imports.reviewNote') }}
          </p>
        </template>
      </template>
    </div>

    <ODialog
      v-model:open="dialogOpen"
      :title="t('admin.imports.form.title')"
      :description="t('admin.imports.form.description')"
    >
      <OForm
        :id="FORM_ID"
        :form="form"
      >
        <OFormSelect
          name="supplierId"
          :label="t('admin.imports.form.supplier')"
          :hint="unmanaged.length ? t('admin.imports.form.supplierHint') : t('admin.imports.form.noSuppliers')"
          :placeholder="t('admin.imports.form.supplierPlaceholder')"
          :options="supplierOptions"
          required
        />
        <OFormField
          v-slot="field"
          name="file"
          :label="t('admin.imports.form.file')"
          required
        >
          <div
            v-if="field.value"
            class="flex items-center gap-3 rounded-field border border-line bg-canvas px-3 py-2"
          >
            <OIcon
              name="file"
              tone="mint"
              :size="18"
            />
            <span class="min-w-0 flex-1 text-sm font-medium wrap-break-word text-ink">{{ (field.value as File).name }}</span>
            <OButton
              variant="ghost"
              size="sm"
              @click="field.setValue(null)"
            >
              {{ t('admin.imports.form.removeFile') }}
            </OButton>
          </div>
          <OFileUpload
            v-else
            accept=".xlsx,.csv"
            :max-size-mb="5"
            :label="t('admin.imports.form.dropLabel')"
            :hint="t('admin.imports.form.dropHint')"
            @select="files => field.setValue(files[0] ?? null)"
          />
        </OFormField>
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="dialogOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="FORM_ID"
          icon-left="upload"
        >
          {{ t('admin.imports.form.submit') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
