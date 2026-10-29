<script setup lang="ts">
/** Data-privacy notices (§10, T-05). Demo data only. */
const variants = [
  { variant: 'private-price', caption: 'Личный прайс' },
  { variant: 'purchase', caption: 'Закупка и объёмы' },
  { variant: 'request', caption: 'Запрос поставщику' },
  { variant: 'contacts', caption: 'Контакты кафе' },
] as const
</script>

<template>
  <ShowcaseSection
    id="privacy"
    title="Приватность данных"
    stories="§10 · T-05"
    description="Короткие пояснения, чьи данные кому видны. Ограничение действует и при получении данных, а не только в интерфейсе. Демоданные."
  >
    <ul class="grid gap-3 md:grid-cols-2">
      <li
        v-for="item in variants"
        :key="item.variant"
        class="flex flex-col gap-1.5"
      >
        <span class="text-xs font-semibold tracking-wide text-muted uppercase">{{ item.caption }}</span>
        <OPrivacyNote :variant="item.variant" />
      </li>
    </ul>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        В контексте: личная цена в предложении
      </h3>
      <OCard
        variant="outline"
        padding="sm"
        class="max-w-md"
      >
        <div class="flex items-baseline justify-between gap-4">
          <span class="text-sm text-ink">Молоко 3,2% (демо), личный прайс</span>
          <OPrice
            :value="{ amount: '7560', currency: 'KZT' }"
            basis="pack"
            size="sm"
          />
        </div>
        <OPrivacyNote variant="private-price">
          Не публикуется в общем каталоге и не показывается другим кафе.
        </OPrivacyNote>
      </OCard>
    </div>
  </ShowcaseSection>
</template>
