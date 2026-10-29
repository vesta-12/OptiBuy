<script setup lang="ts">
import type { DocumentView } from '~/utils/catalog-view'

/** Supplier documents (C-09, S-04). Titles, dates and sources are synthetic demo data. */
const documents: { caption: string, document: DocumentView }[] = [
  {
    caption: 'Предоставлен поставщиком — подлинность не проверена',
    document: {
      id: 'provided',
      title: 'Документ на молочную продукцию (демо)',
      fileType: 'pdf',
      related: ['Молочные продукты'],
      issuedAt: '2026-03-12',
      validUntil: null,
      status: 'provided',
      source: 'загружено поставщиком',
      updatedAt: '2026-10-28',
      visibility: 'public',
      available: true,
    },
  },
  {
    caption: 'Проверен по конкретному источнику',
    document: {
      id: 'verified',
      title: 'Свидетельство о регистрации (демо)',
      fileType: 'pdf',
      related: ['Молоко 3,2%', 'Сливки 10%'],
      issuedAt: '2026-03-12',
      validUntil: '2027-03-12',
      status: 'verified',
      source: 'демореестр',
      updatedAt: '2026-10-20',
      visibility: 'public',
      available: true,
    },
  },
  {
    caption: 'Ограниченный доступ',
    document: {
      id: 'restricted',
      title: 'Договор поставки для вашего кафе (демо)',
      fileType: 'pdf',
      related: ['Индивидуальные условия'],
      issuedAt: '2026-09-01',
      validUntil: '2027-08-31',
      status: 'provided',
      source: 'загружено поставщиком',
      updatedAt: '2026-09-01',
      visibility: 'restricted',
      available: true,
    },
  },
  {
    caption: 'Недоступен',
    document: {
      id: 'unavailable',
      title: 'Протокол испытаний (демо)',
      fileType: 'jpg',
      related: ['Кофе в зёрнах'],
      status: 'provided',
      visibility: 'public',
      available: false,
    },
  },
]

const opened = ref<string | null>(null)
</script>

<template>
  <ShowcaseSection
    id="documents"
    title="Документы и доступ"
    stories="C-09 · S-04"
    description="«Предоставлено» не равно «Проверено»: проверка показывается только с источником. Недоступный документ не выглядит просмотренным. Демоданные."
  >
    <ul class="grid gap-4 md:grid-cols-2">
      <li
        v-for="entry in documents"
        :key="entry.document.id"
        class="flex flex-col gap-1.5"
      >
        <span class="text-xs font-semibold tracking-wide text-muted uppercase">{{ entry.caption }}</span>
        <ODocumentItem
          :document="entry.document"
          class="flex-1"
          heading-tag="h4"
          @open="opened = entry.document.title"
        />
      </li>
    </ul>
    <p
      class="min-h-5 text-xs text-muted"
      aria-live="polite"
    >
      <template v-if="opened">
        Демо: открыт документ «{{ opened }}».
      </template>
    </p>
  </ShowcaseSection>
</template>
