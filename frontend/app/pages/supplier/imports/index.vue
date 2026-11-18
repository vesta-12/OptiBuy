<script setup lang="ts">
/** Загрузку прайса выполняет оператор (D-27): здесь честная заглушка «позже». */
definePageMeta({ layout: 'supplier' })
const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.later.imports.title') })
</script>

<template>
  <OSupplierLater
    section="imports"
    icon="upload"
  />
</template>
