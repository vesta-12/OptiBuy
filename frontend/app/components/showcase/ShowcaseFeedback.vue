<script setup lang="ts">
/** Demo copy is synthetic. Toasts here never claim an order was sent or confirmed. */
const { toast } = useToast()

const dismissibleVisible = ref(true)

const showInfoToast = () => toast({
  title: 'Черновик изменён',
  description: 'Прежний расчёт теперь требует пересчёта.',
})

const showSuccessToast = () => toast({
  tone: 'success',
  title: 'Черновик сохранён',
  description: 'Это не подтверждённый поставщиком заказ. Демосостояние.',
})

const showWarnToast = () => toast({
  tone: 'warn',
  title: 'Доставка требует уточнения',
  description: 'Неизвестная сумма не считается бесплатной.',
})

const showErrorToast = () => toast({
  tone: 'error',
  title: 'Не удалось получить предложения',
  description: 'Черновик не очищен. Проверьте соединение.',
  action: {
    label: 'Повторить',
    onClick: () => toast({ title: 'Проверка запущена', description: 'Результат появится после ответа сервера.' }),
  },
})
</script>

<template>
  <ShowcaseSection
    id="feedback"
    title="Обратная связь"
    stories="§9 · UI guide §7"
    description="Текст объясняет состояние, цвет и значок его дополняют. Ошибки и предупреждения объявляются сразу, остальное — вежливо."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Встроенные уведомления
      </h3>
      <OAlert
        tone="info"
        title="Цены загружены из демопрайса"
      >
        Дата и источник показаны рядом с каждой ценой.
      </OAlert>
      <OAlert
        tone="success"
        title="Черновик сохранён"
      >
        Это не подтверждённый поставщиком заказ. Демосостояние.
      </OAlert>
      <OAlert
        tone="warn"
        title="Доставка требует уточнения"
      >
        Сумма товаров известна. Полный итог пока не рассчитан, неизвестная доставка не считается бесплатной.
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="truck"
          >
            Уточнить доставку
          </OButton>
        </template>
      </OAlert>
      <OAlert
        tone="error"
        title="Не удалось получить предложения"
      >
        Черновик не очищен. Проверьте соединение и повторите расчёт.
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
          >
            Повторить расчёт
          </OButton>
        </template>
      </OAlert>
      <OAlert
        v-if="dismissibleVisible"
        dismissible
        tone="info"
        title="Закрываемое уведомление"
        @close="dismissibleVisible = false"
      >
        Кнопка закрытия подписана для скринридера и отправляет событие <code>close</code>.
      </OAlert>
      <div v-else>
        <OButton
          size="sm"
          variant="ghost"
          icon-left="refresh"
          @click="dismissibleVisible = true"
        >
          Показать закрытое уведомление снова
        </OButton>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Всплывающие уведомления
      </h3>
      <div class="flex flex-wrap gap-2">
        <OButton
          variant="secondary"
          icon-left="bell"
          @click="showInfoToast"
        >
          Показать уведомление
        </OButton>
        <OButton
          variant="secondary"
          icon-left="checkcircle"
          @click="showSuccessToast"
        >
          Успех
        </OButton>
        <OButton
          variant="secondary"
          icon-left="question"
          @click="showWarnToast"
        >
          Предупреждение
        </OButton>
        <OButton
          variant="secondary"
          icon-left="circlealert"
          @click="showErrorToast"
        >
          Ошибка с действием
        </OButton>
      </div>
      <p class="text-xs text-muted">
        Внизу по центру на телефоне и справа внизу на десктопе. Пауза при наведении и фокусе, Escape закрывает, F8 переводит фокус в область уведомлений.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Загрузка
      </h3>
      <div class="flex flex-wrap items-center gap-6">
        <OSpinner :size="16" />
        <OSpinner />
        <OSpinner :size="32" />
        <OSpinner
          label="Проверяем предложения"
          class="text-muted"
        />
      </div>
      <div
        class="flex flex-col gap-3 rounded-component border border-line bg-canvas p-4"
        aria-busy="true"
      >
        <div class="flex items-center justify-between gap-3">
          <p class="text-sm font-semibold text-ink">
            Проверяем предложения
          </p>
          <OSpinner
            :size="18"
            label="Проверяем предложения"
          />
        </div>
        <OSkeleton shape="block" />
        <div
          v-for="row in 3"
          :key="row"
          class="flex items-center gap-3"
        >
          <OSkeleton
            shape="circle"
            :width="40"
          />
          <div class="flex flex-1 flex-col gap-2">
            <OSkeleton />
            <OSkeleton :width="row === 2 ? '40%' : '60%'" />
          </div>
        </div>
        <p class="text-xs text-muted">
          Демонстрация состояния загрузки, не реальный расчёт.
        </p>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Прогресс
      </h3>
      <div class="grid gap-4 md:grid-cols-2">
        <OProgress
          label="Импорт демо-прайса"
          :value="60"
        />
        <OProgress
          label="Проверка строк импорта"
          :value="100"
        />
        <OProgress
          label="Скрытая подпись — только для скринридера"
          :value="35"
          hide-label
        />
        <OProgress
          label="Ждём ответ сервера"
          :value="null"
        />
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Нет сети
      </h3>
      <OAlert
        tone="warn"
        icon="wifi"
      >
        Нет сети — изменения не сохранены. Повторим после восстановления связи.
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
          >
            Проверить соединение
          </OButton>
        </template>
      </OAlert>
      <p class="text-xs text-muted">
        Потеря сети — предупреждение, а не успех: новый расчёт не запускается, отправка не имитируется.
      </p>
    </div>
  </ShowcaseSection>
</template>
