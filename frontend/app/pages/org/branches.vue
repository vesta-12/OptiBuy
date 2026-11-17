<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoSession } from '~/mocks/session'
import { toApiError } from '~/utils/api-client'
import type { Branch } from '~/utils/api-types'

/**
 * F-ORG-03, F-ORG-04 · C-01, D-13, G-12. Branches of a cafe = delivery points, on the real API
 * (`/api/organizations/{orgId}/branches`). A purchase belongs to one branch.
 * A branch without a delivery zone is shown with a warning: the zone is unknown, so a calculation for it is not allowed.
 * Branches are archived, never deleted (purchase history refers to them). Only BRANCHES_MANAGE edits.
 * The main branch cannot be archived while others are active (409 BRANCH_IS_DEFAULT); a supplier has no branches.
 */
const { t } = useI18n()
useHead({ title: () => t('org.branches.meta') })

const { toast } = useToast()
const session = useDemoSession()
const store = useBranches()
const zones = useDeliveryZones()
const { handle } = useErrorHandling()

const canManage = computed(() => session.can('BRANCHES_MANAGE'))
const isCafe = computed(() => session.kind.value === 'CAFE')

/** `Branch` with the flat address fields the edit form works with. */
type OrgBranch = {
  id: string
  name: string
  street: string
  building: string
  unit: string | null
  comment: string | null
  deliveryZoneId: string | null
  zoneName: string | null
  contactName: string | null
  contactPhone: string | null
  isDefault: boolean
  archived: boolean
  version: number
}
const flat = (branch: Branch): OrgBranch => ({
  id: branch.id,
  name: branch.name,
  street: branch.address.street,
  building: branch.address.building,
  unit: branch.address.unit,
  comment: branch.address.comment,
  deliveryZoneId: branch.deliveryZoneId,
  zoneName: branch.deliveryZoneName,
  contactName: branch.contactName,
  contactPhone: branch.contactPhone,
  isDefault: branch.isDefault,
  archived: branch.archived,
  version: branch.version,
})
const active = computed(() => store.active.value.map(flat))
const archived = computed(() => store.archived.value.map(flat))
const showArchived = ref(false)

const viewState = ref<'loading' | 'ready' | 'error'>('loading')
const reload = async () => {
  viewState.value = 'loading'
  try {
    await Promise.all([store.load(true), zones.load()])
    viewState.value = 'ready'
  }
  catch (error) {
    viewState.value = 'error'
    handle(error)
  }
}
onMounted(() => {
  if (isCafe.value) {
    reload()
  }
})

const addressOf = (branch: OrgBranch) =>
  [t('org.branches.city'), branch.street, branch.building, branch.unit].filter(Boolean).join(', ')

/** Human texts of the branch conflicts (docs/api/01-identity.md, branches rules). */
const conflictMessages = computed<Record<string, string>>(() => ({
  BRANCH_IS_DEFAULT: t('org.branches.errors.isDefault'),
  BRANCH_ARCHIVED: t('org.branches.errors.archived'),
  CONCURRENT_MODIFICATION: t('org.branches.errors.stale'),
}))

/** After a version conflict the list is read again so the next attempt carries the fresh `version`. */
const refreshAfterConflict = (error: unknown) => {
  if (toApiError(error).status === 409) {
    store.load(true).catch(() => undefined)
  }
}

const mapField = (field: string) =>
  (field.startsWith('address.') ? field.slice('address.'.length) : field === 'deliveryZoneId' ? 'zoneId' : field)

/* ------------------------------------------------------------------ add / edit */

const sheetOpen = ref(false)
const editingId = ref<string | null>(null)
const zoneOptions = zones.options

const optionalPhone = z.string().refine(
  value => value.replace(/\D/g, '').length <= 1 || isKazakhstanPhone(value),
  t('auth.errors.phoneInvalid'),
)
const schema = z.object({
  name: z.string().trim().min(1, t('auth.errors.branchNameRequired')).max(200, t('auth.errors.nameMax')),
  street: z.string().trim().min(1, t('auth.errors.streetRequired')).max(200, t('auth.errors.nameMax')),
  building: z.string().trim().min(1, t('auth.errors.buildingRequired')).max(50, t('auth.errors.nameMax')),
  unit: z.string().trim().max(50, t('auth.errors.nameMax')),
  comment: z.string().max(500, t('org.branches.errors.commentMax')),
  zoneId: z.string().nullable(),
  contactName: z.string().trim().max(200, t('auth.errors.nameMax')),
  contactPhone: optionalPhone,
})

const emptyValues = {
  name: '',
  street: '',
  building: '',
  unit: '',
  comment: '',
  zoneId: null as string | null,
  contactName: '',
  contactPhone: '+7 ',
}

const form = useForm({
  defaultValues: { ...emptyValues },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const base = {
      name: value.name.trim(),
      address: {
        city: 'ALMATY' as const,
        street: value.street.trim(),
        building: value.building.trim(),
        unit: value.unit.trim() || null,
        comment: value.comment.trim() || null,
        location: null,
      },
      deliveryZoneId: value.zoneId,
      contactName: value.contactName.trim() || null,
      contactPhone: value.contactPhone.replace(/\D/g, '').length > 1 ? value.contactPhone.trim() : null,
    }
    try {
      if (editingId.value) {
        const current = store.items.value.find(item => item.id === editingId.value)
        await store.update(editingId.value, { ...base, version: current?.version ?? 0 })
      }
      else {
        await store.create(base)
      }
      sheetOpen.value = false
    }
    catch (error) {
      refreshAfterConflict(error)
      handle(error, { form, messages: conflictMessages.value, title: t('org.branches.errors.saveFailed'), mapField })
    }
  },
})

const openNew = () => {
  editingId.value = null
  form.reset({ ...emptyValues })
  sheetOpen.value = true
}
const openEdit = (branch: OrgBranch) => {
  editingId.value = branch.id
  form.reset({
    name: branch.name,
    street: branch.street,
    building: branch.building,
    unit: branch.unit ?? '',
    comment: branch.comment ?? '',
    zoneId: branch.deliveryZoneId,
    contactName: branch.contactName ?? '',
    contactPhone: branch.contactPhone ?? '+7 ',
  })
  sheetOpen.value = true
}

/* ------------------------------------------------------------------ default / archive / restore */

const makeDefault = async (branch: OrgBranch) => {
  try {
    await store.update(branch.id, { isDefault: true, version: branch.version })
    toast({ title: t('org.branches.defaultSet', { name: branch.name }), tone: 'success' })
  }
  catch (error) {
    refreshAfterConflict(error)
    handle(error, { messages: conflictMessages.value, title: t('org.branches.errors.saveFailed') })
  }
}

const archiveTarget = ref<OrgBranch | null>(null)
const archiveOpen = computed({
  get: () => archiveTarget.value !== null,
  set: (value) => {
    if (!value) {
      archiveTarget.value = null
    }
  },
})
const confirmArchive = async () => {
  const target = archiveTarget.value
  if (!target) {
    return
  }
  try {
    await store.archive(target.id)
    archiveTarget.value = null
    showArchived.value = true
  }
  catch (error) {
    archiveTarget.value = null
    refreshAfterConflict(error)
    handle(error, { messages: conflictMessages.value, title: t('org.branches.errors.archiveFailed') })
  }
}
const restore = async (branch: OrgBranch) => {
  try {
    await store.restore(branch.id)
  }
  catch (error) {
    refreshAfterConflict(error)
    handle(error, { messages: conflictMessages.value, title: t('org.branches.errors.restoreFailed') })
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :title="t('org.branches.title')"
      :description="isCafe ? t('org.branches.description') : undefined"
    >
      <template
        v-if="isCafe && canManage && viewState === 'ready'"
        #actions
      >
        <div class="hidden md:block">
          <OButton
            icon-left="plus"
            @click="openNew"
          >
            {{ t('org.branches.add') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <!-- Supplier: no branches -->
    <OCard
      v-if="!isCafe"
      padding="lg"
    >
      <OEmptyState
        icon="store"
        :title="t('org.branches.supplierTitle')"
        :description="t('org.branches.supplierBody')"
      >
        <template #actions>
          <OButton
            to="/supplier/delivery"
            variant="secondary"
          >
            {{ t('org.branches.supplierAction') }}
          </OButton>
        </template>
      </OEmptyState>
    </OCard>

    <template v-else>
      <OAlert
        v-if="viewState === 'error'"
        tone="error"
        :title="t('org.error.title')"
      >
        {{ t('org.error.body') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="reload"
          >
            {{ t('org.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <div
        v-else-if="viewState === 'loading'"
        class="grid gap-4 @3xl:grid-cols-2"
        aria-busy="true"
      >
        <OSpinner
          class="col-span-full self-start"
          :label="t('org.loading')"
        />
        <OSkeleton
          v-for="n in 3"
          :key="n"
          shape="block"
          height="13rem"
        />
      </div>

      <div
        v-else
        class="flex flex-col gap-8"
      >
        <OAlert
          v-if="!canManage"
          tone="info"
          icon="lock"
        >
          {{ t('org.branches.readOnly') }}
        </OAlert>

        <OCard
          v-if="active.length === 0"
          padding="lg"
        >
          <OEmptyState
            icon="pin"
            :title="t('org.branches.emptyTitle')"
            :description="canManage ? t('org.branches.emptyBody') : t('org.branches.emptyBodyReadOnly')"
          >
            <template
              v-if="canManage"
              #actions
            >
              <OButton
                icon-left="plus"
                @click="openNew"
              >
                {{ t('org.branches.add') }}
              </OButton>
            </template>
          </OEmptyState>
        </OCard>

        <ul
          v-else
          class="grid gap-4 @3xl:grid-cols-2"
          :aria-label="t('org.branches.listLabel')"
        >
          <li
            v-for="branch in active"
            :key="branch.id"
            class="min-w-0"
          >
            <OCard
              as="article"
              class="h-full"
            >
              <template #header>
                <h3 class="min-w-0 text-base font-semibold wrap-break-word text-ink">
                  {{ branch.name }}
                </h3>
                <OBadge
                  v-if="branch.isDefault"
                  tone="info"
                  icon="check"
                >
                  {{ t('org.branches.default') }}
                </OBadge>
              </template>

              <p class="flex items-start gap-2 text-sm text-ink">
                <OIcon
                  name="pin"
                  :size="16"
                  class="mt-0.5 shrink-0 text-muted"
                />
                <span class="min-w-0 wrap-break-word">{{ addressOf(branch) }}</span>
              </p>

              <p
                v-if="branch.zoneName"
                class="flex items-start gap-2 text-sm text-ink"
              >
                <OIcon
                  name="truck"
                  :size="16"
                  class="mt-0.5 shrink-0 text-muted"
                />
                <span>{{ t('org.branches.zone', { zone: branch.zoneName }) }}</span>
              </p>
              <p
                v-else
                class="flex items-start gap-2 rounded-field bg-warn-bg p-3 text-sm text-warn"
                role="note"
              >
                <OIcon
                  name="alert"
                  :size="16"
                  class="mt-0.5 shrink-0"
                />
                <span>{{ t('org.branches.noZone') }}</span>
              </p>

              <p class="flex items-start gap-2 text-sm text-muted">
                <OIcon
                  name="user"
                  :size="16"
                  class="mt-0.5 shrink-0"
                />
                <span v-if="branch.contactName || branch.contactPhone">
                  {{ [branch.contactName, branch.contactPhone].filter(Boolean).join(' · ') }}
                </span>
                <span v-else>{{ t('org.branches.noContact') }}</span>
              </p>
              <p
                v-if="branch.comment"
                class="text-xs text-muted"
              >
                {{ t('org.branches.courierNote', { note: branch.comment }) }}
              </p>

              <template
                v-if="canManage"
                #footer
              >
                <OButton
                  variant="secondary"
                  size="sm"
                  :aria-label="t('org.branches.editLabel', { name: branch.name })"
                  @click="openEdit(branch)"
                >
                  {{ t('org.branches.edit') }}
                </OButton>
                <OButton
                  v-if="!branch.isDefault"
                  variant="ghost"
                  size="sm"
                  :aria-label="t('org.branches.makeDefaultLabel', { name: branch.name })"
                  @click="makeDefault(branch)"
                >
                  {{ t('org.branches.makeDefault') }}
                </OButton>
                <OButton
                  variant="ghost"
                  size="sm"
                  :disabled="branch.isDefault"
                  :aria-label="t('org.branches.archiveLabel', { name: branch.name })"
                  class="ml-auto"
                  @click="archiveTarget = branch"
                >
                  {{ t('org.branches.archive') }}
                </OButton>
              </template>
            </OCard>
          </li>
        </ul>
        <p
          v-if="canManage && active.some(branch => branch.isDefault)"
          class="-mt-4 text-xs text-muted"
        >
          {{ t('org.branches.defaultArchiveNote') }}
        </p>

        <!-- Archive -->
        <section
          v-if="archived.length"
          aria-labelledby="branches-archive"
          class="flex flex-col gap-3"
        >
          <h2 id="branches-archive">
            <button
              type="button"
              class="inline-flex min-h-11 items-center gap-2 rounded-control text-sm font-semibold text-ink"
              :aria-expanded="showArchived"
              aria-controls="branches-archive-list"
              @click="showArchived = !showArchived"
            >
              <OIcon
                name="chevron"
                :size="16"
                :class="['transition-transform duration-short', showArchived && 'rotate-90']"
              />
              {{ t('org.branches.archiveTitle', { count: archived.length }) }}
            </button>
          </h2>
          <ul
            v-show="showArchived"
            id="branches-archive-list"
            class="divide-y divide-line rounded-component border border-line bg-surface"
          >
            <li
              v-for="branch in archived"
              :key="branch.id"
              class="flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3"
            >
              <div class="min-w-0 flex-1 basis-48">
                <p class="text-sm font-medium wrap-break-word text-ink">
                  {{ branch.name }}
                </p>
                <p class="text-xs wrap-break-word text-muted">
                  {{ addressOf(branch) }}
                </p>
              </div>
              <OBadge icon="folder">
                {{ t('org.branches.archived') }}
              </OBadge>
              <OButton
                v-if="canManage"
                variant="secondary"
                size="sm"
                :aria-label="t('org.branches.restoreLabel', { name: branch.name })"
                @click="restore(branch)"
              >
                {{ t('org.branches.restore') }}
              </OButton>
            </li>
          </ul>
        </section>
      </div>
    </template>

    <OMobileAction v-if="isCafe && canManage && viewState === 'ready'">
      <OButton
        block
        icon-left="plus"
        @click="openNew"
      >
        {{ t('org.branches.add') }}
      </OButton>
    </OMobileAction>

    <!-- Add / edit -->
    <OSheet
      v-model:open="sheetOpen"
      :title="editingId ? t('org.branches.sheet.editTitle') : t('org.branches.sheet.newTitle')"
      :description="t('org.branches.sheet.description')"
    >
      <OForm :form="form">
        <OFormInput
          name="name"
          :label="t('org.branches.sheet.name')"
          :hint="t('org.branches.sheet.nameHint')"
          required
        />
        <fieldset class="m-0 flex min-w-0 flex-col gap-4 border-0 p-0">
          <legend class="mb-1 p-0 text-xs font-semibold text-ink">
            {{ t('org.branches.sheet.addressTitle') }}
          </legend>
          <OFormInput
            name="street"
            :label="t('org.branches.sheet.street')"
            autocomplete="off"
            required
          />
          <div class="grid grid-cols-2 gap-4">
            <OFormInput
              name="building"
              :label="t('org.branches.sheet.building')"
              autocomplete="off"
              required
            />
            <OFormInput
              name="unit"
              :label="t('org.branches.sheet.unit')"
              autocomplete="off"
            />
          </div>
          <OFormTextarea
            name="comment"
            :label="t('org.branches.sheet.comment')"
            :hint="t('org.branches.sheet.commentHint')"
            :rows="3"
            :maxlength="500"
            counter
          />
        </fieldset>
        <OFormSelect
          name="zoneId"
          :label="t('org.branches.sheet.zone')"
          :hint="t('org.branches.sheet.zoneHint')"
          :options="zoneOptions"
          :placeholder="t('org.branches.sheet.zonePlaceholder')"
        />
        <fieldset class="m-0 flex min-w-0 flex-col gap-4 border-0 p-0">
          <legend class="mb-1 p-0 text-xs font-semibold text-ink">
            {{ t('org.branches.sheet.contactTitle') }}
          </legend>
          <OFormInput
            name="contactName"
            :label="t('org.branches.sheet.contactName')"
            autocomplete="off"
          />
          <OFormInput
            name="contactPhone"
            type="tel"
            :label="t('auth.common.phone')"
            autocomplete="off"
            inputmode="tel"
            placeholder="+7 700 000 00 00"
          />
        </fieldset>
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="secondary"
            @click="sheetOpen = false"
          >
            {{ t('org.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('org.branches.sheet.save') }}</OFormSubmit>
        </div>
      </OForm>
    </OSheet>

    <!-- Archive confirm -->
    <ODialog
      v-model:open="archiveOpen"
      size="sm"
      :title="t('org.branches.archiveDialog.title', { name: archiveTarget?.name ?? '' })"
      :description="t('org.branches.archiveDialog.description')"
    >
      <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <OButton
          variant="secondary"
          @click="archiveOpen = false"
        >
          {{ t('org.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="confirmArchive"
        >
          {{ t('org.branches.archiveDialog.confirm') }}
        </OButton>
      </div>
    </ODialog>
  </div>
</template>
