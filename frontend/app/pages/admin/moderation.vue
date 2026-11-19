<script setup lang="ts">
/**
 * /admin/moderation (D-32, F-OPS-01, F-OPS-04) on the real API: products that suppliers created and the operator has
 * not reviewed yet. Only OPERATOR sees the page (for everyone else it does not exist, as on the server).
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const { me } = useSession()
const categories = useCategories()
const api = useAdminProducts()
useHead({ title: () => t('admin.moderation.title') })

if (me.value?.staffRole !== 'OPERATOR') {
  throw createError({ statusCode: 404, statusMessage: 'Not found', fatal: true })
}

const categoryName = (id: string): string | null => categories.byId(id)?.name ?? null
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.imports.eyebrow')"
      :title="$t('admin.moderation.title')"
      :description="$t('admin.moderation.description')"
    />
    <OProductModeration
      :api="api"
      :category-name="categoryName"
    />
  </div>
</template>
