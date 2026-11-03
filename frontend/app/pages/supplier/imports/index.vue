<script setup lang="ts">
import { DEMO_IMPORT_ID, demoImports, type ImportStatus, type PriceImport } from '~/mocks/imports'
import { useDemoSession } from '~/mocks/session'
import { useDemoRetry } from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import { formatDate } from '~/utils/format'
import type { StatusTone } from '~/utils/status'

/**
 * Импорт прайсов (S-02, F-SUP-06, F-FIL-01): список загрузок и вход в проверку. Файл только выбирается
 * здесь; сопоставление колонок, проверка строк и публикация — на странице импорта. Макет: файл не
 * отправляется, откроется демо-импорт.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.imports.title') })

const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()

const imports = computed<PriceImport[]>(() => (viewState.value === 'empty' ? [] : demoImports()))
const canEdit = computed(() => can('CATALOG_MANAGE'))

const TONES: Record<ImportStatus, StatusTone> = {
  UPLOADED: 'neutral',
  PARSING: 'info',
  NEEDS_MAPPING: 'warn',
  READY_FOR_REVIEW: 'warn',
  PUBLISHING: 'info',
  PUBLISHED: 'success',
  FAILED: 'error',
  CANCELLED: 'neutral',
}

const columns = computed(() => [
  { key: 'file', label: t('supplierCabinet.imports.columns.file') },
  { key: 'createdAt', label: t('supplierCabinet.imports.columns.createdAt'), class: 'whitespace-nowrap' },
  { key: 'status', label: t('supplierCabinet.imports.columns.status') },
  { key: 'counts', label: t('supplierCabinet.imports.columns.counts') },
  { key: 'open', label: t('supplierCabinet.imports.columns.open'), align: 'end' as const },
])

const sizeKb = (size: number) => t('supplierCabinet.importFlow.file.sizeKb', { size: Math.max(1, Math.round(size / 1024)) })
const hasCounts = (item: PriceImport) => item.stats.total > 0

/* ------------------------------------------------------------------ upload dialog */

const uploadOpen = ref(false)
const picked = ref<File | null>(null)

const onSelect = (files: File[]) => {
  picked.value = files[0] ?? null
}
const startImport = async () => {
  if (!picked.value) {
    return
  }
  toast({
    title: t('supplierCabinet.imports.upload.toastTitle'),
    description: t('supplierCabinet.common.mockNote'),
    tone: 'info',
  })
  uploadOpen.value = false
  picked.value = null
  await navigateTo(`/supplier/imports/${DEMO_IMPORT_ID}`)
}
const openUpload = () => {
  picked.value = null
  uploadOpen.value = true
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.imports.title')"
      :description="$t('supplierCabinet.imports.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    >
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          icon-left="upload"
          class="max-md:hidden"
          @click="openUpload"
        >
          {{ $t('supplierCabinet.imports.upload.action') }}
        </OButton>
      </template>
    </OPageHeader>

    <div class="flex min-w-0 flex-col gap-5">
      <OAlert
        tone="info"
        :title="$t('supplierCabinet.imports.template.title')"
      >
        {{ $t('supplierCabinet.imports.template.body') }}
      </OAlert>

      <div
        v-if="viewState === 'loading'"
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

      <OEmptyState
        v-else-if="imports.length === 0"
        kind="no-data"
        icon="upload"
        :title="$t('supplierCabinet.imports.empty.title')"
        :description="$t('supplierCabinet.imports.empty.description')"
      >
        <template
          v-if="canEdit"
          #actions
        >
          <OButton
            icon-left="upload"
            @click="openUpload"
          >
            {{ $t('supplierCabinet.imports.upload.action') }}
          </OButton>
        </template>
      </OEmptyState>

      <template v-else>
        <div class="hidden @3xl:block">
          <OTable
            :columns="columns"
            :rows="imports"
            :row-key="item => item.id"
            :caption="$t('supplierCabinet.imports.caption')"
          >
            <template #cell-file="{ row }">
              <p class="font-medium">
                {{ row.file.name }}
              </p>
              <p class="text-xs text-muted">
                {{ sizeKb(row.file.size) }} · {{ row.createdBy }}
              </p>
            </template>
            <template #cell-createdAt="{ row }">
              {{ formatDate(row.createdAt) }}
            </template>
            <template #cell-status="{ row }">
              <OBadge :tone="TONES[row.status]">
                {{ $t(`supplierCabinet.imports.status.${row.status}`) }}
              </OBadge>
            </template>
            <template #cell-counts="{ row }">
              <p
                v-if="hasCounts(row)"
                class="max-w-72 min-w-56 text-xs leading-relaxed whitespace-normal"
              >
                <span class="text-success">{{ $t('supplierCabinet.imports.counts.valid', { count: row.stats.valid }) }}</span> ·
                <span class="text-warn">{{ $t('supplierCabinet.imports.counts.warnings', { count: row.stats.warnings }) }}</span> ·
                <span class="text-error">{{ $t('supplierCabinet.imports.counts.errors', { count: row.stats.errors }) }}</span> ·
                <span class="text-ink">{{ $t('supplierCabinet.imports.counts.published', { count: row.stats.published }) }}</span>
              </p>
              <p
                v-else
                class="text-xs text-muted"
              >
                {{ row.failure ? row.failure.message : $t('supplierCabinet.imports.counts.none') }}
              </p>
            </template>
            <template #cell-open="{ row }">
              <OButton
                :to="`/supplier/imports/${row.id}`"
                variant="secondary"
                size="sm"
                icon-right="arrow"
                :aria-label="$t('supplierCabinet.imports.openFor', { name: row.file.name })"
              >
                {{ $t('supplierCabinet.imports.open') }}
              </OButton>
            </template>
          </OTable>
        </div>

        <ul class="flex flex-col gap-3 @3xl:hidden">
          <li
            v-for="item in imports"
            :key="item.id"
          >
            <OCard as="article">
              <template #header>
                <div class="min-w-0">
                  <h2 class="text-sm font-semibold break-all text-ink">
                    {{ item.file.name }}
                  </h2>
                  <p class="mt-0.5 text-xs text-muted">
                    {{ formatDate(item.createdAt) }} · {{ sizeKb(item.file.size) }}
                  </p>
                </div>
                <OBadge :tone="TONES[item.status]">
                  {{ $t(`supplierCabinet.imports.status.${item.status}`) }}
                </OBadge>
              </template>
              <p
                v-if="hasCounts(item)"
                class="text-xs leading-relaxed"
              >
                <span class="text-success">{{ $t('supplierCabinet.imports.counts.valid', { count: item.stats.valid }) }}</span> ·
                <span class="text-warn">{{ $t('supplierCabinet.imports.counts.warnings', { count: item.stats.warnings }) }}</span> ·
                <span class="text-error">{{ $t('supplierCabinet.imports.counts.errors', { count: item.stats.errors }) }}</span> ·
                <span class="text-ink">{{ $t('supplierCabinet.imports.counts.published', { count: item.stats.published }) }}</span>
              </p>
              <p
                v-else
                class="text-xs text-muted"
              >
                {{ item.failure ? item.failure.message : $t('supplierCabinet.imports.counts.none') }}
              </p>
              <template #footer>
                <OButton
                  :to="`/supplier/imports/${item.id}`"
                  variant="secondary"
                  size="sm"
                  icon-right="arrow"
                  :aria-label="$t('supplierCabinet.imports.openFor', { name: item.file.name })"
                >
                  {{ $t('supplierCabinet.imports.open') }}
                </OButton>
              </template>
            </OCard>
          </li>
        </ul>
      </template>
    </div>

    <ODialog
      v-model:open="uploadOpen"
      :title="$t('supplierCabinet.imports.upload.title')"
      :description="$t('supplierCabinet.imports.upload.description')"
    >
      <div class="flex flex-col gap-4">
        <OFileUpload
          accept=".xlsx,.csv"
          :max-size-mb="5"
          :label="$t('supplierCabinet.imports.upload.label')"
          :hint="$t('supplierCabinet.imports.upload.hint')"
          @select="onSelect"
        />
        <p
          v-if="picked"
          class="flex min-w-0 items-center gap-2 rounded-field border border-line bg-canvas px-3 py-2 text-sm text-ink"
          role="status"
        >
          <OIcon
            name="file"
            tone="mint"
            :size="16"
          />
          <span class="min-w-0 break-all">{{ picked.name }}</span>
          <span class="shrink-0 text-xs text-muted">{{ sizeKb(picked.size) }}</span>
        </p>
        <p class="text-xs text-muted">
          {{ $t('supplierCabinet.imports.upload.format') }}
        </p>
      </div>
      <template #footer>
        <OButton
          variant="secondary"
          @click="uploadOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          :disabled="!picked"
          icon-left="upload"
          @click="startImport"
        >
          {{ $t('supplierCabinet.imports.upload.start') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="canEdit && viewState === 'ready'">
      <OButton
        block
        icon-left="upload"
        @click="openUpload"
      >
        {{ $t('supplierCabinet.imports.upload.action') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
