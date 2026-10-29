<script setup lang="ts">
import type { ImportRow } from '~/utils/purchase-view'
import type { MoneyValue } from '~/utils/format'

/** Synthetic price list: no real supplier, product names and prices are demo values. */
const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })

const rows: ImportRow[] = [
  { id: '1', line: 2, name: 'Молоко 3,2%', unit: 'l', pack: '12 × 1 л', price: kzt(7200), priceBasis: 'pack', status: 'ok' },
  { id: '2', line: 3, name: 'Кофе в зёрнах', unit: 'kg', pack: '1 кг', price: kzt(9800), priceBasis: 'unit', status: 'ok' },
  { id: '3', line: 4, name: 'Стаканы бумажные 250 мл', unit: 'pcs', pack: '20 × 50 шт', price: kzt(18500), priceBasis: 'pack', status: 'ok' },
  { id: '4', line: 5, name: 'Сливки 10%', unit: 'l', pack: '10 × 0,5 л', price: kzt(6400), priceBasis: 'pack', status: 'ok' },
  {
    id: '5',
    line: 6,
    name: 'Молоко 3,2%',
    unit: 'l',
    pack: '1 л',
    price: kzt(650),
    priceBasis: 'unit',
    status: 'warning',
    message: 'В файле «Молоко 2,5% 1 л». Ближайшее в каталоге — «Молоко 3,2%»: жирность отличается, соответствие не подтверждено.',
  },
  {
    id: '6',
    line: 7,
    name: 'Крышки для стаканов',
    unit: 'pcs',
    pack: '100 шт',
    price: kzt(1200),
    priceBasis: null,
    status: 'warning',
    message: 'Цена 1 200 ₸ может быть за коробку или за штуку — из файла не ясно. Цена за коробку не станет ценой за штуку.',
  },
  {
    id: '7',
    line: 8,
    name: 'Сироп ванильный',
    unit: 'l',
    pack: '6 × 1 л',
    price: null,
    priceBasis: null,
    status: 'error',
    message: 'В колонке цены пусто. Пропущенная цена не считается нулевой — строка не будет опубликована.',
  },
  {
    id: '8',
    line: 9,
    name: null,
    unit: null,
    pack: null,
    price: kzt(3300),
    priceBasis: 'unit',
    status: 'error',
    message: 'Название и единица не распознаны.',
  },
]

const allErrors: ImportRow[] = rows.filter(row => row.status === 'error')

const published = ref<ImportRow[] | null>(null)
const publish = (ready: ImportRow[]) => {
  published.value = ready
}

const parsingProgress = ref(40)
</script>

<template>
  <ShowcaseSection
    id="import"
    title="Импорт и проверка прайса"
    stories="S-02 · O-02"
    description="Сначала предварительный результат: товар, единица, фасовка, цена и ошибки. Публикуются только готовые строки и только после вашего подтверждения."
  >
    <OAlert
      tone="info"
      title="Синтетический прайс"
    >
      Файл не загружался: строки ниже — демо-результат распознавания. Сомнительные и неполные строки не публикуются как корректные.
    </OAlert>

    <div class="flex min-w-0 flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Предварительный результат
      </h3>
      <OImportPreview
        :rows="rows"
        @publish="publish"
      />
      <p
        class="text-sm text-muted"
        role="status"
      >
        {{ published
          ? `Подтверждена публикация ${published.length} готовых строк (демо). Строки с проверкой и ошибками не опубликованы.`
          : 'Публикация не запускалась.' }}
      </p>
    </div>

    <div class="grid grid-cols-1 gap-6 md:grid-cols-2">
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Файл разбирается
        </h3>
        <OImportPreview
          :rows="[]"
          parsing
          :progress="parsingProgress"
        />
        <div class="flex flex-wrap gap-2">
          <OButton
            size="sm"
            variant="secondary"
            @click="parsingProgress = Math.min(100, parsingProgress + 20)"
          >
            Продвинуть
          </OButton>
          <OButton
            size="sm"
            variant="ghost"
            @click="parsingProgress = 0"
          >
            Сбросить
          </OButton>
        </div>
      </div>

      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Только ошибки: публиковать нечего
        </h3>
        <OImportPreview :rows="allErrors" />
      </div>
    </div>
  </ShowcaseSection>
</template>
