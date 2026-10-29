<script setup lang="ts">
import {
  compareTotals,
  type ComparisonOption,
  type InfeasibleReason,
  type PurchaseLine,
  type SupplierPart,
} from '~/utils/purchase-view'
import type { MoneyValue } from '~/utils/format'

/**
 * Synthetic QA example T-06 (MVP_USER_STORIES §12): need 20 л of the same milk, overbuy allowed,
 * one supplier at most. These are test numbers, not real offers.
 */
const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })

const milkLine = (id: string, packs: number, packSize: number, packPrice: number): PurchaseLine => ({
  id,
  product: 'Молоко 3,2%',
  packLabel: `${packSize} × 1 л`,
  packSize,
  unit: 'l',
  packs,
  packPrice: kzt(packPrice),
  needed: 20,
})

const partA: SupplierPart = {
  supplierId: 'a',
  supplierName: 'Поставщик A (синтетический)',
  lines: [milkLine('milk-a', 2, 12, 7200)],
  delivery: { status: 'known', amount: kzt(2500) },
}
const partB: SupplierPart = {
  supplierId: 'b',
  supplierName: 'Поставщик B (синтетический)',
  lines: [milkLine('milk-b', 4, 6, 3900)],
  delivery: { status: 'free_confirmed' },
}

// A: the user limited the calculation to supplier A. B: the lowest confirmed full cost among both.
const optionA: ComparisonOption = { id: 'a', name: 'A', strategy: 'selected_suppliers_only', completeness: 'complete', parts: [partA] }
const optionB: ComparisonOption = { id: 'b', name: 'B', strategy: 'lowest_confirmed_cost', completeness: 'complete', parts: [partB] }

// Variation 1: delivery of B is unknown.
const optionBUnknownDelivery: ComparisonOption = {
  ...optionB,
  id: 'b-unknown',
  completeness: 'partial',
  parts: [{ ...partB, delivery: { status: 'needs_clarification' } }],
}

// Variation 2: overbuy is forbidden, so 20 л cannot be assembled from 12 л and 6 л packs.
const infeasibleReasons: InfeasibleReason[] = [
  {
    id: 'packs',
    text: 'Перепокупка запрещена, а фасовки только 12 × 1 л и 6 × 1 л: ровно 20 л из них не набрать.',
    constraint: { key: 'overbuy', label: 'перепокупка' },
  },
  {
    id: 'nearest',
    text: 'Ближайший объём, который можно купить, — 24 л. Это на 4 л больше потребности, а лишний объём вы не разрешали.',
    constraint: { key: 'overbuy', label: 'перепокупка' },
  },
]

const baseline = ref('a')
const baselineChoices = [
  { value: 'none', label: 'Нет' },
  { value: 'a', label: 'A' },
  { value: 'b', label: 'B' },
]
const baselineOption = computed(() => [optionA, optionB].find(option => option.id === baseline.value))
const differenceFor = (option: ComparisonOption) =>
  baselineOption.value ? compareTotals(option, baselineOption.value) : null

const selectedId = ref<string | null>(null)
const selectedUnknownId = ref<string | null>(null)

const requestedConstraint = ref<string | null>(null)
const editConstraints = (constraint?: string) => {
  requestedConstraint.value = constraint ?? 'all'
}
</script>

<template>
  <ShowcaseSection
    id="comparison"
    title="Сравнение допустимых вариантов"
    stories="C-07 · T-06"
    description="Стоимость товаров, доставка и известный итог показаны раздельно. Разница считается только с явно выбранным вариантом и только по подтверждённому итогу."
  >
    <OAlert
      tone="info"
      title="Синтетический QA-пример T-06"
    >
      Потребность: 20 л одного и того же молока, перепокупка разрешена, не больше одного поставщика.
      Числа проверяют логику расчёта и не являются реальными предложениями.
    </OAlert>

    <div class="flex min-w-0 flex-col gap-3">
      <h3 class="flex flex-wrap items-center gap-2 text-sm font-semibold text-ink">
        Перепокупка разрешена
        <OBadge tone="neutral">
          синтетический QA-пример
        </OBadge>
      </h3>
      <div class="flex flex-wrap items-center gap-x-3 gap-y-2">
        <span class="text-xs font-semibold text-muted">Сравнить с вариантом</span>
        <OSegmented
          v-model="baseline"
          :options="baselineChoices"
          label="Вариант для сравнения"
        />
      </div>
      <div class="grid grid-cols-1 gap-4 md:grid-cols-2">
        <OComparisonOption
          :option="optionA"
          :selected="selectedId === optionA.id"
          :difference="differenceFor(optionA)"
          @select="selectedId = $event"
        />
        <OComparisonOption
          :option="optionB"
          :selected="selectedId === optionB.id"
          :difference="differenceFor(optionB)"
          @select="selectedId = $event"
        />
      </div>
      <p class="text-xs leading-relaxed text-muted">
        Литр у A дешевле (600 ₸ против 650 ₸), но по полному итогу с доставкой B дешевле на 1 300 ₸.
        В обоих вариантах покупается 24 л вместо 20 л — перепокупка 4 л видна в каждой карточке.
        Без выбранного варианта для сравнения разница не показывается, слова «экономия» нет.
      </p>
      <p
        class="text-sm text-muted"
        role="status"
      >
        {{ selectedId ? `Выбран вариант ${selectedId === 'a' ? 'A' : 'B'} (демо). Поставщику ничего не отправлено.` : 'Вариант не выбран.' }}
      </p>
    </div>

    <div class="flex min-w-0 flex-col gap-3">
      <h3 class="flex flex-wrap items-center gap-2 text-sm font-semibold text-ink">
        Изменение 1: доставка B неизвестна
        <OBadge tone="neutral">
          синтетический QA-пример
        </OBadge>
      </h3>
      <div class="grid grid-cols-1 gap-4 md:grid-cols-2">
        <OComparisonOption
          :option="optionA"
          :selected="selectedUnknownId === optionA.id"
          @select="selectedUnknownId = $event"
        />
        <OComparisonOption
          :option="optionBUnknownDelivery"
          :selected="selectedUnknownId === optionBUnknownDelivery.id"
          @select="selectedUnknownId = $event"
        />
      </div>
      <p class="text-xs leading-relaxed text-muted">
        15 600 ₸ у варианта B — известная стоимость товаров, а не подтверждённый полный итог.
        Неизвестная доставка не считается нулевой или бесплатной, вариант остаётся предварительным,
        и с A его по итогу не сравнивают.
      </p>
    </div>

    <div class="flex min-w-0 flex-col gap-3">
      <h3 class="flex flex-wrap items-center gap-2 text-sm font-semibold text-ink">
        Изменение 2: перепокупка запрещена
        <OBadge tone="neutral">
          синтетический QA-пример
        </OBadge>
      </h3>
      <OInfeasibleResult
        :reasons="infeasibleReasons"
        :applied-constraints="['Нужно 20 л молока 3,2%', 'Перепокупка запрещена', 'Не больше одного поставщика']"
        @edit-constraints="editConstraints"
      />
      <p
        class="text-sm text-muted"
        role="status"
      >
        {{ requestedConstraint ? `Открыто редактирование ограничений (демо)${requestedConstraint === 'all' ? '' : `: ${requestedConstraint}`}. Ограничения не менялись.` : 'Ограничения не менялись.' }}
      </p>
    </div>
  </ShowcaseSection>
</template>
