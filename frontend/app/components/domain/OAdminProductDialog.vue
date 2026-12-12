<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { AdminProduct } from '~/utils/api-types-admin'
import type { AdminProductInput } from '~/utils/api-types-admin-platform'
import type { AdminApi } from '~/utils/admin-api'
import { applyServerErrors } from '~/utils/forms'
import { IMAGE_ACCEPT, IMAGE_MAX_BYTES, ImageError, prepareProductImage } from '~/utils/image-compress'

/**
 * Create or edit a catalog product (D-42, F-OPS-01): names ru/kk, brand with an explicit «Без бренда», category, base
 * unit, the attributes of the category, synonyms (one per line), description ru/kk. The base unit of a product that
 * already has offers cannot change. The photo is uploaded for an existing product (`POST …/image`). Each save carries
 * the version of the product; a conflict is explained by the parent through `stale`.
 */
const open = defineModel<boolean>('open', { default: false })

const props = defineProps<{
  api: Pick<AdminApi, 'products'>
  /** `null`: a new product. */
  product: AdminProduct | null
}>()

const emit = defineEmits<{ saved: [product: AdminProduct], stale: [] }>()

const { t } = useI18n()
const { toast } = useToast()
const { report } = useAdminErrors()
const categories = useCategories()
const formId = useId()

const UNITS = ['L', 'ML', 'KG', 'G', 'PCS', 'BUNCH', 'BUNDLE'] as const
const lines = (text: string): string[] => text.split('\n').map(item => item.trim()).filter(Boolean)
const max = t('admin.accountForm.errors.max')

const schema = z.object({
  nameRu: z.string().trim().min(1, t('admin.catalog.errors.name')).max(300, max),
  nameKk: z.string().trim().max(300, max),
  brand: z.string().trim().max(200, max),
  noBrand: z.boolean(),
  categoryId: z.string().min(1, t('admin.catalog.errors.category')),
  baseUnit: z.string().min(1, t('admin.catalog.errors.unit')),
  synonymsRu: z.string().max(2000, max),
  synonymsKk: z.string().max(2000, max),
  descriptionRu: z.string().trim().max(2000, max),
  descriptionKk: z.string().trim().max(2000, max),
}).superRefine((value, context) => {
  if (!value.noBrand && value.brand === '') {
    context.addIssue({ code: 'custom', path: ['brand'], message: t('admin.catalog.errors.brand') })
  }
})

const values = (product: AdminProduct | null) => ({
  nameRu: product?.name.ru ?? '',
  nameKk: product?.name.kk ?? '',
  brand: product?.brand ?? '',
  // An existing product without a brand is «Без бренда»; a new one must choose explicitly.
  noBrand: product ? product.brand === null : false,
  categoryId: product?.categoryId ?? '',
  baseUnit: product?.baseUnit ?? '',
  synonymsRu: (product?.synonyms?.ru ?? []).join('\n'),
  synonymsKk: (product?.synonyms?.kk ?? []).join('\n'),
  descriptionRu: product?.description?.ru ?? '',
  descriptionKk: product?.description?.kk ?? '',
})

const attributeValues = ref<Record<string, string>>({})
const image = ref<string | null>(null)
const uploading = ref(false)
const uploadProblem = ref<string | null>(null)
const current = ref<AdminProduct | null>(props.product)

const form = useForm({
  defaultValues: values(props.product),
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const description = value.descriptionRu || value.descriptionKk ? { ru: value.descriptionRu, kk: value.descriptionKk || null } : null
    const input: AdminProductInput = {
      name: { ru: value.nameRu.trim(), kk: value.nameKk.trim() || null },
      categoryId: value.categoryId,
      brand: value.noBrand ? null : value.brand.trim(),
      baseUnit: value.baseUnit,
      attributes: Object.entries(attributeValues.value).filter(([, item]) => item.trim() !== '').map(([key, item]) => ({ key, value: item.trim() })),
      synonyms: { ru: lines(value.synonymsRu), kk: lines(value.synonymsKk) },
      description,
    }
    try {
      const existing = current.value
      let saved: AdminProduct
      if (existing) {
        const { baseUnit, ...rest } = input
        saved = await props.api.products.update(existing.id, {
          ...rest,
          ...(baseUnit !== existing.baseUnit && existing.offersCount === 0 ? { baseUnit } : {}),
          version: existing.version,
        })
      }
      else {
        saved = await props.api.products.create(input)
      }
      toast({ title: existing ? t('admin.catalog.savedToast') : t('admin.catalog.createdToast'), tone: 'success' })
      emit('saved', saved)
      open.value = false
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.problem?.errors?.length) {
        applyServerErrors(form, error.problem)
      }
      else if (error.code === 'PRODUCT_ALREADY_EXISTS') {
        applyServerErrors(form, { status: 409, code: error.code, errors: [{ field: 'nameRu', message: t('admin.catalog.errors.exists') }] })
      }
      else if (await report(error, { messages: { PRODUCT_IN_USE: t('admin.catalog.errors.inUse') } })) {
        emit('stale')
        open.value = false
      }
    }
  },
})

watch(open, (isOpen) => {
  if (!isOpen) {
    return
  }
  current.value = props.product
  form.reset(values(props.product))
  attributeValues.value = Object.fromEntries((props.product?.attributes ?? []).map(item => [item.key, item.value]))
  image.value = props.product?.imageUrl ?? null
  uploadProblem.value = null
})

const categoryId = useSelector(form.store, state => state.values.categoryId)
const noBrand = useSelector(form.store, state => state.values.noBrand)
const defs = computed(() => categories.byId(categoryId.value)?.attributeDefs ?? [])
watch(categoryId, (next, previous) => {
  if (previous && next !== previous) {
    attributeValues.value = {}
  }
})
watch(noBrand, (on) => {
  if (on) {
    form.setFieldValue('brand', '')
  }
})

const categoryOptions = computed(() => categories.categories.value.map(item => ({ value: item.id, label: item.name })))
const unitOptions = computed(() => UNITS.map(value => ({ value, label: t(`admin.catalog.units.${value}`) })))
const unitLocked = computed(() => Boolean(current.value && current.value.offersCount > 0))
const boolOptions = computed(() => [{ value: 'true', label: t('admin.common.yes') }, { value: 'false', label: t('admin.common.no') }])

const upload = async (files: File[]) => {
  const existing = current.value
  const file = files[0]
  if (!existing || !file || uploading.value) {
    return
  }
  uploading.value = true
  uploadProblem.value = null
  try {
    const prepared = await prepareProductImage(file)
    const updated = await props.api.products.uploadImage(existing.id, prepared)
    current.value = updated
    image.value = updated.imageUrl
    toast({ title: t('admin.catalog.imageToast'), tone: 'success' })
    emit('saved', updated)
  }
  catch (raised) {
    uploadProblem.value = raised instanceof ImageError
      ? t(raised.problem === 'tooLarge' ? 'admin.catalog.image.tooLarge' : 'admin.catalog.image.notImage')
      : t('admin.catalog.image.failed')
  }
  finally {
    uploading.value = false
  }
}
</script>

<template>
  <ODialog
    v-model:open="open"
    size="lg"
    :title="props.product ? $t('admin.catalog.editTitle') : $t('admin.catalog.createTitle')"
    :description="$t('admin.catalog.formDescription')"
  >
    <OForm
      :id="formId"
      :form="form"
      class="gap-4"
    >
      <OFormInput
        name="nameRu"
        :label="$t('admin.catalog.fields.nameRu')"
        required
      />
      <OFormInput
        name="nameKk"
        :label="$t('admin.catalog.fields.nameKk')"
      />
      <div class="flex min-w-0 flex-col gap-2">
        <OFormInput
          name="brand"
          :label="$t('admin.catalog.fields.brand')"
          :disabled="noBrand"
        />
        <OFormCheckbox
          name="noBrand"
          :label="$t('admin.catalog.noBrand')"
          :description="$t('admin.catalog.noBrandHint')"
        />
      </div>
      <OFormSelect
        name="categoryId"
        :label="$t('admin.catalog.fields.category')"
        :options="categoryOptions"
        :placeholder="$t('admin.catalog.chooseCategory')"
        required
      />
      <OFormSelect
        name="baseUnit"
        :label="$t('admin.catalog.fields.baseUnit')"
        :options="unitOptions"
        :placeholder="$t('admin.catalog.chooseUnit')"
        :disabled="unitLocked"
        :hint="unitLocked ? $t('admin.catalog.unitLocked') : $t('admin.catalog.unitHint')"
        required
      />
      <fieldset
        v-if="defs.length"
        class="flex min-w-0 flex-col gap-3"
      >
        <legend class="mb-1 text-sm font-semibold text-ink">
          {{ $t('admin.catalog.fields.attributes') }}
        </legend>
        <template
          v-for="def in defs"
          :key="def.key"
        >
          <OSelect
            v-if="def.type === 'ENUM' && def.options"
            :model-value="attributeValues[def.key] ?? null"
            :label="def.name"
            :options="def.options.map(option => ({ value: option.value, label: option.label }))"
            :placeholder="$t('admin.catalog.notSet')"
            @update:model-value="attributeValues[def.key] = $event ?? ''"
          />
          <OSelect
            v-else-if="def.type === 'BOOLEAN'"
            :model-value="attributeValues[def.key] ?? null"
            :label="def.name"
            :options="boolOptions"
            :placeholder="$t('admin.catalog.notSet')"
            @update:model-value="attributeValues[def.key] = $event ?? ''"
          />
          <OInput
            v-else
            :model-value="attributeValues[def.key] ?? ''"
            :label="def.name"
            :suffix="def.unit ?? undefined"
            :inputmode="def.type === 'NUMBER' ? 'decimal' : undefined"
            @update:model-value="attributeValues[def.key] = String($event ?? '')"
          />
        </template>
      </fieldset>
      <OFormTextarea
        name="synonymsRu"
        :rows="3"
        :label="$t('admin.catalog.fields.synonymsRu')"
        :hint="$t('admin.catalog.synonymsHint')"
      />
      <OFormTextarea
        name="synonymsKk"
        :rows="3"
        :label="$t('admin.catalog.fields.synonymsKk')"
      />
      <OFormTextarea
        name="descriptionRu"
        :rows="3"
        :label="$t('admin.catalog.fields.descriptionRu')"
      />
      <OFormTextarea
        name="descriptionKk"
        :rows="3"
        :label="$t('admin.catalog.fields.descriptionKk')"
      />
      <div class="flex min-w-0 flex-col gap-2">
        <span class="text-sm font-semibold text-ink">{{ $t('admin.catalog.fields.image') }}</span>
        <template v-if="current">
          <img
            v-if="image"
            :src="image"
            :alt="$t('admin.catalog.imageAlt')"
            class="size-28 rounded-field border border-line object-cover"
          >
          <OFileUpload
            :accept="IMAGE_ACCEPT"
            :max-size-mb="IMAGE_MAX_BYTES / 1024 / 1024"
            :label="$t('admin.catalog.image.choose')"
            :hint="$t('admin.catalog.image.hint')"
            :disabled="uploading"
            @select="upload"
          />
          <p
            v-if="uploading"
            class="text-sm text-muted"
            role="status"
          >
            {{ $t('admin.catalog.image.uploading') }}
          </p>
          <p
            v-if="uploadProblem"
            class="text-sm text-error"
            role="alert"
          >
            {{ uploadProblem }}
          </p>
        </template>
        <p
          v-else
          class="text-sm text-muted"
        >
          {{ $t('admin.catalog.image.afterCreate') }}
        </p>
      </div>
    </OForm>
    <template #footer>
      <OButton
        variant="secondary"
        @click="open = false"
      >
        {{ $t('admin.common.cancel') }}
      </OButton>
      <OButton
        type="submit"
        :form="formId"
      >
        {{ $t('admin.common.save') }}
      </OButton>
    </template>
  </ODialog>
</template>
