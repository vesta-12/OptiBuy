<script setup lang="ts">
import { demoImports, importRowsFor, type MappingUpdate, type RowPatch } from '~/mocks/imports'
import { useDemoSession } from '~/mocks/session'
import { useDemoRetry } from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'

/**
 * Проверка и публикация импорта (S-02, F-SUP-06): файл → колонки → проверка строк → публикация.
 * Весь поток — в <OPriceImportFlow target="SUPPLIER_PUBLIC">; страница только достаёт импорт и
 * отвечает на события. Макет: данные не отправляются, строки живут в памяти страницы.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.importDetail.title') })

const route = useRoute()
const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()

const importId = computed(() => String(route.params.importId))
const priceImport = computed(() => demoImports().find(item => item.id === importId.value) ?? null)
const rows = computed(() => importRowsFor(importId.value))
const found = computed(() => viewState.value !== 'empty' && priceImport.value !== null)

const mockNote = () => t('supplierCabinet.common.mockNote')

const onMapping = (update: MappingUpdate) => {
  toast({
    title: t('supplierCabinet.importDetail.mappingSaved'),
    description: `${t('supplierCabinet.importDetail.mappingSavedBody', { sheet: update.sheet ?? '' })} ${mockNote()}`,
    tone: 'info',
  })
}
const onRow = (_change: { rowId: string, patch: RowPatch }) => {
  // The flow already shows the result of an edit; a real page would send PATCH …/rows/{rowId} here.
}
const onPublish = (rowIds: string[]) => {
  toast({
    title: t('supplierCabinet.importDetail.published', { count: rowIds.length }),
    description: mockNote(),
    tone: 'success',
  })
}
const onCancel = async () => {
  toast({ title: t('supplierCabinet.importDetail.cancelled'), description: mockNote(), tone: 'info' })
  await navigateTo('/supplier/imports')
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.importDetail.title')"
      :description="priceImport && found ? $t('supplierCabinet.importDetail.description', { name: priceImport.file.name }) : $t('supplierCabinet.importDetail.descriptionEmpty')"
      :back="{ to: '/supplier/imports', label: $t('supplierCabinet.importDetail.back') }"
    />

    <OEmptyState
      v-if="!can('CATALOG_MANAGE')"
      kind="no-data"
      icon="lock"
      :title="$t('supplierCabinet.common.noAccessTitle')"
      :description="$t('supplierCabinet.importDetail.noAccess')"
    />

    <div
      v-else-if="viewState === 'loading'"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="3rem"
      />
      <OSkeleton
        shape="block"
        height="14rem"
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
      v-else-if="!found || !priceImport"
      kind="nothing-found"
      :title="$t('supplierCabinet.importDetail.notFoundTitle')"
      :description="$t('supplierCabinet.importDetail.notFoundBody')"
    >
      <template #actions>
        <OButton
          to="/supplier/imports"
          variant="secondary"
        >
          {{ $t('supplierCabinet.importDetail.back') }}
        </OButton>
      </template>
    </OEmptyState>

    <OPriceImportFlow
      v-else
      :key="priceImport.id"
      target="SUPPLIER_PUBLIC"
      :price-import="priceImport"
      :rows="rows"
      result-to="/supplier/offers"
      @update:mapping="onMapping"
      @update:row="onRow"
      @publish="onPublish"
      @cancel="onCancel"
    />
  </div>
</template>
