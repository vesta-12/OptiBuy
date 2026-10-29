<script setup lang="ts">
import { packVolume, planPacks, type PackSpec } from '~/utils/catalog-view'
import type { MoneyValue } from '~/utils/format'

/**
 * Quantity, pack and price (C-02, C-08, T-06). The numbers are the synthetic QA example
 * from T-06 (20 л, 12 × 1 л at 7 200 ₸ and 6 × 1 л at 3 900 ₸) — not real offers.
 * The money shown here is computed for the demo only; in the product the backend calculates it.
 */
const need = ref<number | null>(20)
const overbuyAllowed = ref(false)

type Option = { id: string, label: string, pack: PackSpec, packPrice: MoneyValue }

const options: Option[] = [
  { id: 'a', label: 'Предложение A (демо)', pack: { count: 12, size: 1, unit: 'l' }, packPrice: { amount: '7200', currency: 'KZT' } },
  { id: 'b', label: 'Предложение B (демо)', pack: { count: 6, size: 1, unit: 'l' }, packPrice: { amount: '3900', currency: 'KZT' } },
]

const pricePerUnit = (option: Option): MoneyValue => ({
  amount: String(Number(option.packPrice.amount) / packVolume(option.pack)),
  currency: option.packPrice.currency,
})

const overbuyCost = (option: Option): MoneyValue | undefined => {
  const plan = planPacks({ value: need.value, unit: 'l' }, option.pack)
  if (plan.status !== 'ok') {
    return undefined
  }
  return {
    amount: String(Math.round((plan.overbuy * Number(option.packPrice.amount)) / plan.packVolume)),
    currency: option.packPrice.currency,
  }
}

const mismatchPack: PackSpec = { count: 12, size: 1, unit: 'l' }
</script>

<template>
  <ShowcaseSection
    id="quantity"
    title="Количество, фасовка и цена"
    stories="C-02 · C-08"
    description="Потребность в литрах превращается в целые упаковки. Лишний объём виден и без согласия не покупается. Демоданные (числа из T-06)."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Потребность → упаковки
      </h3>
      <OQuantityInput
        v-model="need"
        unit="l"
        :min="0"
        label="Нужно купить: Молоко 3,2% (демо)"
      />
      <OSwitch
        v-model="overbuyAllowed"
        label="Разрешить перепокупку из-за упаковки"
        description="По умолчанию выключено: лишний объём без вашего согласия не покупается."
      />
      <div class="grid gap-4 md:grid-cols-2">
        <OCard
          v-for="option in options"
          :key="option.id"
          variant="plain"
          padding="sm"
        >
          <template #header>
            <p class="text-sm font-semibold text-ink">
              {{ option.label }}
            </p>
          </template>
          <OPackInfo
            :need="{ value: need, unit: 'l' }"
            :pack="option.pack"
            :overbuy-allowed="overbuyAllowed"
            :pack-price="option.packPrice"
            :overbuy-cost="overbuyCost(option)"
          />
        </OCard>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Цена за упаковку и цена за литр — разные величины
      </h3>
      <ul class="grid gap-3 md:grid-cols-2">
        <li
          v-for="option in options"
          :key="option.id"
        >
          <OStatusTile
            tone="neutral"
            icon="package"
            :title="option.label"
          >
            <span class="flex flex-wrap items-baseline gap-x-4 gap-y-1">
              <OPrice
                :value="option.packPrice"
                basis="pack"
                size="sm"
              />
              <OPrice
                :value="pricePerUnit(option)"
                basis="l"
                size="sm"
              />
            </span>
          </OStatusTile>
        </li>
      </ul>
      <p class="text-xs text-muted">
        Итог считается по купленным упаковкам, доставке и условиям поставщика — не по цене за литр. Цена без значения — это
        «Цена неизвестна», а не 0:
      </p>
      <OPrice :value="null" />
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Единицы не совпадают
      </h3>
      <div class="max-w-md">
        <OPackInfo
          :need="{ value: 5, unit: 'kg' }"
          :pack="mismatchPack"
        />
      </div>
      <p class="text-xs text-muted">
        Литры и килограммы автоматически не переводятся (правило 4 из раздела 8): расчёт ждёт подтверждения.
      </p>
    </div>
  </ShowcaseSection>
</template>
