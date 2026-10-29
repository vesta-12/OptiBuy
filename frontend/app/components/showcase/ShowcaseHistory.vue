<script setup lang="ts">
import type { HistoryEntry } from '~/utils/purchase-view'

/**
 * Synthetic demo (example purchase «Кофейная станция» from the demo data). Request statuses are
 * the user's own marks; the stored totals belong to the moment of calculation.
 */
const entries: HistoryEntry[] = [
  {
    id: 'demo-01',
    title: 'Кофейная станция',
    date: '2026-10-28T12:00:00',
    status: 'calculated',
    summary: 'Молоко, кофе, сироп, стаканы',
    requests: [
      { supplierName: 'Поставщик А (демо)', status: 'confirmed_by_user' },
      { supplierName: 'Поставщик Б (демо)', status: 'awaiting_confirmation' },
    ],
    total: { amount: { amount: '64900', currency: 'KZT' }, confirmed: false },
    calculatedAt: '2026-10-28T12:00:00',
  },
  {
    id: 'demo-02',
    title: 'Упаковка и чистота',
    date: '2026-10-21T12:00:00',
    status: 'recalculation_required',
    summary: 'Стаканы, крышки, средство',
    requests: [
      { supplierName: 'Поставщик В (демо)', status: 'changed_by_user' },
    ],
    total: { amount: { amount: '31200', currency: 'KZT' }, confirmed: true },
    calculatedAt: '2026-10-21T12:00:00',
  },
  {
    id: 'demo-03',
    title: 'Черновик на неделю',
    date: '2026-10-29T12:00:00',
    status: 'draft',
    summary: 'Молоко, сироп',
    requests: [],
  },
]

const repeated = ref<string | null>(null)
</script>

<template>
  <ShowcaseSection
    id="history"
    title="История и отмеченный результат"
    stories="C-04 · C-11"
    description="Прошлые закупки со статусом каждого запроса. Подтверждение одного поставщика не делает всю закупку подтверждённой, а повтор создаёт новый черновик."
  >
    <OAlert
      tone="info"
      title="Синтетические демоданные"
    >
      Закупки и статусы — пример. Статусы запросов отмечены пользователем вручную; платформа не получает их от поставщиков.
    </OAlert>

    <ul class="grid grid-cols-1 gap-4 lg:grid-cols-3">
      <li
        v-for="entry in entries"
        :key="entry.id"
        class="flex min-w-0"
      >
        <OHistoryItem
          :entry="entry"
          class="w-full"
          @repeat="repeated = $event"
        />
      </li>
    </ul>

    <p
      class="text-sm text-muted"
      role="status"
    >
      {{ repeated
        ? `Из закупки «${entries.find(entry => entry.id === repeated)?.title}» создан новый черновик (демо). Старые цены и подтверждения не перенесены, исходная закупка не изменилась.`
        : 'Повтор закупки не запускался.' }}
    </p>
  </ShowcaseSection>
</template>
