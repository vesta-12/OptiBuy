<script setup lang="ts">
/**
 * Supplier address on a map (D-37, C-09). Synthetic demo address; the point is the centre of Almaty, not a real
 * supplier. The «без ключа 2ГИС» and «по строке адреса» cases show the fall-through of the provider chain.
 */
const line = 'Алматы, ул. Абая, 10, офис 5 (демо)'
const location = { lat: 43.238949, lng: 76.889709 }
</script>

<template>
  <ShowcaseSection
    id="supplier-map"
    title="Карта поставщика"
    stories="C-09 · D-37"
    description="Первый доступный провайдер из NUXT_PUBLIC_MAP_PROVIDERS рисует карту: 2ГИС (нужны ключ и координаты), затем Яндекс и Google без ключа. Под картой — ссылки на те же места. Демоданные."
  >
    <div class="grid gap-6 md:grid-cols-2">
      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-semibold text-ink">
          Яндекс: есть координаты, нет ключа 2ГИС
        </h3>
        <OSupplierMap
          :line="line"
          :location="location"
          title="Поставщик A (демо)"
          providers="twogis,yandex,google"
          twogis-key=""
        />
      </div>
      <div class="flex flex-col gap-2">
        <h3 class="text-sm font-semibold text-ink">
          Google: поиск по строке адреса, без координат
        </h3>
        <OSupplierMap
          :line="line"
          :location="null"
          title="Поставщик B (демо)"
          providers="google"
        />
      </div>
    </div>
  </ShowcaseSection>
</template>
