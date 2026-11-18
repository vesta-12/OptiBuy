<script setup lang="ts">
/** Заглушка «позже» (D-27): бэкенд этого раздела ещё не готов. */
definePageMeta({ layout: 'supplier' })
const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.later.verification.title') })
</script>

<template>
  <OSupplierLater section="verification" />
</template>
