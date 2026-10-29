<script setup lang="ts">
import type { MoneyValue } from '~/utils/format'
import type { PurchaseLine, SupplierPart } from '~/utils/purchase-view'

/** All numbers are synthetic demo data (T-06 and T-02 style), not real offers. */
const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })

const line = (
  id: string,
  product: string,
  unit: PurchaseLine['unit'],
  packLabel: string,
  packSize: number,
  packs: number,
  packPrice: number | null,
  needed: number,
): PurchaseLine => ({ id, product, unit, packLabel, packSize, packs, packPrice: packPrice === null ? null : kzt(packPrice), needed })

// 1. T-06, supplier B: every part is known, delivery is explicitly confirmed free.
const confirmedParts: SupplierPart[] = [{
  supplierId: 'b',
  supplierName: 'Поставщик B',
  lines: [line('milk', 'Молоко 3,2%', 'l', '6 × 1 л', 6, 4, 3900, 20)],
  delivery: { status: 'free_confirmed' },
}]

// 2. T-02: prices are known, delivery of A is not, one price is missing, two positions have no offer.
const incompleteParts: SupplierPart[] = [
  {
    supplierId: 'a',
    supplierName: 'Поставщик A',
    lines: [
      line('milk', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7200, 20),
      line('coffee', 'Кофе в зёрнах', 'kg', '1 кг', 1, 5, 9800, 5),
    ],
    delivery: { status: 'needs_clarification' },
  },
  {
    supplierId: 'b',
    supplierName: 'Поставщик B',
    lines: [line('syrup', 'Сироп ванильный', 'l', '6 × 1 л', 6, 1, null, 3)],
    delivery: { status: 'known', amount: kzt(1500) },
  },
]

// 3. T-04: the supplier reported another delivery price; the old terms stay until recalculation.
const staleParts: SupplierPart[] = [{
  supplierId: 'a',
  supplierName: 'Поставщик A',
  lines: [line('milk', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7200, 20)],
  delivery: { status: 'known', amount: kzt(2500) },
}]

const message = ref('')
</script>

<template>
  <ShowcaseSection
    id="basket"
    title="Итог закупки и неполные данные"
    stories="C-07 · T-02"
    description="Товары, доставка по каждому поставщику и итог. Неизвестное не превращается в 0 ₸, а известная сумма не выдаётся за подтверждённый итог."
  >
    <OAlert
      tone="info"
      title="Синтетические демоданные"
    >
      Суммы ниже — примеры в духе T-06 и T-02, не реальные предложения поставщиков.
    </OAlert>

    <div class="grid grid-cols-1 gap-6 lg:grid-cols-3">
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Всё известно (T-06, вариант B)
        </h3>
        <OBasketSummary
          :parts="confirmedParts"
          purchase-status="calculated"
        >
          <template #action>
            <OButton
              icon-right="arrow"
              @click="message = 'Запросы подготовлены (демо). Ничего не отправлено.'"
            >
              Подготовить запросы
            </OButton>
          </template>
        </OBasketSummary>
        <p class="text-xs leading-relaxed text-muted">
          Бесплатная доставка показана только потому, что она явно подтверждена. Полный итог подтверждён.
        </p>
      </div>

      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Неполные сведения (T-02)
        </h3>
        <OBasketSummary
          :parts="incompleteParts"
          purchase-status="calculated"
          :unclosed-count="2"
        >
          <template #action>
            <OButton
              icon-right="arrow"
              @click="message = 'Запросы подготовлены (демо). Неизвестные условия вошли в вопросы поставщикам.'"
            >
              Подготовить запросы
            </OButton>
          </template>
        </OBasketSummary>
        <p class="text-xs leading-relaxed text-muted">
          Доставка A не уточнена, у одной позиции нет цены, две позиции без предложения не входят в итог.
          Известная сумма показана отдельно, а неизвестные условия попадут в запрос.
        </p>
      </div>

      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          После изменений (T-04)
        </h3>
        <OBasketSummary
          :parts="staleParts"
          purchase-status="recalculation_required"
        >
          <template #action>
            <OButton
              icon-left="refresh"
              @click="message = 'Пересчёт запрошен (демо).'"
            >
              Пересчитать закупку
            </OButton>
          </template>
        </OBasketSummary>
        <p class="text-xs leading-relaxed text-muted">
          Поставщик A сообщил другую цену доставки, пользователь внёс её. Прежние условия сохранены,
          публичный прайс не менялся, итог не остаётся прежним до пересчёта.
        </p>
      </div>
    </div>

    <p
      class="text-sm text-muted"
      role="status"
    >
      {{ message || 'Действие не выполнялось.' }}
    </p>
  </ShowcaseSection>
</template>
