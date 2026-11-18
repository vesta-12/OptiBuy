<script setup lang="ts">
/**
 * /admin — the operator's start page. On the real API only the price import (F-OPS-05) exists today;
 * the queues of verification, documents and matching come with their own backend tasks (D-27),
 * so the page says so instead of showing invented counters.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const { me } = useSession()
useHead({ title: () => t('admin.overview.title') })

const isOperator = computed(() => me.value?.staffRole === 'OPERATOR')
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.overview.title')"
      :description="$t('admin.overview.descriptionReal')"
    />

    <div class="flex min-w-0 flex-col gap-6">
      <OCard
        v-if="isOperator"
        as="section"
        aria-labelledby="admin-start-imports"
      >
        <h2
          id="admin-start-imports"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('admin.imports.title') }}
        </h2>
        <p class="text-sm text-muted">
          {{ $t('admin.imports.description') }}
        </p>
        <div>
          <OButton
            to="/admin/imports"
            icon-left="upload"
          >
            {{ $t('admin.overview.openImports') }}
          </OButton>
        </div>
      </OCard>
      <OAlert
        v-else
        tone="info"
      >
        {{ $t('admin.overview.noOperator') }}
      </OAlert>

      <OAlert tone="info">
        {{ $t('admin.overview.laterQueues') }}
      </OAlert>
      <p class="text-xs text-muted">
        {{ $t('admin.overview.privacy') }}
      </p>
    </div>
  </div>
</template>
