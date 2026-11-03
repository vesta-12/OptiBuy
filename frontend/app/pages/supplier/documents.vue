<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoCategories } from '~/mocks/catalog'
import { useDemoSession } from '~/mocks/session'
import {
  DOCUMENT_TYPES,
  SUPPLIER_DEMO_TODAY,
  categoryName,
  demoDocuments,
  demoOffers,
  demoSupplierProfile,
  documentRequirements,
  isDocumentExpired,
  useDemoRetry,
  type DocumentTypeCode,
  type SupplierDocument,
} from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import type { DocumentView } from '~/utils/catalog-view'
import { formatConstraintDate } from '~/utils/catalog-view'

/**
 * Документы поставщика (S-04, D-08, D-11, F-SUP-08, F-SUP-09, F-FIL-01): что требуется по категориям,
 * что уже загружено и в каком статусе. Загрузка даёт «Предоставлено», а «Проверено» ставит только
 * оператор после ручной проверки по реестру. Частные договоры с кафе сюда не загружаются.
 * Макет: файлы никуда не отправляются.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.documents.title') })

const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()
const canEdit = computed(() => can('DOCUMENTS_MANAGE'))

const documents = ref<SupplierDocument[]>(viewState.value === 'empty' ? [] : demoDocuments())
const offers = demoOffers().filter(offer => offer.status !== 'ARCHIVED')

/* ------------------------------------------------------------------ requirements checklist (F-SUP-09) */

const categoryIds = computed(() => {
  const used = new Set([...demoSupplierProfile.categoryIds, ...offers.map(offer => offer.categoryId).filter((id): id is string => id !== null)])
  return demoCategories.filter(category => used.has(category.id)).map(category => category.id)
})
const requirements = computed(() => documentRequirements(documents.value, categoryIds.value))
const missingCount = computed(() => requirements.value.filter(item => item.satisfiedBy.length === 0).length)
const checklist = computed(() => categoryIds.value.map(id => ({
  id,
  name: categoryName(id) ?? id,
  items: requirements.value.filter(item => item.categoryId === id).map(item => ({
    ...item,
    provided: item.satisfiedBy.map(docId => documents.value.find(doc => doc.id === docId)?.title ?? '').filter(Boolean),
  })),
})))

/* ------------------------------------------------------------------ list */

const typeFilter = ref('all')
const showArchived = ref(false)
const typeOptions = computed(() => [
  { value: 'all', label: t('supplierCabinet.documents.allTypes') },
  ...DOCUMENT_TYPES.map(type => ({ value: type, label: t(`supplierCabinet.docTypes.${type}`) })),
])
const visibleDocuments = computed(() => documents.value.filter(doc =>
  (showArchived.value || !doc.archived) && (typeFilter.value === 'all' || doc.type === typeFilter.value)))
const archivedCount = computed(() => documents.value.filter(doc => doc.archived).length)

const dateTime = (date: string) => `${date}T12:00:00`
const toView = (doc: SupplierDocument): DocumentView => ({
  id: doc.id,
  title: doc.title,
  fileType: doc.fileType,
  related: [
    ...doc.categoryIds.map(id => categoryName(id) ?? id),
    ...(doc.offerIds.length > 0 ? [t('supplierCabinet.documents.offersCount', { count: doc.offerIds.length })] : []),
  ],
  issuedAt: doc.issuedAt ? dateTime(doc.issuedAt) : undefined,
  validUntil: doc.validUntil ? dateTime(doc.validUntil) : null,
  status: doc.verification.status === 'VERIFIED' ? 'verified' : 'provided',
  source: doc.verification.status === 'VERIFIED'
    ? t('supplierCabinet.documents.verifiedSource', { registry: doc.verification.registry ?? '' })
    : t('supplierCabinet.documents.providedSource'),
  updatedAt: doc.verification.checkedAt ?? doc.createdAt,
  visibility: doc.visibility === 'PUBLIC' ? 'public' : 'restricted',
  available: true,
})

const openFile = () => {
  toast({ title: t('supplierCabinet.documents.openTitle'), description: t('supplierCabinet.documents.openBody'), tone: 'info' })
}

/* ------------------------------------------------------------------ add / edit */

type PickedFile = { name: string, size: number }

const dialogOpen = ref(false)
const editingId = ref<string | null>(null)
const editing = computed(() => documents.value.find(doc => doc.id === editingId.value) ?? null)

const schema = z.object({
  file: z.array(z.object({ name: z.string(), size: z.number() })),
  title: z.string().trim().min(1, t('supplierCabinet.documents.errors.title')).max(120, t('supplierCabinet.documents.errors.titleMax')),
  type: z.string().min(1, t('supplierCabinet.documents.errors.type')),
  categoryIds: z.array(z.string()).min(1, t('supplierCabinet.documents.errors.categories')),
  offerIds: z.array(z.string()),
  issuedAt: z.string(),
  validUntil: z.string(),
  visibility: z.enum(['PUBLIC', 'ON_REQUEST']),
}).superRefine((value, ctx) => {
  if (!editingId.value && value.file.length === 0) {
    ctx.addIssue({ code: 'custom', path: ['file'], message: t('supplierCabinet.documents.errors.file') })
  }
  if (value.issuedAt !== '' && value.issuedAt > SUPPLIER_DEMO_TODAY) {
    ctx.addIssue({ code: 'custom', path: ['issuedAt'], message: t('supplierCabinet.documents.errors.issuedFuture') })
  }
  if (value.issuedAt !== '' && value.validUntil !== '' && value.validUntil < value.issuedAt) {
    ctx.addIssue({ code: 'custom', path: ['validUntil'], message: t('supplierCabinet.documents.errors.validBeforeIssued') })
  }
})
type DocumentFormValues = z.input<typeof schema>

const blank: DocumentFormValues = { file: [], title: '', type: '', categoryIds: [], offerIds: [], issuedAt: '', validUntil: '', visibility: 'PUBLIC' }

const fileTypeOf = (name: string): SupplierDocument['fileType'] => {
  const ext = name.split('.').pop()?.toLowerCase()
  return ext === 'png' ? 'png' : ext === 'jpg' || ext === 'jpeg' ? 'jpg' : 'pdf'
}

let createdCount = 0
const form = useForm({
  defaultValues: blank,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const existing = editing.value
    const metadata = {
      title: value.title.trim(),
      type: value.type as DocumentTypeCode,
      categoryIds: value.categoryIds,
      offerIds: value.offerIds,
      issuedAt: value.issuedAt || null,
      validUntil: value.validUntil || null,
      visibility: value.visibility,
    }
    if (existing) {
      // Changing the metadata of a checked document resets the check (docs/api/06-supplier.md → «Документы»).
      documents.value = documents.value.map(doc => (doc.id === existing.id
        ? { ...doc, ...metadata, version: doc.version + 1, verification: { status: 'NOT_CHECKED', registry: null, checkedAt: null, reason: null } }
        : doc))
    }
    else {
      createdCount += 1
      const file = value.file[0]!
      documents.value = [{
        id: `doc-new-${createdCount}`,
        ...metadata,
        fileName: file.name,
        fileType: fileTypeOf(file.name),
        verification: { status: 'NOT_CHECKED', registry: null, checkedAt: null, reason: null },
        archived: false,
        createdAt: `${SUPPLIER_DEMO_TODAY}T09:00:00Z`,
        version: 1,
      }, ...documents.value]
    }
    dialogOpen.value = false
    toast({
      title: t(existing ? 'supplierCabinet.documents.saved.updated' : 'supplierCabinet.documents.saved.created'),
      description: t('supplierCabinet.common.mockNote'),
      tone: 'success',
    })
  },
})

const selectedCategories = useSelector(form.store, state => state.values.categoryIds.join(','))
const offerChoices = computed(() => {
  const chosen = selectedCategories.value.split(',').filter(Boolean)
  return offers.filter(offer => offer.categoryId !== null && chosen.includes(offer.categoryId))
})

const openEditor = (doc: SupplierDocument | null, preset?: { type: DocumentTypeCode, categoryId: string }) => {
  editingId.value = doc?.id ?? null
  form.reset(doc
    ? { file: [], title: doc.title, type: doc.type, categoryIds: [...doc.categoryIds], offerIds: [...doc.offerIds], issuedAt: doc.issuedAt ?? '', validUntil: doc.validUntil ?? '', visibility: doc.visibility }
    : { ...blank, type: preset?.type ?? '', categoryIds: preset ? [preset.categoryId] : [], title: preset ? t(`supplierCabinet.docTypes.${preset.type}`) : '' })
  dialogOpen.value = true
}

const typeSelectOptions = computed(() => DOCUMENT_TYPES.map(type => ({ value: type, label: t(`supplierCabinet.docTypes.${type}`) })))
const visibilityOptions = computed(() => (['PUBLIC', 'ON_REQUEST'] as const).map(value => ({
  value,
  label: t(`supplierCabinet.documents.visibility.${value}`),
  description: t(`supplierCabinet.documents.visibility.${value}Hint`),
})))

const toggleIn = (current: unknown, id: string): string[] => {
  const list = Array.isArray(current) ? (current as string[]) : []
  return list.includes(id) ? list.filter(item => item !== id) : [...list, id]
}
const sizeLabel = (size: number) => (size >= 1_000_000
  ? t('supplierCabinet.verification.sizeMb', { size: (size / 1_000_000).toFixed(1).replace('.', ',') })
  : t('supplierCabinet.verification.sizeKb', { size: Math.max(1, Math.round(size / 1000)) }))

/* ------------------------------------------------------------------ archive */

const archiveId = ref<string | null>(null)
const archiveOpen = computed({
  get: () => archiveId.value !== null,
  set: (value: boolean) => {
    if (!value) {
      archiveId.value = null
    }
  },
})
const archiveDoc = computed(() => documents.value.find(doc => doc.id === archiveId.value) ?? null)
const archive = () => {
  documents.value = documents.value.map(doc => (doc.id === archiveId.value ? { ...doc, archived: true } : doc))
  archiveId.value = null
  toast({ title: t('supplierCabinet.documents.archive.toast'), description: t('supplierCabinet.common.mockNote'), tone: 'success' })
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.documents.title')"
      :description="$t('supplierCabinet.documents.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    >
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          icon-left="plus"
          class="max-md:hidden"
          @click="openEditor(null)"
        >
          {{ $t('supplierCabinet.documents.add') }}
        </OButton>
      </template>
    </OPageHeader>

    <div
      v-if="viewState === 'loading'"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="8rem"
      />
      <OSkeleton
        shape="block"
        height="10rem"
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
      class="flex min-w-0 flex-col gap-8"
    >
      <OAlert
        tone="info"
        icon="lock"
        :title="$t('supplierCabinet.documents.private.title')"
      >
        {{ $t('supplierCabinet.documents.private.body') }}
      </OAlert>

      <!-- требования по категориям -->
      <section aria-labelledby="doc-requirements">
        <div class="mb-3 flex flex-wrap items-baseline justify-between gap-2">
          <h2
            id="doc-requirements"
            class="font-display text-base font-semibold text-ink"
          >
            {{ $t('supplierCabinet.documents.requirements.title') }}
          </h2>
          <p
            class="text-sm font-semibold"
            :class="missingCount > 0 ? 'text-warn' : 'text-success'"
            role="status"
          >
            {{ missingCount > 0 ? $t('supplierCabinet.documents.requirements.missing', { count: missingCount, total: requirements.length }) : $t('supplierCabinet.documents.requirements.allOk') }}
          </p>
        </div>
        <p class="mb-3 text-sm text-muted">
          {{ $t('supplierCabinet.documents.requirements.description') }}
        </p>
        <ul class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
          <li
            v-for="category in checklist"
            :key="category.id"
            class="min-w-0"
          >
            <OCard
              as="article"
              class="h-full"
            >
              <h3 class="text-sm font-semibold text-ink">
                {{ category.name }}
              </h3>
              <p
                v-if="category.items.length === 0"
                class="text-sm text-muted"
              >
                {{ $t('supplierCabinet.documents.requirements.none') }}
              </p>
              <ul
                v-else
                class="flex flex-col gap-3"
              >
                <li
                  v-for="item in category.items"
                  :key="item.type"
                  class="flex min-w-0 items-start gap-2 text-sm"
                >
                  <OIcon
                    :name="item.satisfiedBy.length > 0 ? 'checkcircle' : 'alert'"
                    :size="18"
                    :class="item.satisfiedBy.length > 0 ? 'mt-0.5 shrink-0 text-success' : 'mt-0.5 shrink-0 text-warn'"
                  />
                  <div class="min-w-0 flex-1">
                    <p class="font-medium text-ink">
                      {{ $t(`supplierCabinet.docTypes.${item.type}`) }}
                      <span class="sr-only">: {{ item.satisfiedBy.length > 0 ? $t('supplierCabinet.documents.requirements.provided') : $t('supplierCabinet.documents.requirements.absent') }}</span>
                    </p>
                    <p
                      v-if="item.satisfiedBy.length > 0"
                      class="text-xs wrap-break-word text-muted"
                    >
                      {{ item.provided.join('; ') }}
                    </p>
                    <p
                      v-else
                      class="text-xs text-warn"
                    >
                      {{ $t('supplierCabinet.documents.requirements.absent') }}
                    </p>
                  </div>
                  <OButton
                    v-if="item.satisfiedBy.length === 0 && canEdit"
                    variant="tonal"
                    size="sm"
                    icon-left="plus"
                    :aria-label="$t('supplierCabinet.documents.requirements.addFor', { type: $t(`supplierCabinet.docTypes.${item.type}`), category: category.name })"
                    @click="openEditor(null, { type: item.type, categoryId: category.id })"
                  >
                    {{ $t('supplierCabinet.documents.requirements.add') }}
                  </OButton>
                </li>
              </ul>
            </OCard>
          </li>
        </ul>
      </section>

      <!-- документы -->
      <section aria-labelledby="doc-list">
        <h2
          id="doc-list"
          class="mb-3 font-display text-base font-semibold text-ink"
        >
          {{ $t('supplierCabinet.documents.list.title') }}
        </h2>

        <OEmptyState
          v-if="documents.length === 0"
          kind="no-data"
          icon="file"
          :title="$t('supplierCabinet.documents.empty.title')"
          :description="$t('supplierCabinet.documents.empty.description')"
        >
          <template
            v-if="canEdit"
            #actions
          >
            <OButton
              icon-left="plus"
              @click="openEditor(null)"
            >
              {{ $t('supplierCabinet.documents.add') }}
            </OButton>
          </template>
        </OEmptyState>

        <template v-else>
          <div class="mb-4 flex flex-wrap items-end gap-3">
            <div class="min-w-48 flex-1 @3xl:max-w-72">
              <OSelect
                v-model="typeFilter"
                :options="typeOptions"
                :label="$t('supplierCabinet.documents.list.typeFilter')"
              />
            </div>
            <OChip
              v-if="archivedCount > 0"
              v-model:pressed="showArchived"
              icon="folder"
              :count="archivedCount"
            >
              {{ $t('supplierCabinet.documents.list.showArchived') }}
            </OChip>
            <OChip
              v-if="typeFilter !== 'all'"
              removable
              :remove-label="$t('supplierCabinet.documents.list.removeType')"
              @remove="typeFilter = 'all'"
            >
              {{ $t(`supplierCabinet.docTypes.${typeFilter}`) }}
            </OChip>
          </div>

          <OEmptyState
            v-if="visibleDocuments.length === 0"
            kind="nothing-found"
            :description="$t('supplierCabinet.documents.list.nothing')"
          />
          <ul
            v-else
            class="grid grid-cols-1 gap-4 @3xl:grid-cols-2"
          >
            <li
              v-for="doc in visibleDocuments"
              :key="doc.id"
              class="flex min-w-0 flex-col gap-2"
              :class="doc.archived && 'opacity-70'"
            >
              <ODocumentItem
                :document="toView(doc)"
                @open="openFile"
              />
              <div class="flex flex-wrap items-center gap-1.5">
                <OBadge size="sm">
                  {{ $t(`supplierCabinet.docTypes.${doc.type}`) }}
                </OBadge>
                <OBadge
                  v-if="doc.verification.status === 'NOT_CHECKED'"
                  size="sm"
                  tone="neutral"
                  icon="question"
                >
                  {{ $t('supplierCabinet.documents.verification.NOT_CHECKED') }}
                </OBadge>
                <OBadge
                  v-if="isDocumentExpired(doc)"
                  size="sm"
                  tone="warn"
                  icon="clock"
                >
                  {{ $t('supplierCabinet.documents.expired', { date: formatConstraintDate(doc.validUntil ?? '') }) }}
                </OBadge>
                <OBadge
                  v-if="doc.archived"
                  size="sm"
                  tone="neutral"
                  icon="folder"
                >
                  {{ $t('supplierCabinet.documents.archived') }}
                </OBadge>
              </div>
              <OAlert
                v-if="doc.verification.status === 'REJECTED'"
                tone="error"
                :title="$t('supplierCabinet.documents.verification.REJECTED')"
              >
                {{ doc.verification.reason }}
              </OAlert>
              <div
                v-if="canEdit && !doc.archived"
                class="flex flex-wrap gap-2"
              >
                <OButton
                  variant="secondary"
                  size="sm"
                  icon-left="settings"
                  :aria-label="$t('supplierCabinet.documents.editFor', { title: doc.title })"
                  @click="openEditor(doc)"
                >
                  {{ $t('supplierCabinet.documents.edit') }}
                </OButton>
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-left="folder"
                  :aria-label="$t('supplierCabinet.documents.archive.for', { title: doc.title })"
                  @click="archiveId = doc.id"
                >
                  {{ $t('supplierCabinet.documents.archive.action') }}
                </OButton>
              </div>
            </li>
          </ul>
        </template>
      </section>
    </div>

    <!-- добавить / изменить -->
    <ODialog
      v-model:open="dialogOpen"
      size="lg"
      :title="editing ? $t('supplierCabinet.documents.form.titleEdit') : $t('supplierCabinet.documents.form.titleNew')"
      :description="$t('supplierCabinet.documents.form.description')"
    >
      <OAlert
        v-if="editing"
        :tone="editing.verification.status === 'NOT_CHECKED' ? 'info' : 'warn'"
        class="mb-4"
      >
        {{ editing.verification.status === 'NOT_CHECKED' ? $t('supplierCabinet.documents.form.editNote') : $t('supplierCabinet.documents.form.resetWarning') }}
      </OAlert>
      <OForm
        id="document-form"
        :form="form"
      >
        <OFormField
          v-if="!editing"
          v-slot="field"
          name="file"
          :label="$t('supplierCabinet.documents.form.file')"
          required
          fieldset
        >
          <div class="flex flex-col gap-3">
            <OFileUpload
              v-if="!Array.isArray(field.value) || field.value.length === 0"
              accept=".pdf,.jpg,.jpeg,.png"
              :max-size-mb="10"
              :label="$t('supplierCabinet.documents.form.uploadLabel')"
              :hint="$t('supplierCabinet.documents.form.uploadHint')"
              @select="field.setValue(($event as File[]).map(file => ({ name: file.name, size: file.size }))); field.onBlur()"
            />
            <div
              v-else
              class="flex min-w-0 items-center gap-3 rounded-field border border-line bg-canvas px-3 py-2"
            >
              <OIcon
                name="file"
                tone="mint"
                :size="16"
              />
              <span class="min-w-0 flex-1 text-sm break-all text-ink">
                {{ (field.value as PickedFile[])[0]?.name }}
                <span class="block text-xs text-muted">{{ sizeLabel((field.value as PickedFile[])[0]?.size ?? 0) }}</span>
              </span>
              <OButton
                icon="x"
                variant="ghost"
                size="sm"
                :label="$t('supplierCabinet.documents.form.removeFile')"
                @click="field.setValue([])"
              />
            </div>
          </div>
        </OFormField>
        <p
          v-else
          class="text-xs text-muted"
        >
          {{ $t('supplierCabinet.documents.form.fileLocked', { name: editing.fileName }) }}
        </p>

        <OFormInput
          name="title"
          :label="$t('supplierCabinet.documents.form.docTitle')"
          required
        />
        <OFormSelect
          name="type"
          :label="$t('supplierCabinet.documents.form.type')"
          :options="typeSelectOptions"
          required
        />
        <OFormField
          v-slot="field"
          name="categoryIds"
          :label="$t('supplierCabinet.documents.form.categories')"
          :hint="$t('supplierCabinet.documents.form.categoriesHint')"
          required
          fieldset
        >
          <div class="flex flex-wrap gap-2">
            <OChip
              v-for="category in demoCategories"
              :key="category.id"
              :icon="category.icon"
              :pressed="Array.isArray(field.value) && field.value.includes(category.id)"
              @update:pressed="field.setValue(toggleIn(field.value, category.id)); field.onBlur()"
            >
              {{ category.name }}
            </OChip>
          </div>
        </OFormField>
        <OFormField
          v-if="offerChoices.length > 0"
          v-slot="field"
          name="offerIds"
          :label="$t('supplierCabinet.documents.form.offers')"
          :hint="$t('supplierCabinet.documents.form.offersHint')"
          fieldset
        >
          <div class="flex flex-wrap gap-2">
            <OChip
              v-for="offer in offerChoices"
              :key="offer.id"
              :pressed="Array.isArray(field.value) && field.value.includes(offer.id)"
              @update:pressed="field.setValue(toggleIn(field.value, offer.id))"
            >
              {{ offer.title }}
            </OChip>
          </div>
        </OFormField>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <OFormInput
            name="issuedAt"
            type="date"
            :max="SUPPLIER_DEMO_TODAY"
            :label="$t('supplierCabinet.documents.form.issuedAt')"
          />
          <OFormInput
            name="validUntil"
            type="date"
            :label="$t('supplierCabinet.documents.form.validUntil')"
            :hint="$t('supplierCabinet.documents.form.validUntilHint')"
          />
        </div>
        <OFormRadioGroup
          name="visibility"
          :label="$t('supplierCabinet.documents.form.visibility')"
          :options="visibilityOptions"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="dialogOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="document-form"
        >
          {{ $t('supplierCabinet.documents.form.save') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="archiveOpen"
      :title="$t('supplierCabinet.documents.archive.title')"
      :description="$t('supplierCabinet.documents.archive.description', { title: archiveDoc?.title ?? '' })"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="archiveId = null"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="archive"
        >
          {{ $t('supplierCabinet.documents.archive.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="canEdit && viewState === 'ready'">
      <OButton
        block
        icon-left="plus"
        @click="openEditor(null)"
      >
        {{ $t('supplierCabinet.documents.add') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
