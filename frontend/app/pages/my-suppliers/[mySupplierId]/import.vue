<script setup lang="ts">
import { demoImport, demoImportRows, type MappingUpdate } from '~/mocks/imports'
import { useDemoSupplierBook } from '~/mocks/relationships'
import { useDemoSession } from '~/mocks/session'

/**
 * Личный прайс кафе (C-05, F-REL-04, T-05): тот же поток проверки, что у поставщика, но результат
 * остаётся личным и виден только этому кафе. Макет: данные не отправляются, строки живут в памяти
 * страницы. Настоящий контракт — docs/api/05-relationships.md + docs/api/06-supplier.md#импорт.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { can } = useDemoSession()
const { toast } = useToast()
const { byId } = useDemoSupplierBook()

const record = computed(() => byId(String(route.params.mySupplierId ?? '')))
const backTo = computed(() => `/my-suppliers/${record.value?.id ?? ''}?tab=offers`)

useHead({ title: () => t('mySuppliers.importPage.title') })

const priceImport = demoImport('CAFE_PRIVATE')
const rows = demoImportRows()

const onMapping = (_update: MappingUpdate) => {
  toast({ title: t('mySuppliers.importPage.mappingSaved'), description: t('mySuppliers.importPage.mockNote'), tone: 'info' })
}
const onPublish = (rowIds: string[]) => {
  toast({ title: t('mySuppliers.importPage.saved', { count: rowIds.length }), description: t('mySuppliers.importPage.mockNote'), tone: 'success' })
}
const onCancel = async () => {
  toast({ title: t('mySuppliers.importPage.cancelled'), description: t('mySuppliers.importPage.mockNote'), tone: 'info' })
  await navigateTo(backTo.value)
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('mySuppliers.importPage.title')"
      :description="record ? $t('mySuppliers.importPage.description', { name: record.name }) : undefined"
      :back="{ to: record ? backTo : '/my-suppliers', label: record ? record.name : $t('mySuppliers.title') }"
    />

    <OEmptyState
      v-if="!record"
      kind="nothing-found"
      :title="$t('mySuppliers.detail.notFoundTitle')"
      :description="$t('mySuppliers.detail.notFoundText')"
    >
      <template #actions>
        <OButton
          to="/my-suppliers"
          variant="secondary"
        >
          {{ $t('mySuppliers.title') }}
        </OButton>
      </template>
    </OEmptyState>

    <OEmptyState
      v-else-if="!can('SUPPLIERS_MANAGE')"
      kind="no-data"
      icon="lock"
      :title="$t('mySuppliers.noAccessTitle')"
      :description="$t('mySuppliers.importPage.noAccess')"
    />

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OPrivacyNote variant="private-price" />
      <OPriceImportFlow
        target="CAFE_PRIVATE"
        :price-import="priceImport"
        :rows="rows"
        :result-to="backTo"
        @update:mapping="onMapping"
        @publish="onPublish"
        @cancel="onCancel"
      />
    </div>
  </div>
</template>
