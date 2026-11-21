<script setup lang="ts">
import type { SupplierMark } from '~/utils/api-types-relationships'
import type { MenuItem } from '~/utils/menu'

/**
 * The cafe's own marks of a catalog supplier (D-35): the toggle «В мои поставщики» / «В моих поставщиках» and, in a
 * menu, the secondary action «Скрыть поставщика» (BLOCKED) behind a confirmation. On a supplier that is already hidden
 * the only action is «Вернуть». The component only reports the intent (`mark` / `clear`); the screen talks to the server
 * and passes `busy` while the request runs. A mark is the cafe's private choice, not a reliability verdict.
 */
const props = withDefaults(defineProps<{
  name: string
  mark: SupplierMark | null
  busy?: boolean
  size?: 'sm' | 'md'
}>(), { busy: false, size: 'sm' })

const emit = defineEmits<{ mark: [mark: SupplierMark], clear: [] }>()

const { t } = useI18n()
const confirmOpen = ref(false)

const isMine = computed(() => props.mark === 'MINE')
const isBlocked = computed(() => props.mark === 'BLOCKED')

const menuItems = computed<MenuItem[]>(() => [
  {
    id: 'block',
    label: t('supplierMarks.block.action'),
    icon: 'eye',
    danger: true,
    onSelect: () => {
      confirmOpen.value = true
    },
  },
])

const toggleMine = (): void => {
  if (isMine.value) {
    emit('clear')
  }
  else {
    emit('mark', 'MINE')
  }
}

const confirmBlock = (): void => {
  confirmOpen.value = false
  emit('mark', 'BLOCKED')
}
</script>

<template>
  <div class="flex flex-wrap items-center gap-2">
    <OButton
      v-if="isBlocked"
      variant="secondary"
      :size="props.size"
      icon-left="refresh"
      :disabled="props.busy"
      :aria-label="$t('supplierMarks.unblock.for', { name: props.name })"
      @click="emit('clear')"
    >
      {{ $t('supplierMarks.unblock.action') }}
    </OButton>
    <template v-else>
      <OButton
        :variant="isMine ? 'tonal' : 'secondary'"
        :size="props.size"
        icon-left="bookmark"
        :disabled="props.busy"
        :aria-pressed="isMine"
        :aria-label="isMine ? $t('supplierMarks.mine.removeFor', { name: props.name }) : $t('supplierMarks.mine.addFor', { name: props.name })"
        @click="toggleMine"
      >
        {{ isMine ? $t('supplierMarks.mine.in') : $t('supplierMarks.mine.add') }}
      </OButton>
      <ODropdownMenu
        :items="menuItems"
        :label="$t('supplierMarks.menu', { name: props.name })"
      >
        <template #trigger>
          <OButton
            icon="menu"
            variant="ghost"
            :size="props.size"
            :disabled="props.busy"
            :label="$t('supplierMarks.menu', { name: props.name })"
          />
        </template>
      </ODropdownMenu>
    </template>

    <ODialog
      v-model:open="confirmOpen"
      size="sm"
      :title="$t('supplierMarks.block.title')"
      :description="$t('supplierMarks.block.text', { name: props.name })"
    >
      <template #footer>
        <OButton
          variant="ghost"
          @click="confirmOpen = false"
        >
          {{ $t('supplierMarks.block.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="confirmBlock"
        >
          {{ $t('supplierMarks.block.confirm') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
