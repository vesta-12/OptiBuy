<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { FORM_RENDER_PROBE } from '~/utils/forms'

/** Local calendar day as YYYY-MM-DD (the value format of <input type="date">). */
const todayIso = () => new Date().toLocaleDateString('sv-SE')

const schema = z.object({
  deliveryAddress: z.string().trim().min(1, 'Укажите адрес доставки'),
  deliveryDate: z.string()
    .min(1, 'Укажите дату доставки')
    .refine(value => value === '' || value >= todayIso(), 'Дата доставки не может быть в прошлом'),
  maxSuppliers: z.number().int('Укажите целое число').min(1, 'От 1 до 10').max(10, 'От 1 до 10').nullable(),
  allowAnalogs: z.boolean(),
  allowOverbuy: z.boolean(),
  quantity: z.number().nullable().refine(value => value !== null && value > 0, 'Укажите количество больше нуля'),
  comment: z.string().max(500, 'Не больше 500 символов'),
})

// Consent-type options start OFF (C-06): analogs and overbuy are never assumed.
const defaultValues = {
  deliveryAddress: '',
  deliveryDate: '',
  maxSuppliers: null as number | null,
  allowAnalogs: false,
  allowOverbuy: false,
  quantity: 20 as number | null,
  comment: '',
}

const result = ref<string | null>(null)

const form = useForm({
  defaultValues,
  validators: { onBlur: schema, onSubmit: schema },
  // Lets the button stay active so an incomplete form can be submitted to reveal every error.
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    // Imitates a request so the submit buttons' automatic loading state is visible.
    await new Promise(resolve => setTimeout(resolve, 1200))
    result.value = JSON.stringify(value, null, 2)
  },
})

const showServerError = () => applyServerErrors(form, {
  status: 400,
  code: 'VALIDATION_FAILED',
  errors: [{ field: 'deliveryAddress', message: 'Адрес вне зоны доставки (пример ответа сервера)' }],
})

const reset = () => {
  form.reset()
  result.value = null
}

// Dev-only proof of narrow subscriptions: each <OFormField> reports its own re-renders.
const renders = reactive<Record<string, number>>({})
provide(FORM_RENDER_PROBE, (fieldName) => {
  renders[fieldName] = (renders[fieldName] ?? 0) + 1
})
const rendersOf = (fieldName: string) => renders[fieldName] ?? 0
const badgeClass = 'pointer-events-none absolute top-0 right-0 text-xs text-muted tabular-nums'
</script>

<template>
  <ShowcaseSection
    id="forms"
    title="Формы (TanStack Form + Zod)"
    stories="C-06"
    description="Демо «Ограничения закупки»: схема Zod, ошибка после ухода из поля или попытки отправки, ошибки сервера по полям. Данные никуда не отправляются."
  >
    <div class="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,18rem)]">
      <OForm
        id="showcase-constraints-form"
        :form="form"
      >
        <div class="relative">
          <OFormInput
            name="deliveryAddress"
            label="Адрес доставки"
            required
            icon-left="pin"
            placeholder="Город, улица, дом"
            autocomplete="street-address"
          />
          <span
            :class="badgeClass"
            aria-hidden="true"
          >перерисовок: {{ rendersOf('deliveryAddress') }}</span>
        </div>
        <div class="grid gap-4 sm:grid-cols-2">
          <div class="relative">
            <OFormInput
              name="deliveryDate"
              label="Дата доставки"
              type="date"
              required
            />
            <span
              :class="badgeClass"
              aria-hidden="true"
            >перерисовок: {{ rendersOf('deliveryDate') }}</span>
          </div>
          <div class="relative">
            <OFormInput
              name="maxSuppliers"
              label="Не больше поставщиков"
              hint="От 1 до 10, необязательно."
              type="number"
              :min="1"
              :max="10"
              inputmode="numeric"
            />
            <span
              :class="badgeClass"
              aria-hidden="true"
            >перерисовок: {{ rendersOf('maxSuppliers') }}</span>
          </div>
        </div>
        <div class="relative">
          <OFormQuantity
            name="quantity"
            label="Количество"
            unit="l"
            :step="0.5"
            :max-fraction-digits="1"
            required
          />
          <span
            :class="badgeClass"
            aria-hidden="true"
          >перерисовок: {{ rendersOf('quantity') }}</span>
        </div>
        <div class="relative flex flex-col gap-4 rounded-field border border-line bg-canvas p-4 pr-32">
          <OFormSwitch
            name="allowAnalogs"
            label="Разрешить аналоги"
            description="Согласие явное: без включения заменять бренд или товар нельзя."
          />
          <OFormSwitch
            name="allowOverbuy"
            label="Разрешить перепокупку из-за упаковки"
            description="Согласие явное: покажем лишний объём и его стоимость до подтверждения."
          />
          <span
            :class="[badgeClass, 'top-4 right-4 text-end']"
            aria-hidden="true"
          >аналоги: {{ rendersOf('allowAnalogs') }}<br>перепокупка: {{ rendersOf('allowOverbuy') }}</span>
        </div>
        <div class="relative">
          <OFormTextarea
            name="comment"
            label="Комментарий"
            hint="Необязательно."
            :maxlength="500"
            counter
          />
          <span
            :class="badgeClass"
            aria-hidden="true"
          >перерисовок: {{ rendersOf('comment') }}</span>
        </div>
        <div class="flex flex-wrap items-center gap-3">
          <OFormSubmit>Сохранить ограничения</OFormSubmit>
          <OButton
            type="submit"
            form="showcase-constraints-form"
            variant="tonal"
          >
            Сохранить (кнопка связана через form="id")
          </OButton>
          <OButton
            variant="secondary"
            @click="showServerError"
          >
            Показать ошибку сервера
          </OButton>
          <OButton
            variant="ghost"
            @click="reset"
          >
            Сбросить
          </OButton>
        </div>
      </OForm>

      <div class="flex flex-col gap-3">
        <div
          class="rounded-field border border-line bg-canvas p-4"
          aria-live="polite"
        >
          <h3 class="text-sm font-semibold text-ink">
            Результат отправки
          </h3>
          <p
            v-if="result === null"
            class="mt-2 text-xs text-muted"
          >
            Пока ничего не отправлено. Это демо без API.
          </p>
          <pre
            v-else
            class="mt-2 overflow-x-auto text-xs text-ink"
          >{{ result }}</pre>
        </div>
        <p class="text-xs text-muted">
          Счётчики справа от подписей: каждое поле считает собственные перерисовки. Печатайте в одном поле — остальные цифры не растут.
        </p>
      </div>
    </div>
  </ShowcaseSection>
</template>
