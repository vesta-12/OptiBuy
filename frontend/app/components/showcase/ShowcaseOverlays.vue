<script setup lang="ts">
const sourceDate = formatDate('2026-10-28')
const minimumOrder = formatMoney({ amount: '10000', currency: 'KZT' })

const dialogOpen = ref(false)
const sheetOpen = ref(false)
const markedAsSent = ref(false)

const markSent = () => {
  markedAsSent.value = true
  dialogOpen.value = false
}
</script>

<template>
  <ShowcaseSection
    id="overlays"
    title="Панели и диалоги"
    stories="C-11"
    description="Диалог просит явное подтверждение ручной отметки. Боковая панель (на телефоне — нижний лист) показывает детали, не уводя со страницы."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Диалог
      </h3>
      <div class="flex flex-wrap items-center gap-3">
        <OButton
          variant="secondary"
          icon-left="mail"
          @click="dialogOpen = true"
        >
          Отметить запрос как отправленный
        </OButton>
        <p
          class="text-sm text-muted"
          role="status"
        >
          {{ markedAsSent ? 'Запрос отмечен вручную как отправленный (демо).' : 'Запрос не отмечен как отправленный.' }}
        </p>
      </div>
      <ODialog
        v-model:open="dialogOpen"
        title="Отметить запрос как отправленный?"
        description="Это ваша ручная отметка. OptiBuy не отправляет сообщения поставщику и не узнаёт, ушёл ли запрос: откройте WhatsApp или почту, отправьте его сами, затем отметьте здесь."
      >
        <p class="text-muted">
          Открытие WhatsApp или почты статус не меняет. Отметку можно будет снять в истории запроса.
        </p>
        <template #footer>
          <OButton
            variant="secondary"
            @click="dialogOpen = false"
          >
            Пока нет
          </OButton>
          <OButton @click="markSent">
            Да, я отправил(а)
          </OButton>
        </template>
      </ODialog>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Боковая панель
      </h3>
      <div>
        <OButton
          variant="secondary"
          icon-left="store"
          @click="sheetOpen = true"
        >
          Сведения о поставщике
        </OButton>
      </div>
      <OSheet
        v-model:open="sheetOpen"
        title="Демо-поставщик А"
        description="Сведения от поставщика. Это демоданные, не настоящая организация."
      >
        <div class="flex flex-col gap-5">
          <section aria-labelledby="sheet-contacts">
            <h3
              id="sheet-contacts"
              class="mb-2 text-sm font-semibold text-ink"
            >
              Контакты
            </h3>
            <ul class="flex flex-col gap-2 text-muted">
              <li class="flex items-center gap-2">
                <OIcon
                  name="phone"
                  :size="16"
                />
                +7 700 000 00 00
              </li>
              <li class="flex items-center gap-2">
                <OIcon
                  name="mail"
                  :size="16"
                />
                demo-supplier@example.com
              </li>
            </ul>
          </section>
          <section aria-labelledby="sheet-delivery">
            <h3
              id="sheet-delivery"
              class="mb-2 text-sm font-semibold text-ink"
            >
              Условия доставки
            </h3>
            <dl class="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-muted">
              <dt>Город</dt>
              <dd class="font-semibold text-ink">
                Алматы
              </dd>
              <dt>Стоимость</dt>
              <dd class="font-semibold text-warn">
                {{ $t('money.unknownDelivery') }}
              </dd>
              <dt>Минимальный заказ</dt>
              <dd class="font-semibold text-ink">
                {{ minimumOrder }} по товарам, доставка не входит
              </dd>
            </dl>
          </section>
          <p class="rounded-field bg-canvas p-3 text-xs text-muted">
            Сведения от поставщика, {{ sourceDate }}. Предоставлено — не значит проверено.
          </p>
        </div>
        <template #footer>
          <OButton
            variant="secondary"
            icon-left="external"
          >
            Открыть WhatsApp (не меняет статус запроса)
          </OButton>
        </template>
      </OSheet>
    </div>
  </ShowcaseSection>
</template>
