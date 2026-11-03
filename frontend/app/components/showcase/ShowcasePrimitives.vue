<script setup lang="ts">
import type { MenuItem } from '~/utils/menu'

/** Demo copy is synthetic. Nothing here is sent, uploaded or saved. */
const lastAction = ref<string | null>(null)
const showFinished = ref(true)

const menuItems = computed<MenuItem[]>(() => [
  { type: 'label', id: 'group-request', label: 'Запрос поставщику' },
  {
    id: 'copy',
    label: 'Скопировать текст',
    icon: 'copy',
    hint: 'Копирование не отправляет запрос',
    onSelect: () => {
      lastAction.value = 'Выбрано «Скопировать текст»'
    },
  },
  {
    id: 'whatsapp',
    label: 'Открыть WhatsApp',
    icon: 'external',
    hint: 'Статус запроса не изменится',
    onSelect: () => {
      lastAction.value = 'Выбрано «Открыть WhatsApp» (демо, ничего не открывается)'
    },
  },
  { id: 'open', label: 'Открыть витрину', icon: 'arrow', to: '/dev/ui-kit#primitives' },
  { id: 'edit', label: 'Редактировать (недоступно)', icon: 'file', disabled: true },
  { type: 'separator', id: 'sep-view' },
  {
    id: 'show-finished',
    label: 'Показывать завершённые',
    checked: showFinished.value,
    onSelect: () => {
      showFinished.value = !showFinished.value
      lastAction.value = `Показывать завершённые: ${showFinished.value ? 'да' : 'нет'}`
    },
  },
  { type: 'separator', id: 'sep-danger' },
  {
    id: 'delete',
    label: 'Удалить черновик',
    icon: 'trash',
    danger: true,
    onSelect: () => {
      lastAction.value = 'Выбрано «Удалить черновик» (демо, ничего не удалено)'
    },
  },
])

// Placeholder photo: an inline SVG data URI with hsl colours, so the demo needs no network or hex.
const demoPhotoSvg = `
  <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 4 4">
    <rect width="4" height="4" fill="hsl(184 100% 24%)"/>
    <circle cx="2" cy="1.5" r=".8" fill="hsl(70 60% 80%)"/>
    <path d="M.6 4a1.4 1.4 0 0 1 2.8 0" fill="hsl(70 60% 80%)"/>
  </svg>`
const demoPhoto = `data:image/svg+xml,${encodeURIComponent(demoPhotoSvg.trim())}`

const supplierFacts = [
  { term: 'Минимальный заказ', value: '30 000 ₸', hint: 'По данным из демо-прайса' },
  { term: 'Доставка в Алматы', value: null },
  { term: 'Срок поставки' },
  { term: 'Условия оплаты', value: 'По счёту, 3 дня' },
]

const stepperSteps = [
  { id: 'need', label: 'Потребность', description: 'Что нужно купить' },
  { id: 'suppliers', label: 'Поставщики', description: 'Кого спрашиваем' },
  { id: 'compare', label: 'Сравнение', description: 'Варианты и итог' },
  { id: 'requests', label: 'Запросы', description: 'Что отправить' },
]
const stepIndex = ref(1)
const currentStep = computed(() => stepperSteps[stepIndex.value]!.id)

const pickedNames = ref<string[]>([])
const rejectedCount = ref(0)
const onSelect = (files: File[]) => {
  pickedNames.value = files.map(file => file.name)
}
const onReject = (rejections: { file: File, reason: 'type' | 'size' }[]) => {
  rejectedCount.value = rejections.length
}
</script>

<template>
  <ShowcaseSection
    id="primitives"
    title="Новые примитивы"
    description="Меню действий, аватар, список фактов, шаги, выбор файла и плитка метрики. Неизвестное значение всегда показано словом или «—», никогда как 0."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Меню действий
      </h3>
      <div class="flex flex-wrap items-center gap-3">
        <ODropdownMenu
          :items="menuItems"
          label="Действия с запросом"
        >
          <template #trigger>
            <OButton
              variant="secondary"
              icon-left="menu"
            >
              Действия
            </OButton>
          </template>
        </ODropdownMenu>
        <ODropdownMenu
          :items="menuItems"
          label="Действия с запросом, выравнивание по левому краю"
          align="start"
        >
          <template #trigger>
            <OButton
              icon="menu"
              variant="ghost"
              label="Другие действия"
            />
          </template>
        </ODropdownMenu>
        <p
          class="text-xs text-muted"
          aria-live="polite"
        >
          {{ lastAction ?? 'Откройте меню клавишей Enter или стрелкой вниз. Esc закрывает и возвращает фокус.' }}
        </p>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Аватар
      </h3>
      <div class="flex flex-wrap items-center gap-4">
        <OAvatar
          name="Анна Ким"
          size="sm"
        />
        <OAvatar name="Анна Ким" />
        <OAvatar
          name="Анна Ким"
          size="lg"
        />
        <OAvatar name="Кафе «Лагуна»" />
        <OAvatar name="Лагуна" />
        <OAvatar
          name="Демо-пользователь"
          :src="demoPhoto"
          size="lg"
          :decorative="false"
        />
        <OAvatar name="" />
        <div class="flex items-center gap-2">
          <OAvatar name="Анна Ким" />
          <span class="text-sm text-ink">Анна Ким</span>
        </div>
      </div>
      <p class="text-xs text-muted">
        По умолчанию аватар декоративный (рядом печатается имя). Одиночный аватар получает роль картинки и подпись.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Список фактов
      </h3>
      <div class="grid gap-4 md:grid-cols-2">
        <div class="rounded-component border border-line bg-canvas p-4">
          <ODescriptionList :items="supplierFacts" />
        </div>
        <div class="rounded-component border border-line bg-canvas p-4">
          <ODescriptionList
            :items="supplierFacts"
            layout="stacked"
            unknown-text="Уточните у поставщика"
          >
            <template #value="{ item, index }">
              <OBadge
                v-if="index === 0 && item.value"
                tone="info"
              >
                {{ item.value }}
              </OBadge>
              <span
                v-else-if="item.value"
              >{{ item.value }}</span>
              <span
                v-else
                class="text-muted italic"
              >Уточните у поставщика</span>
            </template>
          </ODescriptionList>
        </div>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Шаги
      </h3>
      <OStepper
        :steps="stepperSteps"
        :current="currentStep"
      />
      <div class="flex flex-wrap gap-2">
        <OButton
          variant="secondary"
          size="sm"
          icon-left="back"
          :disabled="stepIndex === 0"
          @click="stepIndex -= 1"
        >
          Назад
        </OButton>
        <OButton
          variant="secondary"
          size="sm"
          icon-right="arrow"
          :disabled="stepIndex === stepperSteps.length - 1"
          @click="stepIndex += 1"
        >
          Далее
        </OButton>
      </div>
      <p class="text-xs text-muted">
        На телефоне шаги сворачиваются в строку «Шаг N из M» с тонкой полосой прогресса.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Выбор файла
      </h3>
      <div class="grid gap-4 md:grid-cols-2">
        <div class="flex flex-col gap-2">
          <OFileUpload
            accept=".pdf,.jpg,.jpeg,.png"
            :max-size-mb="10"
            label="Загрузите прайс-лист или счёт"
            hint="Файл виден только вам и не публикуется."
            @select="onSelect"
            @reject="onReject"
          />
          <p
            class="text-xs text-muted"
            aria-live="polite"
          >
            <template v-if="pickedNames.length">
              Выбрано: {{ pickedNames.join(', ') }}. Это демо: файл никуда не отправляется.
            </template>
            <template v-else>
              Попробуйте файл .exe или больше 10 МБ — появится понятная причина отказа.
            </template>
            <template v-if="rejectedCount">
              Отклонено файлов: {{ rejectedCount }}.
            </template>
          </p>
        </div>
        <OFileUpload
          accept=".csv,.xlsx"
          :max-size-mb="5"
          label="Импорт прайса (недоступно)"
          disabled
          multiple
        />
      </div>
      <p class="text-xs text-muted">
        Компонент только выбирает файлы, загрузку выполняет родитель. Тип и размер сервер перепроверяет по содержимому.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Плитка метрики
      </h3>
      <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <OStatCard
          label="Открытые запросы"
          :value="4"
          icon="clipboard"
          tone="info"
          hint="Ждут ответа поставщиков"
        />
        <OStatCard
          label="Подтверждено вами"
          :value="2"
          icon="checkcircle"
          tone="success"
          hint="Отмечено вручную"
        />
        <OStatCard
          label="Сумма доставки"
          :value="null"
          icon="truck"
          tone="warn"
          hint="Неизвестная доставка не считается бесплатной"
        />
        <OStatCard
          label="Мои поставщики"
          value="12"
          icon="store"
          to="/dev/ui-kit#primitives"
          hint="Открыть список"
        />
        <OStatCard
          label="Отклонено"
          :value="0"
          icon="x"
          tone="error"
        />
        <OStatCard
          label="Без иконки"
          value="30 000 ₸"
        />
      </div>
    </div>
  </ShowcaseSection>
</template>
