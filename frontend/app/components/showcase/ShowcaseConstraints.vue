<script setup lang="ts">
import type { ConstraintKey, ConstraintView } from '~/utils/catalog-view'

/** Purchase constraints (C-06). Demo data only. */
const filled: ConstraintView[] = [
  { key: 'deliveryAddress', value: 'Алматы, ул. Демонстрационная, 1 (демо)' },
  { key: 'deliveryDate', value: '2026-11-05' },
  { key: 'allowedSuppliers', value: ['Поставщик A (демо)', 'Поставщик C (демо)'] },
  { key: 'maxSuppliers', value: 2 },
  { key: 'requiredAttributes', value: ['Бренд «Пример»', 'Жирность 3,2%'] },
  { key: 'analogsAllowed', value: false },
  { key: 'overbuyAllowed', value: true },
]

const partial: ConstraintView[] = [
  { key: 'deliveryAddress', value: null },
  { key: 'deliveryDate', value: null },
  { key: 'allowedSuppliers', value: null },
  { key: 'maxSuppliers', value: null },
  { key: 'requiredAttributes', value: [] },
  { key: 'analogsAllowed', value: null },
  { key: 'overbuyAllowed', value: null },
]

const { t } = useI18n()
const edited = ref<string | null>(null)
const onEdit = (key: ConstraintKey) => {
  edited.value = t(`catalog.constraints.label.${key}`)
}
</script>

<template>
  <ShowcaseSection
    id="constraints"
    title="Ограничения закупки"
    stories="C-06"
    description="Незаданное условие — «Не задано», а не угаданное значение. Адрес и дата нужны до расчёта. Аналоги и перепокупка по умолчанию не разрешены. Демоданные."
  >
    <div class="grid gap-6 md:grid-cols-2">
      <div class="flex flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Условия заданы (режим редактирования)
        </h3>
        <OConstraintList
          :constraints="filled"
          editable
          @edit="onEdit"
        />
        <p
          class="min-h-5 text-xs text-muted"
          aria-live="polite"
        >
          <template v-if="edited">
            Демо: запрошено изменение — «{{ edited }}». После изменения прежний расчёт нужно обновить.
          </template>
        </p>
      </div>
      <div class="flex flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Часть условий не задана
        </h3>
        <OConstraintList :constraints="partial" />
      </div>
    </div>
  </ShowcaseSection>
</template>
