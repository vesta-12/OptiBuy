<script setup lang="ts">
import type { SelectOption } from '~/utils/forms'

const name = ref('')
const withHint = ref('Кафе № 1')
const withError = ref('')
const disabledValue = ref('Кафе № 1')
const volume = ref<string | number | null>(20)
const search = ref('')
const comment = ref('')
const unit = ref<string | null>('l')

const unitOptions: SelectOption[] = [
  { value: 'l', label: 'л' },
  { value: 'kg', label: 'кг' },
  { value: 'pcs', label: 'шт' },
]
</script>

<template>
  <ShowcaseSection
    id="fields"
    title="Поля, единицы и валидация"
    stories="C-01 · C-06"
    description="Поля с подписью, подсказкой и ошибкой связаны через id и aria-describedby; ошибка объявляется скринридером без перехвата фокуса."
  >
    <div class="grid gap-4 md:grid-cols-2">
      <OInput
        v-model="name"
        label="Название точки"
        placeholder="Например, Кафе № 1"
        autocomplete="off"
      />
      <OInput
        v-model="withHint"
        label="С подсказкой и сбросом"
        hint="Название увидят поставщики в запросе."
        clearable
      />
      <OInput
        v-model="withError"
        label="С ошибкой"
        placeholder="Обязательное поле"
        required
        error="Укажите название точки."
      />
      <OInput
        v-model="disabledValue"
        label="Недоступное"
        disabled
      />
      <OInput
        v-model="volume"
        label="С единицей"
        type="number"
        suffix="л"
        hint="Пусто остаётся пустым, а не нулём."
      />
      <OInput
        v-model="search"
        label="С иконкой"
        icon-left="search"
        placeholder="Товар или поставщик"
        clearable
      />
    </div>
    <div class="grid gap-4 md:grid-cols-2">
      <OTextarea
        v-model="comment"
        label="Комментарий к закупке"
        hint="Необязательно."
        placeholder="Например, привезти до открытия"
        :maxlength="500"
        counter
      />
      <OSelect
        v-model="unit"
        label="Единица"
        hint="Единица измерения фиксируется явно."
        :options="unitOptions"
      />
    </div>
  </ShowcaseSection>
</template>
