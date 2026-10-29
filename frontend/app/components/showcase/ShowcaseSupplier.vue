<script setup lang="ts">
import type { SupplierSummary } from '~/utils/catalog-view'

/**
 * Supplier cards (C-09, C-05, S-01). All names, contacts and dates are synthetic demo data;
 * the phone and e-mail below are placeholders, not real contacts.
 */
type Entry = { supplier: SupplierSummary, mine: boolean }

const entries: Entry[] = [
  {
    mine: true,
    supplier: {
      id: 'a',
      name: 'Поставщик A (демо)',
      categories: ['Молочные продукты', 'Бакалея'],
      deliveryZone: 'Алматы и пригород',
      deliveryTerms: 'По будням, заказ до 16:00',
      minOrder: { amount: '10000', currency: 'KZT' },
      deliveryStatus: 'known',
      deliveryCost: { amount: '2500', currency: 'KZT' },
      contacts: [
        { channel: 'whatsapp', value: '+7 000 000-00-01' },
        { channel: 'phone', value: '+7 000 000-00-01' },
        { channel: 'email', value: 'demo-a@example.com' },
      ],
      origin: 'claimed',
      source: 'демопрайс',
      updatedAt: '2026-10-28',
    },
  },
  {
    mine: false,
    supplier: {
      id: 'b',
      name: 'Поставщик B (демо)',
      categories: ['Продукты и напитки для кафе'],
      minOrder: null,
      deliveryStatus: 'needs_clarification',
      contacts: [{ channel: 'phone', value: '+7 000 000-00-02' }],
      origin: 'found_in_sources',
      source: 'открытый сайт компании',
      updatedAt: '2026-10-15',
    },
  },
  {
    mine: false,
    supplier: {
      id: 'c',
      name: 'Поставщик C (демо)',
      categories: ['Ингредиенты', 'Упаковка'],
      deliveryZone: 'Алматы',
      deliveryTerms: 'Бесплатно при заказе от 30 000 ₸ — подтверждено поставщиком',
      minOrder: { amount: '15000', currency: 'KZT' },
      deliveryStatus: 'free_confirmed',
      contacts: [],
      origin: 'claimed',
      source: 'профиль поставщика',
      updatedAt: '2026-10-27',
    },
  },
]

const sheetOpen = ref(false)
const selected = ref<Entry | null>(null)

const openDetails = (entry: Entry) => {
  selected.value = entry
  sheetOpen.value = true
}
</script>

<template>
  <ShowcaseSection
    id="supplier"
    title="Карточка поставщика"
    stories="C-09 · S-01"
    description="Неизвестное остаётся неизвестным: нет минимума — «Минимум не указан», не 0; нет контактов — «Контакты не указаны», каналы не выдумываются. Демоданные."
  >
    <ul class="grid gap-4 md:grid-cols-2 lg:grid-cols-3">
      <li
        v-for="entry in entries"
        :key="entry.supplier.id"
      >
        <OSupplierCard
          :supplier="entry.supplier"
          :mine="entry.mine"
          heading-tag="h3"
          @open="openDetails(entry)"
        />
      </li>
    </ul>
    <p class="text-xs text-muted">
      «Мой поставщик» — выбор кафе, а не оценка надёжности. Звёзд, рейтингов и общего значка надёжности в продукте нет.
      Кнопка «Условия и документы» открывает панель с подробностями.
    </p>

    <OSheet
      v-model:open="sheetOpen"
      :title="selected?.supplier.name ?? ''"
      description="Подробности профиля. Демоданные."
    >
      <div
        v-if="selected"
        class="flex flex-col gap-4"
      >
        <dl class="grid gap-2">
          <div class="flex items-baseline justify-between gap-4">
            <dt class="text-muted">
              Профиль
            </dt>
            <dd class="text-right text-ink">
              {{ selected.supplier.origin === 'claimed' ? 'Ведёт поставщик' : 'Из открытых источников' }}
            </dd>
          </div>
          <div class="flex items-baseline justify-between gap-4">
            <dt class="text-muted">
              Минимум по товарам
            </dt>
            <dd>
              <OPrice
                :value="selected.supplier.minOrder"
                size="sm"
                unknown-label="Минимум не указан"
              />
            </dd>
          </div>
          <div class="flex items-baseline justify-between gap-4">
            <dt class="text-muted">
              Доставка
            </dt>
            <dd>
              <ODataStatus
                kind="delivery"
                :value="selected.supplier.deliveryStatus"
                size="sm"
              />
            </dd>
          </div>
        </dl>
        <div>
          <h4 class="text-sm font-semibold text-ink">
            Контакты
          </h4>
          <ul
            v-if="selected.supplier.contacts.length"
            class="mt-1 grid gap-1 text-sm"
          >
            <li
              v-for="contact in selected.supplier.contacts"
              :key="contact.channel"
              class="text-ink"
            >
              {{ $t(`catalog.supplier.channel.${contact.channel}`) }}: {{ contact.value }}
            </li>
          </ul>
          <p
            v-else
            class="mt-1 text-sm text-muted"
          >
            {{ $t('catalog.supplier.contactsNone') }}
          </p>
        </div>
        <OAlert tone="info">
          Регистрация профиля не означает проверку качества продукции. Документы поставщика смотрите отдельно: «Предоставлено» не равно «Проверено».
        </OAlert>
      </div>
      <template #footer>
        <OButton
          variant="secondary"
          @click="sheetOpen = false"
        >
          {{ $t('common.close') }}
        </OButton>
      </template>
    </OSheet>
  </ShowcaseSection>
</template>
