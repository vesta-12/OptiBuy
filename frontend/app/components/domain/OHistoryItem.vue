<script setup lang="ts">
import { formatDate } from '~/utils/format'
import { confirmationProgress, type HistoryEntry } from '~/utils/purchase-view'

/**
 * Saved purchase in the history (C-04, C-11, C-12): title and date, purchase status and one
 * status per supplier request, so a partial confirmation stays visible («1 из 2 подтвердили»).
 * One supplier's confirmation never turns the whole purchase «confirmed». The stored total is the
 * one from the moment of calculation. «Повторить закупку» emits `repeat` with the entry id: it
 * creates a NEW draft, old prices and confirmations are not carried over.
 */
const props = defineProps<{
  entry: HistoryEntry
}>()

const emit = defineEmits<{ repeat: [id: string] }>()

const titleId = useId()
const repeatHintId = useId()

const progress = computed(() => confirmationProgress(props.entry.requests))
const partial = computed(() => progress.value.confirmed > 0 && progress.value.confirmed < progress.value.total)
</script>

<template>
  <OCard
    as="article"
    :aria-labelledby="titleId"
  >
    <template #header>
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold text-ink"
        >
          {{ props.entry.title }}
        </h3>
        <p class="mt-0.5 text-xs text-muted">
          <time :datetime="props.entry.date">{{ formatDate(props.entry.date) }}</time>
          <template v-if="props.entry.summary">
            · {{ props.entry.summary }}
          </template>
        </p>
      </div>
      <ODataStatus
        kind="purchase"
        :value="props.entry.status"
      />
    </template>

    <div
      v-if="props.entry.total"
      class="flex flex-col gap-1 text-sm"
    >
      <p
        v-if="props.entry.calculatedAt"
        class="text-xs text-muted"
      >
        {{ $t('purchase.history.snapshot', { date: formatDate(props.entry.calculatedAt) }) }}
      </p>
      <p class="flex flex-wrap items-baseline gap-x-2">
        <span class="text-muted">{{ props.entry.total.confirmed ? $t('purchase.basket.totalConfirmed') : $t('money.knownTotal') }}:</span>
        <OPrice
          :value="props.entry.total.amount"
          size="sm"
        />
        <OBadge
          v-if="!props.entry.total.confirmed"
          tone="warn"
          icon="circlealert"
          size="sm"
        >
          {{ $t('money.unconfirmedTotal') }}
        </OBadge>
      </p>
    </div>

    <section class="flex flex-col gap-2">
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('purchase.history.requests') }}
      </h4>
      <template v-if="props.entry.requests.length > 0">
        <p class="text-sm font-semibold text-ink">
          {{ $t('purchase.history.confirmedOf', { confirmed: progress.confirmed, total: progress.total }) }}
        </p>
        <ul class="flex flex-col gap-1.5">
          <li
            v-for="request in props.entry.requests"
            :key="request.supplierName"
            class="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-sm"
          >
            <span class="text-ink">{{ request.supplierName }}</span>
            <ODataStatus
              kind="request"
              :value="request.status"
              size="sm"
            />
          </li>
        </ul>
        <p
          v-if="partial"
          class="text-xs leading-relaxed text-muted"
        >
          {{ $t('purchase.history.partialNote') }}
        </p>
        <p class="text-xs text-muted">
          {{ $t('purchase.history.marksNote') }}
        </p>
      </template>
      <p
        v-else
        class="text-sm text-muted"
      >
        {{ $t('purchase.history.noRequests') }}
      </p>
    </section>

    <template #footer>
      <div class="flex flex-col items-start gap-1.5">
        <OButton
          variant="secondary"
          icon-left="repeat"
          :aria-describedby="repeatHintId"
          @click="emit('repeat', props.entry.id)"
        >
          {{ $t('purchase.history.repeat') }}
        </OButton>
        <p
          :id="repeatHintId"
          class="text-xs text-muted"
        >
          {{ $t('purchase.history.repeatHint') }}
        </p>
      </div>
    </template>
  </OCard>
</template>
