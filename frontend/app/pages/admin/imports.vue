<script setup lang="ts">
import { toApiError } from '~/utils/api-client'
import type { ImportStatus, Page, PriceImport } from '~/utils/api-types-supplier'
import { formatDate } from '~/utils/format'
import type { StatusTone } from '~/utils/status'

/**
 * /admin/imports (F-OPS-05, O-01, D-20) on the real API: public price lists imported on behalf of a supplier
 * profile the operator manages. Only OPERATOR sees the page (for everyone else it does not exist, as on the
 * server). There is no list of supplier profiles for the operator yet, so the supplier id is typed in; the
 * server answers 404 for a profile that is unknown or managed by an organization.
 * The upload is synchronous: the answer already holds the parse result. Row review and publication are in
 * <OAdminImportReview>. Imported files are data, never instructions.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { me } = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
useHead({ title: () => t('admin.imports.title') })

if (me.value?.staffRole !== 'OPERATOR') {
  throw createError({ statusCode: 404, statusMessage: 'Not found', fatal: true })
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const queryText = (key: string): string => (typeof route.query[key] === 'string' ? route.query[key] as string : '')

const supplierInput = ref(queryText('supplier'))
const supplierId = computed(() => (UUID.test(queryText('supplier')) ? queryText('supplier').toLowerCase() : ''))
const selectedId = computed(() => queryText('import'))
const supplierError = ref<string | undefined>(undefined)

const api = useAdminPriceImports(() => supplierId.value)

const openSupplier = () => {
  const value = supplierInput.value.trim()
  if (!UUID.test(value)) {
    supplierError.value = t('admin.imports.supplier.invalid')
    return
  }
  supplierError.value = undefined
  void router.push({ query: { supplier: value.toLowerCase() } })
}

/* ------------------------------------------------------------------ list */

const list = shallowRef<Page<PriceImport> | null>(null)
const listPending = ref(false)
const listError = ref<'notfound' | 'failed' | null>(null)
const PAGE_SIZE = 20
const pageIndex = ref(0)

const loadList = async (): Promise<void> => {
  if (supplierId.value === '') {
    list.value = null
    return
  }
  listPending.value = true
  listError.value = null
  try {
    list.value = await api.list(pageIndex.value, PAGE_SIZE)
  }
  catch (raised) {
    list.value = null
    listError.value = toApiError(raised).status === 404 ? 'notfound' : 'failed'
  }
  finally {
    listPending.value = false
  }
}
watch([supplierId, pageIndex], () => {
  void loadList()
}, { immediate: true })

const STATUS_TONES: Record<ImportStatus, StatusTone> = {
  UPLOADED: 'neutral', PARSING: 'info', NEEDS_MAPPING: 'warn', READY_FOR_REVIEW: 'warn',
  PUBLISHING: 'info', PUBLISHED: 'success', FAILED: 'error', CANCELLED: 'neutral',
}

/* ------------------------------------------------------------------ selected import */

const current = shallowRef<PriceImport | null>(null)
const currentPending = ref(false)
const currentError = ref(false)

const loadCurrent = async (): Promise<void> => {
  if (selectedId.value === '' || supplierId.value === '') {
    current.value = null
    return
  }
  currentPending.value = true
  currentError.value = false
  try {
    current.value = await api.get(selectedId.value)
  }
  catch (raised) {
    current.value = null
    currentError.value = true
    handle(raised)
  }
  finally {
    currentPending.value = false
  }
}
watch([selectedId, supplierId], () => {
  void loadCurrent()
}, { immediate: true })

const openImport = (id: string) => {
  void router.push({ query: { ...route.query, import: id } })
}
const closeImport = () => {
  const { import: _closed, ...rest } = route.query
  void router.push({ query: rest })
}

const onUpdated = (value: PriceImport) => {
  current.value = value
  list.value = list.value ? { ...list.value, items: list.value.items.map(item => (item.id === value.id ? value : item)) } : list.value
}
const onCancelled = async () => {
  closeImport()
  await loadList()
}

/* ------------------------------------------------------------------ upload */

const picked = ref<File | null>(null)
const uploading = ref(false)
const onSelect = (files: File[]) => {
  picked.value = files[0] ?? null
}
const upload = async () => {
  if (!picked.value || uploading.value || supplierId.value === '') {
    return
  }
  uploading.value = true
  try {
    const created = await api.upload(picked.value)
    picked.value = null
    toast({ title: t('supplierCabinet.imports.upload.toastTitle'), tone: 'success' })
    current.value = created
    await loadList()
    void router.push({ query: { ...route.query, import: created.id } })
  }
  catch (error) {
    handle(error)
  }
  finally {
    uploading.value = false
  }
}
const sizeKb = (size: number) => t('admin.common.sizeKb', { size: Math.max(1, Math.round(size / 1024)) })
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.imports.eyebrow')"
      :title="$t('admin.imports.title')"
      :description="$t('admin.imports.description')"
    />

    <div class="flex min-w-0 flex-col gap-6">
      <OAlert tone="info">
        {{ $t('admin.imports.scopeNote') }}
      </OAlert>

      <OCard as="section">
        <h2 class="font-display text-base font-semibold text-ink">
          {{ $t('admin.imports.supplier.title') }}
        </h2>
        <form
          class="flex flex-col gap-3 @3xl:flex-row @3xl:items-start"
          novalidate
          @submit.prevent="openSupplier"
        >
          <OInput
            v-model="supplierInput"
            class="min-w-0 flex-1"
            autocomplete="off"
            spellcheck="false"
            :label="$t('admin.imports.supplier.label')"
            :hint="$t('admin.imports.supplier.hint')"
            :error="supplierError"
          />
          <OButton
            type="submit"
            class="@3xl:mt-6"
            icon-left="search"
          >
            {{ $t('admin.imports.supplier.open') }}
          </OButton>
        </form>
      </OCard>

      <template v-if="supplierId !== ''">
        <OAlert
          v-if="listError === 'notfound'"
          tone="warn"
          :title="$t('admin.imports.supplier.notFoundTitle')"
        >
          {{ $t('admin.imports.supplier.notFoundBody') }}
        </OAlert>
        <OAlert
          v-else-if="listError === 'failed'"
          tone="error"
          :title="$t('supplierCabinet.common.errorTitle')"
        >
          {{ $t('admin.imports.errorText') }}
          <template #actions>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="refresh"
              @click="loadList()"
            >
              {{ $t('admin.common.retry') }}
            </OButton>
          </template>
        </OAlert>

        <template v-else>
          <OCard as="section">
            <h2 class="font-display text-base font-semibold text-ink">
              {{ $t('admin.imports.form.title') }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('admin.imports.form.description') }}
            </p>
            <div
              v-if="picked"
              class="flex min-w-0 flex-wrap items-center gap-3"
            >
              <p class="min-w-0 flex-1 text-sm break-all text-ink">
                {{ picked.name }}
                <span class="block text-xs text-muted">{{ sizeKb(picked.size) }}</span>
              </p>
              <OButton
                variant="secondary"
                size="sm"
                icon-left="x"
                @click="picked = null"
              >
                {{ $t('admin.imports.form.removeFile') }}
              </OButton>
              <OButton
                icon-left="upload"
                :loading="uploading"
                @click="upload"
              >
                {{ $t('admin.imports.form.submit') }}
              </OButton>
            </div>
            <OFileUpload
              v-else
              accept=".csv,.xlsx"
              :max-size-mb="5"
              :label="$t('admin.imports.form.dropLabel')"
              :hint="$t('admin.imports.form.dropHint')"
              @select="onSelect"
            />
          </OCard>

          <div
            v-if="listPending && list === null"
            class="flex flex-col gap-3"
            aria-busy="true"
          >
            <OSkeleton
              v-for="index in 3"
              :key="index"
              shape="block"
              height="4.5rem"
            />
            <p
              class="sr-only"
              role="status"
            >
              {{ $t('common.loading') }}
            </p>
          </div>

          <OEmptyState
            v-else-if="list && list.items.length === 0"
            kind="no-data"
            icon="upload"
            :title="$t('admin.imports.emptyTitle')"
            :description="$t('admin.imports.emptyText')"
          />

          <section
            v-else-if="list"
            aria-labelledby="admin-imports-list"
          >
            <h2
              id="admin-imports-list"
              class="mb-3 font-display text-base font-semibold text-ink"
            >
              {{ $t('admin.imports.caption') }}
            </h2>
            <ul class="grid grid-cols-1 gap-3 @4xl:grid-cols-2">
              <li
                v-for="item in list.items"
                :key="item.id"
                class="min-w-0"
              >
                <OCard as="article">
                  <div class="flex min-w-0 items-start justify-between gap-3">
                    <div class="min-w-0">
                      <h3 class="text-sm font-semibold wrap-break-word text-ink">
                        {{ item.file.name }}
                      </h3>
                      <p class="text-xs text-muted">
                        {{ formatDate(item.createdAt) }} · {{ item.createdBy.displayName }}
                      </p>
                    </div>
                    <OBadge
                      :tone="STATUS_TONES[item.status]"
                      size="sm"
                      class="shrink-0"
                    >
                      {{ $t(`admin.enums.importStatus.${item.status}`) }}
                    </OBadge>
                  </div>
                  <p
                    v-if="item.status !== 'FAILED' && item.stats.total > 0"
                    class="text-xs text-muted"
                  >
                    {{ $t('admin.imports.stats.total', { count: item.stats.total }) }} ·
                    {{ $t('admin.imports.stats.valid', { count: item.stats.valid }) }} ·
                    {{ $t('admin.imports.stats.warnings', { count: item.stats.warnings }) }} ·
                    {{ $t('admin.imports.stats.errors', { count: item.stats.errors }) }}
                  </p>
                  <template #footer>
                    <OButton
                      variant="secondary"
                      size="sm"
                      icon-right="arrow"
                      :aria-label="$t('supplierCabinet.imports.openFor', { name: item.file.name })"
                      @click="openImport(item.id)"
                    >
                      {{ $t('supplierCabinet.imports.open') }}
                    </OButton>
                  </template>
                </OCard>
              </li>
            </ul>
            <OPagination
              v-if="list.totalElements > PAGE_SIZE"
              class="mt-4"
              :page="pageIndex"
              :size="PAGE_SIZE"
              :total-elements="list.totalElements"
              @update:page="pageIndex = $event"
            />
          </section>

          <section
            v-if="selectedId !== ''"
            aria-labelledby="admin-import-detail"
            class="min-w-0"
          >
            <div class="mb-3 flex flex-wrap items-center justify-between gap-3">
              <h2
                id="admin-import-detail"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('admin.imports.review.title') }}
              </h2>
              <OButton
                variant="ghost"
                size="sm"
                icon-left="x"
                @click="closeImport"
              >
                {{ $t('admin.imports.review.close') }}
              </OButton>
            </div>
            <OSkeleton
              v-if="currentPending && current === null"
              shape="block"
              height="10rem"
            />
            <OAlert
              v-else-if="currentError"
              tone="error"
              :title="$t('supplierCabinet.common.errorTitle')"
            >
              {{ $t('supplierCabinet.common.errorBody') }}
            </OAlert>
            <OAdminImportReview
              v-else-if="current"
              :api="api"
              :price-import="current"
              @update:price-import="onUpdated"
              @cancelled="onCancelled"
            />
          </section>
        </template>
      </template>
    </div>
  </div>
</template>
