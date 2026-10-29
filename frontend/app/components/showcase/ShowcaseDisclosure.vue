<script setup lang="ts">
const items = [
  { value: 'delivery', title: 'Доставка не уточнена — итог не подтверждён' },
  { value: 'known', title: 'Что входит в известную сумму' },
  { value: 'next', title: 'Что нужно уточнить у поставщика' },
]
const openItem = ref<string | string[] | undefined>('delivery')

const knownSum = formatMoney({ amount: '81900', currency: 'KZT' })
const packPrice = formatMoney({ amount: '7200', currency: 'KZT' })
const literPrice = formatMoney({ amount: '600', currency: 'KZT' })
const sourceDate = formatDate('2026-10-28')
</script>

<template>
  <ShowcaseSection
    id="disclosure"
    title="Раскрытие деталей и подсказки"
    stories="C-09 · C-07"
    description="Аккордеон объясняет, почему вариант предварительный; подсказка и поповер дают контекст, не пряча главное."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Почему вариант предварительный
      </h3>
      <OAccordion
        v-model="openItem"
        :items="items"
        collapsible
      >
        <template #item-delivery>
          <p>
            Поставщик не указал стоимость доставки, поэтому мы не называем итог окончательным.
            Показываем только известную часть: {{ knownSum }}. Доставка не считается бесплатной и не считается нулём.
          </p>
          <p class="mt-3 font-semibold text-ink">
            {{ $t('money.knownTotal') }}: {{ knownSum }} · {{ $t('money.unconfirmedTotal') }}
          </p>
        </template>
        <template #item-known>
          Сумма по позициям, у которых цена известна. Позиции без цены в неё не входят и помечены отдельно.
        </template>
        <template #item-next>
          Стоимость и срок доставки, минимальный заказ и актуальность прайса. Запрос поставщику отправляете вы сами.
        </template>
      </OAccordion>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Подсказка
      </h3>
      <div class="flex flex-wrap items-center gap-3 text-sm text-ink">
        <span>{{ packPrice }} за упаковку 12 × 1 л</span>
        <span class="text-muted">·</span>
        <span>{{ literPrice }} за литр</span>
        <OTooltip text="Цена за упаковку ≠ цена за литр. Чтобы сравнивать варианты честно, смотрите цену за единицу.">
          <OButton
            icon="question"
            variant="ghost"
            size="sm"
            label="Чем цена за упаковку отличается от цены за литр"
          />
        </OTooltip>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Поповер
      </h3>
      <div>
        <OPopover title="Условия доставки">
          <template #trigger>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="truck"
            >
              Условия доставки
            </OButton>
          </template>
          <dl class="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2">
            <dt>Город</dt>
            <dd class="font-semibold text-ink">
              Алматы
            </dd>
            <dt>Стоимость</dt>
            <dd class="font-semibold text-warn">
              {{ $t('money.unknownDelivery') }}
            </dd>
            <dt>Источник</dt>
            <dd class="font-semibold text-ink">
              Предоставлено поставщиком, {{ sourceDate }}
            </dd>
          </dl>
          <p class="mt-3 text-xs">
            Демоданные. «Предоставлено» не означает «проверено».
          </p>
        </OPopover>
      </div>
    </div>
  </ShowcaseSection>
</template>
