<script setup lang="ts">
import type { PurchaseSummary, SubOrderStatus } from '~/utils/api-types-purchases'
import { formatDate } from '~/utils/format'
import { confirmedOf, REQUEST_STATUS_ORDER, toViewStatus } from '~/utils/purchase-model'

/**
 * A purchase in the history or in «Сохранённые» (C-04, C-11, C-12, D-33). One supplier's confirmation
 * never makes the whole purchase «confirmed»: the card shows «N из M подтвердили» and one status per
 * kind. In `saved` mode the title is the user's own and «Переименовать» / «Убрать из сохранённых» are
 * offered. «Повторить» puts the lines into the cart at current prices — the old prices are not carried over.
 */
const props = withDefaults(defineProps<{
  purchase: PurchaseSummary
  mode?: 'history' | 'saved'
  canEdit?: boolean
  repeating?: boolean
}>(), { mode: 'history', canEdit: true, repeating: false })

const emit = defineEmits<{ repeat: [], rename: [], unsave: [] }>()

const { t } = useI18n()
const titleId = useId()

const title = computed(() => props.mode === 'saved' && props.purchase.saved
  ? props.purchase.saved.title
  : t('purchasePages.list.card.title', { date: formatDate(props.purchase.createdAt) }))
const progress = computed(() => confirmedOf(props.purchase.statusCounts))
const visibleStatuses = computed<SubOrderStatus[]>(() => REQUEST_STATUS_ORDER.filter(status => props.purchase.statusCounts[status] > 0))
</script>

<template>
  <OCard
    as="article"
    class="w-full"
    :aria-labelledby="titleId"
  >
    <template #header>
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold wrap-break-word text-ink"
        >
          {{ title }}
        </h3>
        <p class="mt-0.5 text-xs text-muted">
          <template v-if="props.mode === 'saved' && props.purchase.saved">
            {{ $t('purchasePages.saved.savedAt', { date: formatDate(props.purchase.saved.savedAt) }) }} ·
          </template>
          {{ props.purchase.branch.name }}
          <template v-if="props.mode === 'history' && props.purchase.desiredDeliveryDate">
            · {{ $t('purchasePages.list.card.delivery', { date: formatDate(`${props.purchase.desiredDeliveryDate}T12:00:00`) }) }}
          </template>
        </p>
      </div>
      <OBadge
        v-if="props.mode === 'history' && props.purchase.saved"
        tone="info"
        icon="bookmark"
      >
        {{ $t('purchasePages.saved.badge') }}
      </OBadge>
    </template>

    <p class="text-sm wrap-break-word text-ink">
      <span class="text-xs font-semibold tracking-wide text-muted uppercase">{{ $t('purchasePages.list.card.suppliers') }}</span>
      <span class="block">{{ props.purchase.supplierNames.join(', ') }}</span>
    </p>

    <p class="flex flex-wrap items-baseline gap-x-3 gap-y-1 text-sm">
      <span class="text-muted">{{ $t('purchasePages.list.card.lines', { count: props.purchase.linesCount }) }}</span>
      <span class="flex flex-wrap items-baseline gap-x-2">
        <span class="text-muted">{{ props.purchase.total ? $t('purchasePages.list.card.total') : $t('money.knownTotal') }}:</span>
        <OPrice
          :value="props.purchase.total ?? props.purchase.totalKnown"
          size="sm"
        />
        <OBadge
          v-if="!props.purchase.total"
          tone="warn"
          icon="circlealert"
          size="sm"
        >
          {{ $t('money.unconfirmedTotal') }}
        </OBadge>
      </span>
    </p>

    <section
      v-if="props.mode === 'history'"
      class="flex flex-col gap-2"
    >
      <p class="text-sm font-semibold text-ink">
        {{ $t('purchasePages.list.card.confirmedOf', { confirmed: progress.confirmed, total: progress.total }) }}
      </p>
      <ul class="flex flex-wrap gap-x-4 gap-y-2">
        <li
          v-for="status in visibleStatuses"
          :key="status"
          class="flex items-center gap-1.5"
        >
          <span class="font-display text-base font-semibold text-ink tabular-nums">{{ props.purchase.statusCounts[status] }}</span>
          <ODataStatus
            kind="request"
            :value="toViewStatus(status)"
            size="sm"
          />
        </li>
      </ul>
      <p class="text-xs leading-relaxed text-muted">
        {{ $t('purchasePages.list.card.note') }}
      </p>
    </section>

    <template #footer>
      <div class="flex flex-wrap items-center gap-2">
        <OButton
          :to="`/purchases/${props.purchase.id}`"
          variant="secondary"
          icon-right="arrow"
        >
          {{ $t('purchasePages.list.openPurchase') }}
        </OButton>
        <OButton
          v-if="props.canEdit"
          variant="ghost"
          icon-left="repeat"
          :disabled="props.repeating"
          :aria-label="$t('purchasePages.list.card.repeatFor', { name: title })"
          @click="emit('repeat')"
        >
          {{ $t('purchasePages.repeat.button') }}
        </OButton>
        <template v-if="props.mode === 'saved' && props.canEdit">
          <OButton
            variant="ghost"
            @click="emit('rename')"
          >
            {{ $t('purchasePages.saved.rename') }}
          </OButton>
          <OButton
            variant="ghost"
            @click="emit('unsave')"
          >
            {{ $t('purchasePages.saved.remove') }}
          </OButton>
        </template>
      </div>
      <p class="basis-full text-xs text-muted">
        {{ $t('purchasePages.list.card.repeatHint') }}
      </p>
    </template>
  </OCard>
</template>
