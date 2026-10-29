<script setup lang="ts">
import { formatPack, planPacks, type NeedQuantity, type PackSpec } from '~/utils/catalog-view'
import { formatQuantity, type MoneyValue } from '~/utils/format'

/**
 * Pack arithmetic made visible (C-02, C-08, T-06): need → packs to buy → volume really bought
 * → surplus. Surplus is shown as «Перепокупка», never hidden; when the cafe has not allowed it,
 * the text asks for consent instead of silently ordering more (C-06: off by default).
 * Different units (л vs кг) are never converted — the user is asked to confirm (§8.4).
 * Money is optional and comes from the backend calculation: `undefined` = not shown,
 * `null` = unknown (explicit warning badge, never 0).
 */
const props = withDefaults(defineProps<{
  need: NeedQuantity
  pack: PackSpec
  overbuyAllowed?: boolean
  packPrice?: MoneyValue | null
  overbuyCost?: MoneyValue | null
}>(), {
  overbuyAllowed: false,
  packPrice: undefined,
  overbuyCost: undefined,
})

const plan = computed(() => planPacks(props.need, props.pack))
const packText = computed(() => formatPack(props.pack))
const needText = computed(() => (props.need.value === null ? '' : formatQuantity(props.need.value, props.need.unit)))

const okPlan = computed(() => (plan.value.status === 'ok' ? plan.value : null))
const overbuyText = computed(() => (okPlan.value ? formatQuantity(okPlan.value.overbuy, okPlan.value.unit) : ''))
const hasOverbuy = computed(() => (okPlan.value?.overbuy ?? 0) > 0)
</script>

<template>
  <div class="flex flex-col gap-3 text-sm">
    <dl class="flex flex-col gap-1.5">
      <div class="flex items-baseline justify-between gap-4">
        <dt class="text-muted">
          {{ $t('catalog.pack.pack') }}
        </dt>
        <dd class="font-semibold text-ink tabular-nums">
          {{ packText }}
        </dd>
      </div>
      <div
        v-if="props.packPrice !== undefined"
        class="flex items-baseline justify-between gap-4"
      >
        <dt class="text-muted">
          {{ $t('catalog.pack.packPrice') }}
        </dt>
        <dd>
          <OPrice
            :value="props.packPrice"
            basis="pack"
            size="sm"
          />
        </dd>
      </div>
      <template v-if="okPlan">
        <div class="flex items-baseline justify-between gap-4">
          <dt class="text-muted">
            {{ $t('catalog.pack.packs') }}
          </dt>
          <dd class="font-semibold text-ink tabular-nums">
            {{ okPlan.packs }}
          </dd>
        </div>
        <div class="flex items-baseline justify-between gap-4">
          <dt class="text-muted">
            {{ $t('catalog.pack.purchased') }}
          </dt>
          <dd class="font-semibold text-ink tabular-nums">
            {{ formatQuantity(okPlan.purchased, okPlan.unit) }}
          </dd>
        </div>
        <div class="flex items-baseline justify-between gap-4">
          <dt class="text-muted">
            {{ $t('catalog.pack.overbuy') }}
          </dt>
          <dd class="font-semibold text-ink tabular-nums">
            {{ hasOverbuy ? overbuyText : $t('catalog.pack.overbuyNone') }}
          </dd>
        </div>
      </template>
    </dl>

    <template v-if="okPlan && hasOverbuy">
      <OAlert
        v-if="props.overbuyAllowed"
        tone="info"
        icon="package"
      >
        {{ $t('catalog.pack.overbuyAllowed', { amount: overbuyText }) }}
      </OAlert>
      <OAlert
        v-else
        tone="warn"
        icon="package"
      >
        {{ $t('catalog.pack.overbuyNotAllowed', { amount: overbuyText }) }}
      </OAlert>
      <div
        v-if="props.overbuyCost !== undefined"
        class="flex items-baseline justify-between gap-4"
      >
        <span class="text-muted">{{ $t('catalog.pack.overbuyCost') }}</span>
        <OPrice
          :value="props.overbuyCost"
          size="sm"
        />
      </div>
    </template>

    <OAlert
      v-else-if="plan.status === 'units_differ'"
      tone="warn"
      :title="$t('catalog.pack.unitsDiffer')"
    >
      {{ $t('catalog.pack.unitsDifferDetail', { need: needText, pack: packText }) }}
    </OAlert>
    <p
      v-else-if="plan.status === 'no_need'"
      class="text-xs text-muted"
    >
      {{ $t('catalog.pack.noNeed') }}
    </p>
    <OAlert
      v-else-if="plan.status === 'invalid_pack'"
      tone="warn"
    >
      {{ $t('catalog.pack.invalidPack') }}
    </OAlert>
  </div>
</template>
