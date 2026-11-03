<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  adminRegistries,
  dayOf,
  documentCheckMeta,
  formatDay,
  formatStamp,
  useAdminData,
  type AdminDocument,
  type DocumentCheck,
} from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { DescriptionItem } from '~/components/ui/ODescriptionList.vue'

/**
 * /admin/documents (F-OPS-03, D-11) — manual check of supplier documents against state registries.
 * «Проверен» only means «found in that registry»; it says nothing about product quality.
 * Master-detail: the queue on the left, the selected document on the right (`?id=`); on a phone the
 * detail replaces the list and «К списку» goes back.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.documents.title') })

const state = useDemoViewState()
const { documents, documentTypes, verifyDocument } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const STATUSES: DocumentCheck[] = ['NOT_CHECKED', 'VERIFIED', 'REJECTED']
const today = dayOf(new Date().toISOString())

const statusFilter = ref<string>(
  STATUSES.includes(route.query.status as DocumentCheck) ? (route.query.status as string) : 'NOT_CHECKED',
)

const visibleDocuments = computed(() => (state.value === 'empty' ? [] : documents.value))

const countOf = (status: DocumentCheck) => visibleDocuments.value.filter(item => item.verification.status === status).length

const segmentOptions = computed(() => STATUSES.map(status => ({
  value: status,
  label: `${t(`admin.documents.filters.${status}`)} · ${countOf(status)}`,
})))

const queue = computed<AdminDocument[]>(() => {
  const list = visibleDocuments.value.filter(item => item.verification.status === statusFilter.value)
  return [...list].sort((a, b) => (statusFilter.value === 'NOT_CHECKED'
    ? a.uploadedAt.localeCompare(b.uploadedAt)
    : (b.verification.checkedAt ?? '').localeCompare(a.verification.checkedAt ?? '')))
})

const selectedId = computed(() => (typeof route.query.id === 'string' ? route.query.id : null))
const selected = computed(() => visibleDocuments.value.find(item => item.id === selectedId.value) ?? null)

const select = (id: string) => router.push({ query: { ...route.query, id } })
const closeDetail = () => router.push({ query: { ...route.query, id: undefined } })

const typeName = (code: string) => documentTypes.value.find(item => item.code === code)?.name ?? code
const isExpired = (item: AdminDocument) => Boolean(item.validUntil && item.validUntil < today)
const sizeText = (item: AdminDocument) => t('admin.common.sizeKb', { size: item.file.sizeKb })

const detailItems = computed<DescriptionItem[]>(() => {
  const item = selected.value
  if (!item) {
    return []
  }
  return [
    { term: t('admin.documents.fields.type'), value: typeName(item.type) },
    { term: t('admin.documents.fields.supplier'), value: item.supplierName },
    { term: t('admin.documents.fields.uploadedAt'), value: formatDay(item.uploadedAt) },
    { term: t('admin.documents.fields.issuedAt'), value: item.issuedAt ? formatDay(item.issuedAt) : null },
    { term: t('admin.documents.fields.validUntil'), value: item.validUntil ? formatDay(item.validUntil) : null },
    { term: t('admin.documents.fields.categories'), value: item.categoryNames.length ? item.categoryNames.join(', ') : null },
    { term: t('admin.documents.fields.visibility'), value: t(`admin.documents.visibility.${item.visibility}`) },
  ]
})

const openFile = (item: AdminDocument) => {
  toast({ title: t('admin.documents.openToast'), description: t('admin.documents.openToastText', { file: item.file.name }), tone: 'info' })
}

/* -------------------------------------------------------------- verification form */

const registryOptions = computed(() => [
  ...adminRegistries,
  { value: 'other', label: t('admin.documents.form.registryOther') },
])
const resultOptions = computed(() => [
  { value: 'VERIFIED', label: t('admin.documents.form.resultVerified'), description: t('admin.documents.form.resultVerifiedHint') },
  { value: 'REJECTED', label: t('admin.documents.form.resultRejected'), description: t('admin.documents.form.resultRejectedHint') },
])

const schema = z.object({
  result: z.string().nullable().refine(value => value === 'VERIFIED' || value === 'REJECTED', t('admin.documents.form.resultRequired')),
  registry: z.string().nullable().refine(value => Boolean(value), t('admin.documents.form.registryRequired')),
  registryOther: z.string(),
  comment: z.string().max(500, t('admin.documents.form.commentMax')),
}).superRefine((value, ctx) => {
  if (value.registry === 'other' && value.registryOther.trim().length < 3) {
    ctx.addIssue({ code: 'custom', path: ['registryOther'], message: t('admin.documents.form.registryOtherRequired') })
  }
  if (value.result === 'REJECTED' && value.comment.trim().length < 5) {
    ctx.addIssue({ code: 'custom', path: ['comment'], message: t('admin.documents.form.reasonRequired') })
  }
})

const form = useForm({
  defaultValues: { result: null as string | null, registry: null as string | null, registryOther: '', comment: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const current = selected.value
    if (!current || (value.result !== 'VERIFIED' && value.result !== 'REJECTED')) {
      return
    }
    const registry = value.registry === 'other'
      ? value.registryOther.trim()
      : (adminRegistries.find(item => item.value === value.registry)?.label ?? '')
    verifyDocument(current.id, { result: value.result, registry, comment: value.comment })
    toast({
      title: t('admin.common.mockNotSent'),
      description: value.result === 'VERIFIED' ? t('admin.documents.toastVerified') : t('admin.documents.toastRejected'),
      tone: 'info',
    })
    form.reset()
  },
})

const registryValue = useSelector(form.store, formState => formState.values.registry)
const resultValue = useSelector(form.store, formState => formState.values.result)

watch(selectedId, () => form.reset())
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.documents.eyebrow')"
      :title="t('admin.documents.title')"
      :description="t('admin.documents.description')"
    />

    <div class="flex flex-col gap-4">
      <OAlert
        tone="info"
        :title="t('admin.documents.verifiedMeaningTitle')"
      >
        {{ t('admin.documents.verifiedMeaning') }}
      </OAlert>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.documents.errorText') }}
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
        <div
          class="overflow-x-auto"
          :class="selected ? 'hidden @6xl:block' : ''"
        >
          <OSegmented
            v-model="statusFilter"
            :options="segmentOptions"
            :label="t('admin.documents.statusFilter')"
          />
        </div>

        <div
          v-if="state === 'loading'"
          class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
          aria-busy="true"
        >
          <div class="flex flex-col gap-3">
            <OSkeleton
              v-for="index in 4"
              :key="index"
              shape="block"
              height="5.5rem"
            />
          </div>
          <OSkeleton
            class="hidden @6xl:block"
            shape="block"
            height="22rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>

        <OEmptyState
          v-else-if="visibleDocuments.length === 0"
          kind="no-data"
          :title="t('admin.documents.emptyTitle')"
          :description="t('admin.documents.emptyText')"
        />

        <div
          v-else
          class="grid grid-cols-1 gap-6 @6xl:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]"
        >
          <!-- queue -->
          <section
            :class="selected ? 'hidden @6xl:block' : 'block'"
            :aria-label="t('admin.documents.queueLabel')"
          >
            <OEmptyState
              v-if="queue.length === 0"
              kind="no-data"
              :title="t(`admin.documents.queueEmpty.${statusFilter}.title`)"
              :description="t(`admin.documents.queueEmpty.${statusFilter}.text`)"
            />
            <ul
              v-else
              class="flex flex-col gap-2"
            >
              <li
                v-for="item in queue"
                :key="item.id"
              >
                <button
                  type="button"
                  class="flex w-full min-w-0 flex-col gap-1.5 rounded-component border p-3 text-left transition-colors duration-short"
                  :class="item.id === selectedId ? 'border-action bg-tint' : 'border-line bg-surface hover:bg-canvas'"
                  :aria-current="item.id === selectedId ? 'true' : undefined"
                  @click="select(item.id)"
                >
                  <span class="text-sm font-semibold wrap-break-word text-ink">{{ item.title }}</span>
                  <span class="text-xs text-muted">{{ typeName(item.type) }} · {{ item.supplierName }}</span>
                  <span class="flex flex-wrap items-center gap-1.5">
                    <OBadge
                      size="sm"
                      :tone="documentCheckMeta[item.verification.status].tone"
                      :icon="documentCheckMeta[item.verification.status].icon"
                    >
                      {{ t(`admin.enums.documentCheck.${item.verification.status}`) }}
                    </OBadge>
                    <OBadge
                      v-if="isExpired(item)"
                      size="sm"
                      tone="warn"
                      icon="alert"
                    >
                      {{ t('admin.documents.expired') }}
                    </OBadge>
                    <span class="text-xs text-muted">{{ t('admin.documents.uploadedShort', { date: formatStamp(item.uploadedAt) }) }}</span>
                  </span>
                </button>
              </li>
            </ul>
          </section>

          <!-- detail -->
          <section
            :class="selected ? 'block' : 'hidden @6xl:block'"
            :aria-label="t('admin.documents.detailLabel')"
            class="min-w-0"
          >
            <OEmptyState
              v-if="!selected"
              kind="no-data"
              icon="file"
              :title="t('admin.documents.pickTitle')"
              :description="t('admin.documents.pickText')"
            />

            <OCard
              v-else
              as="article"
            >
              <div class="@6xl:hidden">
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-left="back"
                  @click="closeDetail"
                >
                  {{ t('admin.common.backToList') }}
                </OButton>
              </div>

              <div class="flex flex-wrap items-start justify-between gap-2">
                <h2 class="min-w-0 font-display text-lg font-semibold wrap-break-word text-ink">
                  {{ selected.title }}
                </h2>
                <ODataStatus
                  v-if="selected.verification.status === 'NOT_CHECKED'"
                  kind="document"
                  value="provided"
                />
                <OBadge
                  v-else
                  :tone="documentCheckMeta[selected.verification.status].tone"
                  :icon="documentCheckMeta[selected.verification.status].icon"
                >
                  {{ t(`admin.enums.documentCheck.${selected.verification.status}`) }}
                </OBadge>
              </div>

              <OAlert
                v-if="isExpired(selected)"
                tone="warn"
                :title="t('admin.documents.expiredTitle')"
              >
                {{ t('admin.documents.expiredText', { date: formatDay(selected.validUntil!) }) }}
              </OAlert>

              <section
                class="flex flex-col gap-3"
                aria-labelledby="doc-file-heading"
              >
                <h3
                  id="doc-file-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.documents.fileTitle') }}
                </h3>
                <div class="flex flex-col items-center gap-3 rounded-component border border-dashed border-line-strong bg-canvas p-6 text-center">
                  <OIcon
                    name="file"
                    tone="mint"
                    :size="28"
                  />
                  <div class="min-w-0">
                    <p class="text-sm font-semibold wrap-break-word text-ink">
                      {{ selected.file.name }}
                    </p>
                    <p class="text-xs text-muted">
                      {{ selected.file.type }} · {{ sizeText(selected) }}
                    </p>
                  </div>
                  <p class="max-w-sm text-xs text-muted">
                    {{ t('admin.documents.previewPlaceholder') }}
                  </p>
                  <OButton
                    variant="secondary"
                    size="sm"
                    icon-left="external"
                    @click="openFile(selected)"
                  >
                    {{ t('admin.documents.openFile') }}
                  </OButton>
                </div>
              </section>

              <section
                class="flex flex-col gap-3"
                aria-labelledby="doc-meta-heading"
              >
                <h3
                  id="doc-meta-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.documents.metaTitle') }}
                </h3>
                <ODescriptionList
                  :items="detailItems"
                  :unknown-text="t('admin.documents.notSpecified')"
                />
              </section>

              <section
                class="flex flex-col gap-3"
                aria-labelledby="doc-check-heading"
              >
                <h3
                  id="doc-check-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.documents.checkTitle') }}
                </h3>

                <OForm
                  v-if="selected.verification.status === 'NOT_CHECKED'"
                  :form="form"
                >
                  <OFormSelect
                    name="registry"
                    :label="t('admin.documents.form.registry')"
                    :hint="t('admin.documents.form.registryHint')"
                    :placeholder="t('admin.documents.form.registryPlaceholder')"
                    :options="registryOptions"
                    required
                  />
                  <OFormInput
                    v-if="registryValue === 'other'"
                    name="registryOther"
                    :label="t('admin.documents.form.registryOtherLabel')"
                    required
                  />
                  <OFormRadioGroup
                    name="result"
                    :label="t('admin.documents.form.result')"
                    :options="resultOptions"
                    required
                  />
                  <OFormTextarea
                    name="comment"
                    :label="resultValue === 'REJECTED' ? t('admin.documents.form.reason') : t('admin.documents.form.comment')"
                    :hint="resultValue === 'REJECTED' ? t('admin.documents.form.reasonHint') : t('admin.documents.form.commentHint')"
                    :required="resultValue === 'REJECTED'"
                    :maxlength="500"
                    counter
                  />
                  <div class="flex flex-wrap items-center gap-3">
                    <OFormSubmit icon-left="shield">
                      {{ t('admin.documents.form.submit') }}
                    </OFormSubmit>
                  </div>
                </OForm>

                <div
                  v-else
                  class="flex flex-col gap-3 rounded-component bg-canvas p-4"
                >
                  <ODataStatus
                    v-if="selected.verification.status === 'VERIFIED'"
                    kind="document"
                    value="verified"
                    :source="selected.verification.registry ?? undefined"
                    :updated-at="selected.verification.checkedAt ?? undefined"
                  />
                  <p
                    v-else
                    class="text-sm text-ink"
                  >
                    {{ t('admin.documents.rejectedBy', { registry: selected.verification.registry }) }}
                  </p>
                  <p class="text-xs text-muted">
                    {{ t('admin.common.byWhen', { name: selected.verification.checkedBy, date: formatStamp(selected.verification.checkedAt!) }) }}
                  </p>
                  <div v-if="selected.verification.reason">
                    <p class="text-xs font-semibold text-muted">
                      {{ selected.verification.status === 'REJECTED' ? t('admin.documents.reasonShown') : t('admin.documents.commentShown') }}
                    </p>
                    <p class="mt-1 text-sm wrap-break-word text-ink">
                      {{ selected.verification.reason }}
                    </p>
                  </div>
                  <p
                    v-if="selected.verification.status === 'VERIFIED'"
                    class="text-xs text-muted"
                  >
                    {{ t('admin.documents.verifiedFootnote') }}
                  </p>
                </div>
              </section>
            </OCard>
          </section>
        </div>
      </template>
    </div>
  </div>
</template>
