<script setup lang="ts">
import type { SaleUnit } from '~/utils/api-types-procurement'

/**
 * Quantity in sale units (D-33): a stepper for whole packs and one for a weighed offer with the
 * supplier's step and minimum. At the minimum the − button becomes «Убрать» and emits 0.
 */
const pack: SaleUnit = { kind: 'PACK', label: 'Бутылка 1,5 л' }
const weight: SaleUnit = { kind: 'WEIGHT', unit: 'KG', step: '0.5', min: '1', label: 'кг' }
const packs = ref(3)
const kilos = ref(1.5)
</script>

<template>
  <ShowcaseSection
    id="quantity"
    title="Количество в единицах продажи"
    stories="C-02 · C-06"
    description="Штуки и упаковки — целые числа от 1; развес — кг или л с шагом и минимумом поставщика. На минимуме кнопка «−» убирает строку."
  >
    <div class="grid gap-6 md:grid-cols-2">
      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-semibold text-ink">
          Упаковки: Бутылка 1,5 л
        </h3>
        <OQuantityStepper
          v-model="packs"
          :sale-unit="pack"
          label="Вода"
        />
        <p class="text-xs text-muted">
          Значение: {{ packs }} (0 — убрать из корзины)
        </p>
      </div>
      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-semibold text-ink">
          Развес: кг, шаг 0,5, от 1
        </h3>
        <OQuantityStepper
          v-model="kilos"
          :sale-unit="weight"
          label="Сыр"
        />
        <p class="text-xs text-muted">
          Значение: {{ kilos }}
        </p>
      </div>
    </div>
  </ShowcaseSection>
</template>
