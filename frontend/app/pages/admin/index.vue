<script setup lang="ts">
import { formatDay, formatStamp, importNeedsAttention, useAdminData } from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'

/**
 * /admin — what waits for the operator today (O-01, O-02, D-07, D-11). The tiles link to the
 * queues; counts come from the same in-memory state the queues use, so a decision lowers them.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
useHead({ title: () => t('admin.overview.title') })

const state = useDemoViewState()
const { verifications, documents, matches, imports, auditLog } = useAdminData()

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const oldest = (dates: string[]) => (dates.length ? dates.reduce((a, b) => (a < b ? a : b)) : null)

type QueueTile = {
  id: string
  label: string
  value: number | null
  hint: string
  icon: IconName
  tone: StatusTone
  to: string
}

const tile = (id: string, to: string, icon: IconName, count: number, oldestDate: string | null): QueueTile => {
  const known = state.value !== 'error'
  const shown = state.value === 'empty' ? 0 : count
  return {
    id,
    to,
    icon,
    label: t(`admin.overview.queues.${id}`),
    value: known ? shown : null,
    tone: known && shown === 0 ? 'success' : 'warn',
    hint: !known
      ? t('admin.overview.unknownHint')
      : shown === 0 || !oldestDate
        ? t('admin.overview.emptyHint')
        : t('admin.overview.oldest', { date: formatDay(oldestDate) }),
  }
}

const tiles = computed<QueueTile[]>(() => {
  const pending = verifications.value.filter(item => item.status === 'PENDING')
  const unchecked = documents.value.filter(item => item.verification.status === 'NOT_CHECKED')
  const open = matches.value.filter(item => !item.decision)
  const attention = imports.value.filter(importNeedsAttention)
  return [
    tile('verifications', '/admin/verifications', 'shield', pending.length, oldest(pending.map(item => item.submittedAt))),
    tile('documents', '/admin/documents', 'file', unchecked.length, oldest(unchecked.map(item => item.uploadedAt))),
    tile('matches', '/admin/matching', 'compare', open.length, oldest(open.map(item => item.receivedAt))),
    tile('imports', '/admin/imports', 'upload', attention.length, oldest(attention.map(item => item.createdAt))),
  ]
})

const allClear = computed(() => state.value !== 'error' && tiles.value.every(item => item.value === 0))
const recent = computed(() => (state.value === 'empty' ? [] : auditLog.value.slice(0, 5)))
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.overview.eyebrow')"
      :title="t('admin.overview.title')"
      :description="t('admin.overview.description')"
    />

    <div class="flex flex-col gap-8">
      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="t('admin.common.errorTitle')"
      >
        {{ t('admin.overview.errorText') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('admin.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <section
        aria-labelledby="queues-heading"
        class="flex flex-col gap-4"
      >
        <h2
          id="queues-heading"
          class="text-lg font-semibold text-ink"
        >
          {{ t('admin.overview.queuesTitle') }}
        </h2>
        <OAlert
          v-if="allClear"
          tone="success"
        >
          {{ t('admin.overview.allClear') }}
        </OAlert>

        <div
          v-if="state === 'loading'"
          class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @5xl:grid-cols-4"
          aria-busy="true"
        >
          <OSkeleton
            v-for="index in 4"
            :key="index"
            shape="block"
            height="8.5rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>
        <ul
          v-else
          class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @5xl:grid-cols-4"
        >
          <li
            v-for="item in tiles"
            :key="item.id"
            class="min-w-0"
          >
            <OStatCard
              :label="item.label"
              :value="item.value"
              :hint="item.hint"
              :icon="item.icon"
              :tone="item.tone"
              :to="item.to"
              class="h-full"
            />
          </li>
        </ul>
      </section>

      <section
        aria-labelledby="recent-heading"
        class="grid grid-cols-1 gap-6 @5xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]"
      >
        <OCard class="min-w-0">
          <template #header>
            <h2
              id="recent-heading"
              class="text-lg font-semibold text-ink"
            >
              {{ t('admin.overview.recentTitle') }}
            </h2>
            <OButton
              to="/admin/audit"
              variant="ghost"
              size="sm"
              icon-right="arrow"
            >
              {{ t('admin.overview.allActions') }}
            </OButton>
          </template>

          <div
            v-if="state === 'loading'"
            class="flex flex-col gap-3"
            aria-busy="true"
          >
            <OSkeleton
              v-for="index in 4"
              :key="index"
              height="2.5rem"
              shape="block"
            />
          </div>
          <OEmptyState
            v-else-if="recent.length === 0"
            kind="no-data"
            :title="t('admin.overview.recentEmptyTitle')"
            :description="t('admin.overview.recentEmptyText')"
          />
          <ul
            v-else
            class="flex flex-col divide-y divide-line"
          >
            <li
              v-for="entry in recent"
              :key="entry.id"
              class="flex items-start gap-3 py-3 first:pt-0 last:pb-0"
            >
              <OAvatar :name="entry.actor.displayName" />
              <div class="min-w-0 flex-1">
                <p class="text-sm font-medium wrap-break-word text-ink">
                  {{ t(`admin.audit.actions.${entry.action}`) }}
                  <span class="font-normal text-muted">· {{ entry.entityLabel }}</span>
                </p>
                <p class="mt-0.5 text-xs text-muted">
                  {{ t('admin.common.byWhen', { name: entry.actor.displayName, date: formatStamp(entry.at) }) }}
                </p>
              </div>
            </li>
          </ul>
          <p class="text-xs text-muted">
            {{ t('admin.overview.auditNote') }}
          </p>
        </OCard>

        <div class="flex min-w-0 flex-col gap-4">
          <OPrivacyNote variant="contacts">
            {{ t('admin.overview.privacy') }}
          </OPrivacyNote>
          <OCard variant="mint">
            <h2 class="text-sm font-semibold text-ink">
              {{ t('admin.overview.rulesTitle') }}
            </h2>
            <ul class="flex list-disc flex-col gap-1.5 pl-4 text-sm text-ink">
              <li>{{ t('admin.overview.rules.source') }}</li>
              <li>{{ t('admin.overview.rules.unknown') }}</li>
              <li>{{ t('admin.overview.rules.merge') }}</li>
            </ul>
          </OCard>
        </div>
      </section>
    </div>
  </div>
</template>
