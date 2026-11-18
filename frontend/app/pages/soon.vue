<script setup lang="ts">
import { useDemoSession } from '~/mocks/session'
import { homePathFor } from '~/utils/session'

/**
 * Honest «скоро» page: screens that still run on demo data (D-27) lead here unless the test stand is on.
 * The cabinet layout is chosen by middleware/cabinet.global.ts.
 */
const { t } = useI18n()
const session = useDemoSession()
useHead({ title: () => t('shell.soon.title') })
const home = computed(() => homePathFor(session.kind.value))
</script>

<template>
  <div>
    <OPageHeader
      :title="t('shell.soon.title')"
      :description="t('shell.soon.description')"
    />
    <OEmptyState
      kind="no-data"
      icon="clock"
      :title="t('shell.soon.title')"
      :description="t('shell.soon.body')"
    >
      <template #actions>
        <OButton
          :to="home"
          variant="secondary"
        >
          {{ t('shell.soon.back') }}
        </OButton>
      </template>
    </OEmptyState>
  </div>
</template>
