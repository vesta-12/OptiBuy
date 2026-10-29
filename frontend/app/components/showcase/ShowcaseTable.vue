<script setup lang="ts">
import type { MoneyValue } from '~/utils/format'

type Line = {
  id: string
  product: string
  need: string
  pack: string
  packPrice: MoneyValue | null
  packs: number
}

const lines: Line[] = [
  { id: 'milk', product: 'Молоко 3,2%', need: '20 л', pack: '12 × 1 л', packPrice: { amount: '7200', currency: 'KZT' }, packs: 2 },
  { id: 'coffee', product: 'Кофе в зёрнах', need: '5 кг', pack: '1 кг', packPrice: { amount: '9800', currency: 'KZT' }, packs: 5 },
  { id: 'cups', product: 'Стаканы бумажные 250 мл', need: '1 000 шт', pack: '20 × 50 шт', packPrice: { amount: '18500', currency: 'KZT' }, packs: 1 },
  { id: 'syrup', product: 'Сироп ванильный', need: '3 л', pack: '6 × 1 л', packPrice: null, packs: 1 },
]

const columns = [
  { key: 'product', label: 'Товар' },
  { key: 'need', label: 'Потребность', class: 'whitespace-nowrap' },
  { key: 'pack', label: 'Фасовка', class: 'whitespace-nowrap' },
  { key: 'packPrice', label: 'Цена за упаковку', align: 'end' as const, class: 'whitespace-nowrap' },
  { key: 'total', label: 'Сумма', align: 'end' as const, class: 'whitespace-nowrap' },
]

const lineTotal = (line: Line): MoneyValue | null =>
  line.packPrice ? { amount: String(Number(line.packPrice.amount) * line.packs), currency: line.packPrice.currency } : null

const knownSum = computed(() => {
  const known = lines.map(lineTotal).filter((value): value is MoneyValue => value !== null)
  return formatMoney({ amount: String(known.reduce((sum, value) => sum + Number(value.amount), 0)), currency: 'KZT' })
})
const hasUnknown = lines.some(line => line.packPrice === null)
</script>

<template>
  <ShowcaseSection
    id="table"
    title="Таблица позиций"
    description="Строки закупки. Неизвестная цена — явное состояние «Цена неизвестна», а не ноль; известная сумма считается без неё."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Позиции закупки
      </h3>
      <OTable
        :columns="columns"
        :rows="lines"
        :row-key="(line: Line) => line.id"
        caption="Позиции закупки"
      >
        <template #cell-product="{ row }">
          <span class="font-semibold">{{ row.product }}</span>
        </template>
        <template #cell-packPrice="{ row }">
          <span
            v-if="formatMoney(row.packPrice) === null"
            class="inline-flex items-center gap-1.5 text-warn"
          >
            <OIcon
              name="alert"
              :size="14"
            />
            {{ $t('money.unknownPrice') }}
          </span>
          <span
            v-else
            class="tabular-nums"
          >{{ formatMoney(row.packPrice) }}</span>
        </template>
        <template #cell-total="{ row }">
          <span
            v-if="formatMoney(lineTotal(row)) === null"
            class="text-muted"
          >{{ $t('common.unknown') }}</span>
          <span
            v-else
            class="font-semibold tabular-nums"
          >{{ formatMoney(lineTotal(row)) }}</span>
        </template>
      </OTable>
      <p class="text-sm text-ink">
        <span class="text-muted">{{ $t('money.knownTotal') }}:</span>
        <span class="font-semibold tabular-nums">{{ ` ${knownSum}` }}</span>
        <span
          v-if="hasUnknown"
          class="text-warn"
        > · {{ $t('money.unconfirmedTotal') }}</span>
      </p>
    </div>

    <div class="grid grid-cols-1 gap-6 md:grid-cols-2">
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Пустая таблица
        </h3>
        <OTable
          :columns="columns"
          :rows="[]"
          :row-key="(line: Line) => line.id"
          caption="Пустая таблица позиций"
        >
          <template #empty>
            В закупке пока нет позиций. Добавьте товар из каталога.
          </template>
        </OTable>
      </div>
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Загрузка
        </h3>
        <OTable
          loading
          :loading-rows="3"
          :columns="columns"
          :rows="[]"
          :row-key="(line: Line) => line.id"
          caption="Позиции закупки загружаются"
        />
      </div>
    </div>
  </ShowcaseSection>
</template>
