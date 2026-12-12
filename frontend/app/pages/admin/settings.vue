<script setup lang="ts">
import type { AdminSettings } from '~/utils/api-types-admin-platform'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/settings (D-42): «Показывать тестовые данные на публичном сайте». The switch is saved at once; when the server
 * refuses, it goes back to the saved value. With the switch off a cafe sees neither test suppliers, nor their offers,
 * nor test products that have no visible offer of a real supplier; cabinets and this panel always see everything.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const { toast } = useToast()
const { report } = useAdminErrors()
useHead({ title: () => t('admin.settings.title') })
useOperatorGuard()
const api = useAdminApi()

const remote = useRemote<AdminSettings>(() => api.settings.get(), [])
const settings = remote.data
const shown = ref(false)
watch(settings, (value) => {
  if (value) {
    shown.value = value.showDemoData
  }
}, { immediate: true })

const saving = ref(false)
const change = async (next: boolean) => {
  const current = settings.value
  if (!current || saving.value) {
    shown.value = current?.showDemoData ?? false
    return
  }
  const previous = current.showDemoData
  shown.value = next
  saving.value = true
  try {
    settings.value = await api.settings.update(next, current.version)
    toast({ title: next ? t('admin.settings.onToast') : t('admin.settings.offToast'), tone: 'success' })
  }
  catch (raised) {
    shown.value = previous
    await report(raised, { reload: remote.refresh })
  }
  finally {
    saving.value = false
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.settings.title')"
      :description="$t('admin.settings.description')"
    />
    <div
      v-if="remote.pending.value && !settings"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="9rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>
    <OAlert
      v-else-if="remote.error.value"
      tone="error"
      :title="$t('admin.common.errorTitle')"
    >
      {{ $t('admin.common.listError') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="remote.refresh()"
        >
          {{ $t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>
    <div
      v-else-if="settings"
      class="flex min-w-0 flex-col gap-5"
    >
      <OCard
        as="section"
        aria-labelledby="settings-demo"
      >
        <h2
          id="settings-demo"
          class="sr-only"
        >
          {{ $t('admin.settings.demoLabel') }}
        </h2>
        <OSwitch
          :model-value="shown"
          :label="$t('admin.settings.demoLabel')"
          :description="$t('admin.settings.demoDescription')"
          :disabled="saving"
          @update:model-value="change"
        />
        <OAlert tone="info">
          {{ shown ? $t('admin.settings.explainOn') : $t('admin.settings.explainOff') }}
        </OAlert>
        <p
          v-if="settings.updatedAt"
          class="text-xs text-muted"
        >
          {{ $t('admin.settings.updated', { date: formatDateTime(settings.updatedAt), name: settings.updatedBy?.displayName ?? $t('admin.settings.system') }) }}
        </p>
      </OCard>
    </div>
  </div>
</template>
