<script setup lang="ts">
import type { MoneyValue } from '~/utils/format'
import {
  buildRequestText,
  type MarkableRequestStatus,
  type PurchaseContext,
  type PurchaseLine,
  type SupplierPart,
  type SupplierRequest,
} from '~/utils/purchase-view'
import type { RequestStatus } from '~/utils/status'

/**
 * Synthetic demo: names, phone numbers and e-mails are fake (reserved example.com, 000 numbers).
 * Every supplier gets only its own part of the purchase and never other suppliers' prices.
 */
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

const purchase: PurchaseContext = {
  cafeName: 'Кофейная станция (демо)',
  deliveryAddress: 'Алматы, адрес кафе из демо',
  // A time of day keeps the date the same in every time zone.
  desiredDate: '2026-11-03T12:00:00',
}

type Item = {
  part: SupplierPart
  request: SupplierRequest
  text: string
}

const parts: SupplierPart[] = [
  {
    supplierId: 'a',
    supplierName: 'Поставщик А (демо)',
    lines: [line('milk', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7200, 20)],
    delivery: { status: 'known', amount: kzt(2500) },
  },
  {
    supplierId: 'b',
    supplierName: 'Поставщик Б (демо)',
    lines: [
      line('coffee', 'Кофе в зёрнах', 'kg', '1 кг', 1, 5, 9800, 5),
      line('syrup', 'Сироп ванильный', 'l', '6 × 1 л', 6, 1, null, 3),
    ],
    delivery: { status: 'needs_clarification' },
    unconfirmed: ['availability'],
  },
  {
    supplierId: 'c',
    supplierName: 'Поставщик В (демо)',
    lines: [line('cups', 'Стаканы бумажные 250 мл', 'pcs', '20 × 50 шт', 1000, 1, 18500, 1000)],
    delivery: { status: 'needs_clarification' },
  },
]

const items = reactive<Item[]>([
  {
    part: parts[0]!,
    request: {
      supplierId: 'a',
      supplierName: 'Поставщик А (демо)',
      status: 'prepared',
      channels: { whatsapp: '+7 700 000-00-01', phone: '+7 700 000-00-02', email: 'demo-a@example.com' },
    },
    text: buildRequestText(parts[0]!, purchase),
  },
  {
    part: parts[1]!,
    request: {
      supplierId: 'b',
      supplierName: 'Поставщик Б (демо)',
      status: 'awaiting_confirmation',
      channels: { email: 'demo-b@example.com' },
    },
    text: buildRequestText(parts[1]!, purchase),
  },
  {
    part: parts[2]!,
    request: {
      supplierId: 'c',
      supplierName: 'Поставщик В (демо)',
      status: 'prepared',
      channels: {},
    },
    text: buildRequestText(parts[2]!, purchase),
  },
])

const log = ref('Отметок пока не было.')

const onMark = (item: Item, status: MarkableRequestStatus) => {
  item.request = { ...item.request, status, markedAt: new Date().toISOString() }
  log.value = `${item.request.supplierName}: статус изменён вашей отметкой (демо). Поставщику ничего не отправлено.`
}

const flow: RequestStatus[] = ['prepared', 'awaiting_confirmation', 'confirmed_by_user', 'changed_by_user', 'declined_by_user']
</script>

<template>
  <ShowcaseSection
    id="requests"
    title="Запрос и внешние контакты"
    stories="C-10 · C-11"
    description="Отдельный запрос каждому поставщику: только его позиции, без цен других. Контакты — только те, что есть в профиле. Статус меняют только ваши отметки."
  >
    <OAlert
      tone="info"
      title="Синтетические демоданные"
    >
      Названия, телефоны и почта выдуманы. Ссылки WhatsApp, звонка и почты откроются в новой вкладке,
      но статус запроса от этого не изменится.
    </OAlert>

    <div class="flex flex-col gap-2">
      <h3 class="text-sm font-semibold text-ink">
        Статусы запроса
      </h3>
      <ol class="flex flex-wrap items-center gap-x-2 gap-y-2">
        <li
          v-for="(status, index) in flow"
          :key="status"
          class="flex items-center gap-2"
        >
          <ODataStatus
            kind="request"
            :value="status"
          />
          <OIcon
            v-if="index < 2"
            name="chevron"
            :size="14"
            class="text-muted"
          />
        </li>
      </ol>
      <p class="text-xs leading-relaxed text-muted">
        «Запрос подготовлен» — состояние OptiBuy. Все следующие статусы отмечает пользователь:
        платформа не получает ответов из мессенджера и ничего не отправляет сама.
      </p>
    </div>

    <div class="grid grid-cols-1 gap-6 md:grid-cols-2">
      <div
        v-for="item in items"
        :key="item.request.supplierId"
        class="flex min-w-0 flex-col gap-2"
      >
        <ORequestCard
          v-model="item.text"
          :request="item.request"
          @mark="onMark(item, $event)"
        />
      </div>
    </div>

    <ul class="flex flex-col gap-1 text-xs leading-relaxed text-muted">
      <li>Поставщик А: WhatsApp, телефон и почта — доступны все три канала и «Скопировать запрос».</li>
      <li>Поставщик Б: только почта; запрос уже отмечен отправленным, ждём ответ — виден следующий шаг.</li>
      <li>Поставщик В: каналов в профиле нет — предлагается только копирование, контакты не выдумываются.</li>
    </ul>

    <p
      class="text-sm text-muted"
      role="status"
    >
      {{ log }}
    </p>
  </ShowcaseSection>
</template>
