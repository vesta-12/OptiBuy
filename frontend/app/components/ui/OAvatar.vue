<script setup lang="ts">
import { tv } from '~/utils/variants'

/**
 * Round person/organisation mark: the photo when `src` loads, otherwise up to two initials.
 * Decorative by default (aria-hidden) because the name is almost always printed next to it;
 * pass `:decorative="false"` when the avatar stands alone — it then becomes an image named `name`.
 */
const avatar = tv({
  base: 'inline-flex shrink-0 items-center justify-center overflow-hidden rounded-full bg-mint font-semibold text-action select-none',
  variants: {
    size: {
      sm: 'size-7 text-[11px]',
      md: 'size-9 text-xs',
      lg: 'size-12 text-base',
    },
  },
  defaultVariants: { size: 'md' },
})

const props = withDefaults(defineProps<{
  name: string
  src?: string | null
  size?: 'sm' | 'md' | 'lg'
  decorative?: boolean
}>(), {
  src: null,
  size: 'md',
  decorative: true,
})

const iconSizes = { sm: 14, md: 18, lg: 24 } as const

// First letter or digit of each word, so «Кафе «Лагуна»» gives «КЛ», not «К«».
const initials = computed(() => props.name
  .split(/\s+/)
  .map(word => word.match(/[\p{L}\p{N}]/u)?.[0])
  .filter((char): char is string => Boolean(char))
  .slice(0, 2)
  .join('')
  .toUpperCase())

const failed = ref(false)
watch(() => props.src, () => {
  failed.value = false
})

const showImage = computed(() => Boolean(props.src) && !failed.value)
const classes = computed(() => avatar({ size: props.size }))
</script>

<template>
  <span
    :class="classes"
    :role="props.decorative ? undefined : 'img'"
    :aria-label="props.decorative ? undefined : props.name"
    :aria-hidden="props.decorative ? 'true' : undefined"
  >
    <img
      v-if="showImage"
      :src="props.src!"
      alt=""
      class="size-full object-cover"
      @error="failed = true"
    >
    <template v-else-if="initials">{{ initials }}</template>
    <OIcon
      v-else
      name="user"
      :size="iconSizes[props.size]"
    />
  </span>
</template>
