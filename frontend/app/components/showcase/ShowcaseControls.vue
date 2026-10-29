<script setup lang="ts">
import type { RadioOption } from '~/utils/forms'

const accepted = ref<boolean | 'indeterminate'>(false)
const partial = ref<boolean | 'indeterminate'>('indeterminate')
const strategy = ref<string | null>('cost')
const allowAnalogs = ref(false)
const allowOverbuy = ref(false)
const quantity = ref<number | null>(20)

const strategies: RadioOption[] = [
  { value: 'cost', label: 'Ниже подтверждённая стоимость', description: 'Сравниваем только подтверждённые полные суммы.' },
  { value: 'few', label: 'Меньше поставщиков', description: 'Предпочитаем меньше доставок, даже если сумма выше.' },
  { value: 'selected', label: 'Только выбранные поставщики', description: 'Остальные предложения не участвуют в расчёте.' },
]
</script>

<template>
  <ShowcaseSection
    id="controls"
    title="Выбор и переключатели"
    stories="C-06 · C-08"
    description="Согласие на аналоги и перепокупку всегда явное: переключатели выключены по умолчанию."
  >
    <div class="grid gap-6 md:grid-cols-2">
      <div class="flex flex-col gap-4">
        <OCheckbox
          v-model="accepted"
          label="Зафиксировать бренд"
          description="Предложения с другим брендом не подменяют выбранный товар."
        />
        <OCheckbox
          v-model="partial"
          label="Выбраны не все поставщики (промежуточное состояние)"
        />
        <OCheckbox
          label="Недоступный вариант"
          disabled
        />
      </div>
      <ORadioGroup
        v-model="strategy"
        label="Стратегия закупки"
        :options="strategies"
      />
    </div>

    <div class="flex flex-col gap-4 rounded-field border border-line bg-canvas p-4">
      <OSwitch
        v-model="allowAnalogs"
        label="Разрешить аналоги"
        description="Согласие явное: без включения заменять бренд или товар нельзя."
      />
      <OSwitch
        v-model="allowOverbuy"
        label="Разрешить перепокупку из-за упаковки"
        description="Согласие явное: покажем лишний объём и его стоимость до подтверждения."
      />
      <p class="text-xs text-muted">
        Аналоги: {{ allowAnalogs ? 'разрешены' : 'не разрешены' }} · перепокупка: {{ allowOverbuy ? 'разрешена' : 'не разрешена' }}
      </p>
    </div>

    <div class="flex flex-col gap-2">
      <OQuantityInput
        v-model="quantity"
        label="Нужно купить"
        unit="l"
        :step="0.5"
        :max-fraction-digits="1"
        hint="Шаг 0,5 л. Очистите поле — значение станет «не указано», а не 0."
      />
      <p class="text-xs text-muted">
        Значение: {{ quantity === null ? 'не указано' : quantity }}
      </p>
    </div>
  </ShowcaseSection>
</template>
