<template>
  <!-- Campaign area deliberately stays in Russian; replace this component with authored banners later. -->
  <aside
    class="auth-story relative isolate overflow-hidden rounded-panel bg-brand text-white"
    lang="ru"
    aria-label="Закупки для кафе"
  >
    <div
      class="story-orbit"
      aria-hidden="true"
    />
    <div class="relative z-10 flex h-full flex-col p-6 lg:p-10 xl:p-12">
      <div class="flex items-center gap-2 text-xs font-medium tracking-wide text-pear">
        <span class="grid size-8 place-items-center rounded-control border border-pear/30"><OIcon
          name="spark"
          :size="16"
        /></span>
        <span>ДЛЯ ВАШЕЙ СЛЕДУЮЩЕЙ СМЕНЫ</span>
      </div>
      <p class="story-title mt-5 max-w-lg font-display text-2xl leading-tight font-semibold lg:mt-9 lg:text-4xl xl:text-5xl">
        Всё для кафе.<br><span class="text-pear">В одном месте.</span>
      </p>
      <p class="mt-4 hidden max-w-sm text-sm leading-relaxed text-white/80 lg:block">
        Продукты, упаковка и ваши поставщики — соберите потребность и сравните условия.
      </p>
      <div
        class="story-collage relative mt-auto hidden h-72 lg:block"
        aria-hidden="true"
      >
        <div class="absolute top-6 right-3 size-56 rounded-full bg-pear/20" />
        <div class="photo-card absolute top-10 left-2 w-4/5 max-w-80 -rotate-6 overflow-hidden rounded-screen-card border-4 border-white/20 bg-surface shadow-lift">
          <img
            src="/images/auth/coffeescene.jpg"
            alt=""
            width="311"
            height="162"
            class="aspect-[311/162] w-full object-cover"
          >
        </div>
        <div class="absolute top-0 right-0 flex rotate-3 items-center gap-3 rounded-component bg-pear px-4 py-3 text-pear-ink shadow-soft">
          <OIcon
            name="coffee"
            :size="24"
          /><span class="text-sm font-semibold">Всё начинается<br>с хорошего кофе</span>
        </div>
        <div class="absolute right-0 bottom-4 flex -rotate-3 items-center gap-3 rounded-component border border-white/20 bg-darkbrand p-4 shadow-lift">
          <img
            src="/images/auth/latte.jpg"
            alt=""
            width="48"
            height="48"
            class="size-12 rounded-control object-cover"
          >
          <span class="text-sm font-medium">Меньше рутины.<br><span class="text-pear">Больше вашего дела.</span></span>
        </div>
      </div>
      <div
        class="absolute top-5 right-4 -z-10 opacity-25 lg:hidden"
        aria-hidden="true"
      >
        <OIcon
          name="coffee"
          :size="96"
        />
      </div>
      <div class="mt-6 hidden flex-wrap gap-2 text-xs lg:flex">
        <span class="flex items-center gap-2 rounded-control border border-white/20 px-3 py-2"><OIcon
          name="milk"
          :size="15"
        />Продукты</span>
        <span class="flex items-center gap-2 rounded-control border border-white/20 px-3 py-2"><OIcon
          name="package"
          :size="15"
        />Упаковка</span>
        <span class="flex items-center gap-2 rounded-control border border-white/20 px-3 py-2"><OIcon
          name="store"
          :size="15"
        />Поставщики</span>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.auth-story { min-height: 164px; }
.story-orbit { position: absolute; width: 540px; height: 540px; border: 1px solid color-mix(in srgb, var(--pear) 22%, transparent); border-radius: 50%; right: -240px; top: -180px; }
@media (min-width: 1024px) {
  .auth-story { min-height: 650px; }
  .story-orbit { right: -240px; top: -100px; width: 720px; height: 720px; }
}
</style>
