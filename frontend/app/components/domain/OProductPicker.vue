<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { FileRef, SupplierProductPick } from '~/utils/api-types-supplier'
import { SEARCH_MIN_CHARS, pickFromDetail, type SupplierProductApi } from '~/utils/product-api'
import { PRODUCT_BASE_UNITS } from '~/utils/supplier-view'
import type { SelectOption } from '~/utils/forms'

/**
 * Step «Какой товар?» of «Добавить предложение» (D-32, F-SUP-04). The supplier first searches the catalog; a found
 * product is the product of the offer. If there is none, a new one is created here (name, category, photo are
 * required) and goes to moderation: cafes see the offer after the operator's decision. The server decides who
 * sees what; the picker only shows what `GET …/supplier/products/search` returned.
 */
const props = withDefaults(defineProps<{
  api: Pick<SupplierProductApi, 'search' | 'create' | 'uploadProductImage'>
  categories: { id: string, name: string }[]
  /** Pause after the last keystroke before the search starts. */
  debounceMs?: number
  /** Replaceable for tests: the real downscale needs a canvas. */
  prepareImage?: (file: File) => Promise<File>
}>(), {
  debounceMs: 350,
  prepareImage: undefined,
})

const emit = defineEmits<{
  select: [product: SupplierProductPick]
  cancel: []
}>()

const { t } = useI18n()
const { handle } = useErrorHandling()

const categoryName = (id: string): string | null => props.categories.find(category => category.id === id)?.name ?? null

/* ------------------------------------------------------------------ search */

const mode = ref<'search' | 'create'>('search')
const query = ref('')
const results = shallowRef<SupplierProductPick[] | null>(null)
const searching = ref(false)
const searchFailed = ref(false)
let ticket = 0

const trimmed = computed(() => query.value.trim())
const tooShort = computed(() => trimmed.value.length > 0 && trimmed.value.length < SEARCH_MIN_CHARS)

const runSearch = async (text: string) => {
  ticket += 1
  const mine = ticket
  if (text.length < SEARCH_MIN_CHARS) {
    results.value = null
    searching.value = false
    searchFailed.value = false
    return
  }
  searching.value = true
  searchFailed.value = false
  try {
    const found = await props.api.search({ q: text })
    if (mine === ticket) {
      results.value = found
    }
  }
  catch {
    if (mine === ticket) {
      results.value = null
      searchFailed.value = true
    }
  }
  finally {
    if (mine === ticket) {
      searching.value = false
    }
  }
}
const debounced = useDebounceFn((text: string) => runSearch(text), () => props.debounceMs)
watch(trimmed, (text) => {
  // A short or emptied query clears the list at once; a real one waits for the pause.
  if (text.length < SEARCH_MIN_CHARS) {
    void runSearch(text)
  }
  else {
    void debounced(text)
  }
})

/* ------------------------------------------------------------------ new product */

type CreateValues = { name: string, categoryId: string | null, brand: string, unbranded: boolean, baseUnit: string, image: FileRef | null }

const schema = z.object({
  name: z.string().trim().min(1, t('supplierCabinet.productPicker.errors.name')).max(120, t('supplierCabinet.productPicker.errors.nameMax')),
  categoryId: z.string(t('supplierCabinet.productPicker.errors.category')).min(1, t('supplierCabinet.productPicker.errors.category')),
  brand: z.string().max(60, t('supplierCabinet.productPicker.errors.brandMax')),
  unbranded: z.boolean(),
  baseUnit: z.string().min(1),
  image: z.custom<FileRef | null>().refine(value => value !== null && value !== undefined, t('supplierCabinet.productPicker.errors.image')),
}).refine(
  // D-34: the brand is part of the product: required unless the supplier says there is none.
  // `when` keeps the check running while other fields are still invalid, so the supplier sees every error at once.
  value => value.unbranded || value.brand.trim() !== '',
  { path: ['brand'], error: t('supplierCabinet.productPicker.errors.brand'), when: () => true },
)

/** D-34: `409 PRODUCT_ALREADY_EXISTS` — the same product (name + brand) is already in the catalog. */
const existing = ref<SupplierProductPick | null>(null)
const existingBox = useTemplateRef<HTMLElement>('existingBox')

/** The notice sits below the form, often out of view in the sheet: bring it into view and focus its action. */
const revealExisting = async () => {
  await nextTick()
  const box = existingBox.value
  if (!box) {
    return
  }
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  box.scrollIntoView({ block: 'nearest', behavior: reduced ? 'auto' : 'smooth' })
  box.querySelector<HTMLButtonElement>('button')?.focus({ preventScroll: true })
}

const pickOfDuplicate = async (productId: string, value: CreateValues): Promise<SupplierProductPick> => {
  try {
    const found = await props.api.search({ q: value.name.trim() })
    const match = found.find(item => item.id === productId)
    if (match) {
      return match
    }
  }
  catch {
    // The notice still works without the photo: the id is what matters for the offer.
  }
  return {
    id: productId,
    name: value.name.trim(),
    brand: value.unbranded ? null : value.brand.trim(),
    categoryId: value.categoryId as string,
    baseUnit: value.baseUnit as never,
    imageUrl: null,
    reviewStatus: 'UNREVIEWED',
  }
}

const uploading = ref(false)
const form = useForm({
  defaultValues: { name: '', categoryId: null, brand: '', unbranded: false, baseUnit: 'KG', image: null } as CreateValues,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    existing.value = null
    try {
      const created = await props.api.create({
        name: { ru: value.name.trim(), kk: null },
        categoryId: value.categoryId as string,
        ...(value.unbranded ? { unbranded: true } : { brand: value.brand.trim() }),
        baseUnit: value.baseUnit as never,
        imageFileId: (value.image as FileRef).id,
      })
      emit('select', pickFromDetail(created))
    }
    catch (error) {
      const apiError = toApiError(error)
      const duplicateId = apiError.code === 'PRODUCT_ALREADY_EXISTS' ? apiError.problem?.productId : undefined
      if (duplicateId) {
        existing.value = await pickOfDuplicate(duplicateId, value)
        await revealExisting()
        return
      }
      handle(apiError, { form, mapField: field => (field === 'imageFileId' ? 'image' : field === 'name.ru' ? 'name' : field) })
    }
  },
})
const submitting = useSelector(form.store, state => state.isSubmitting)
const unbranded = useSelector(form.store, state => state.values.unbranded === true)

// Switching «Без бренда» on clears the brand; a changed name, brand or category is a different product again.
watch(unbranded, (on) => {
  if (on) {
    form.setFieldValue('brand', '')
  }
})
const identity = useSelector(form.store, state => `${state.values.name}|${state.values.categoryId}|${state.values.brand}|${state.values.unbranded}`)
watch(identity, () => {
  existing.value = null
})

const categoryOptions = computed<SelectOption[]>(() => props.categories.map(category => ({ value: category.id, label: category.name })))
const unitOptions = computed<SelectOption[]>(() => PRODUCT_BASE_UNITS.map(unit => ({ value: unit, label: t(`supplierCabinet.units.${unit}`) })))

const uploadImage = (file: File) => props.api.uploadProductImage(file)

const startCreate = () => {
  // What was typed into the search is most likely the name of the product that was not found.
  form.reset({ name: trimmed.value, categoryId: null, brand: '', unbranded: false, baseUnit: 'KG', image: null })
  existing.value = null
  mode.value = 'create'
}
const backToSearch = () => {
  mode.value = 'search'
}
</script>

<template>
  <div class="flex min-w-0 flex-col gap-4">
    <template v-if="mode === 'search'">
      <OInput
        v-model="query"
        type="search"
        icon-left="search"
        clearable
        autocomplete="off"
        :label="$t('supplierCabinet.productPicker.search')"
        :placeholder="$t('supplierCabinet.productPicker.searchPlaceholder')"
        :hint="tooShort ? $t('supplierCabinet.productPicker.tooShort', { min: SEARCH_MIN_CHARS }) : $t('supplierCabinet.productPicker.searchHint')"
      />

      <div
        aria-live="polite"
        class="flex min-w-0 flex-col gap-2"
      >
        <div
          v-if="searching && results === null"
          class="flex flex-col gap-2"
          aria-busy="true"
        >
          <OSkeleton
            v-for="index in 3"
            :key="index"
            shape="block"
            height="4rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>
        <OAlert
          v-else-if="searchFailed"
          tone="error"
          :title="$t('supplierCabinet.productPicker.failedTitle')"
        >
          {{ $t('supplierCabinet.common.errorBody') }}
          <template #actions>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="refresh"
              @click="runSearch(trimmed)"
            >
              {{ $t('supplierCabinet.common.retry') }}
            </OButton>
          </template>
        </OAlert>
        <template v-else-if="results !== null">
          <p
            v-if="results.length === 0"
            class="text-sm text-muted"
          >
            {{ $t('supplierCabinet.productPicker.nothingFound', { query: trimmed }) }}
          </p>
          <ul
            v-else
            class="flex flex-col gap-2"
            :aria-label="$t('supplierCabinet.productPicker.results')"
          >
            <li
              v-for="product in results"
              :key="product.id"
            >
              <button
                type="button"
                class="w-full rounded-field border border-line bg-surface p-2.5 text-left transition-colors duration-short hover:bg-tint focus-visible:outline-2 focus-visible:outline-focus"
                @click="emit('select', product)"
              >
                <OProductPickRow
                  :product="product"
                  :category-name="categoryName(product.categoryId)"
                />
              </button>
            </li>
          </ul>
        </template>
      </div>

      <div class="flex flex-col gap-2 rounded-field border border-dashed border-line-strong bg-canvas p-3">
        <p class="text-sm text-muted">
          {{ $t('supplierCabinet.productPicker.noProductHint') }}
        </p>
        <div>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="plus"
            @click="startCreate"
          >
            {{ $t('supplierCabinet.productPicker.createNew') }}
          </OButton>
        </div>
      </div>
      <div class="flex justify-end">
        <OButton
          variant="ghost"
          @click="emit('cancel')"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
      </div>
    </template>

    <template v-else>
      <OButton
        variant="ghost"
        size="sm"
        icon-left="back"
        class="self-start"
        @click="backToSearch"
      >
        {{ $t('supplierCabinet.productPicker.backToSearch') }}
      </OButton>
      <OAlert
        tone="info"
        :title="$t('supplierCabinet.productPicker.moderationTitle')"
      >
        {{ $t('supplierCabinet.productPicker.moderationNote') }}
      </OAlert>
      <OForm
        id="product-create-form"
        :form="form"
      >
        <OFormInput
          name="name"
          required
          :label="$t('supplierCabinet.productPicker.name')"
          :placeholder="$t('supplierCabinet.productPicker.namePlaceholder')"
        />
        <OFormSelect
          name="categoryId"
          required
          :label="$t('supplierCabinet.productPicker.category')"
          :placeholder="$t('supplierCabinet.productPicker.categoryPlaceholder')"
          :options="categoryOptions"
        />
        <OFormInput
          name="brand"
          :required="!unbranded"
          :disabled="unbranded"
          autocomplete="off"
          :label="$t('supplierCabinet.productPicker.brand')"
          :hint="$t('supplierCabinet.productPicker.brandHint')"
        />
        <OFormCheckbox
          name="unbranded"
          :label="$t('supplierCabinet.productPicker.unbranded')"
          :description="$t('supplierCabinet.productPicker.unbrandedHint')"
        />
        <OFormSelect
          name="baseUnit"
          required
          :label="$t('supplierCabinet.productPicker.baseUnit')"
          :hint="$t('supplierCabinet.productPicker.baseUnitHint')"
          :options="unitOptions"
        />
        <OFormField
          v-slot="field"
          name="image"
          required
          :label="$t('supplierCabinet.productPicker.image')"
          :hint="$t('supplierCabinet.productPicker.imageHint')"
        >
          <OImageUpload
            :id="field.id"
            :model-value="(field.value as FileRef | null)"
            :upload="uploadImage"
            :prepare="props.prepareImage"
            :described-by="field.describedBy"
            :invalid="field.invalid"
            @update:model-value="field.setValue"
            @busy="uploading = $event"
          />
        </OFormField>
      </OForm>
      <div
        v-if="existing"
        ref="existingBox"
      >
        <OAlert
          v-if="existing"
          tone="info"
          :title="$t('supplierCabinet.productPicker.exists.title')"
          data-testid="product-exists"
        >
          <div class="flex min-w-0 flex-col gap-3">
            <p>{{ $t('supplierCabinet.productPicker.exists.body') }}</p>
            <OProductPickRow
              :product="existing"
              :category-name="categoryName(existing.categoryId)"
            />
          </div>
          <template #actions>
            <OButton
              size="sm"
              icon-right="arrow"
              @click="emit('select', existing)"
            >
              {{ $t('supplierCabinet.productPicker.exists.action') }}
            </OButton>
          </template>
        </OAlert>
      </div>
      <div class="flex flex-wrap justify-end gap-2">
        <OButton
          variant="ghost"
          @click="emit('cancel')"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="product-create-form"
          icon-right="arrow"
          :loading="submitting"
          :disabled="uploading"
        >
          {{ $t('supplierCabinet.productPicker.continue') }}
        </OButton>
      </div>
    </template>
  </div>
</template>
