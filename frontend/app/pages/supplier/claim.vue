<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoSession } from '~/mocks/session'
import { demoUnmanagedProfiles, useDemoRetry, type UnmanagedProfile } from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'

/**
 * Заявка на управление существующим профилем (F-SUP-03, S-01, OPEN-02). Оператор создал страницу
 * поставщика из открытых источников; её владелец может попросить передать управление.
 * Совпадение названия или БИН само по себе управление не даёт: нужны документы и ручная проверка.
 * Макет: поиск идёт по демо-списку, заявка никуда не отправляется.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.claim.title') })

const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()

const query = ref('')
const sent = ref(false)

const profiles = computed<UnmanagedProfile[]>(() => (viewState.value === 'empty' ? [] : demoUnmanagedProfiles))
const found = computed(() => {
  const text = query.value.trim().toLowerCase()
  const digits = text.replace(/\D/g, '')
  if (text === '') {
    return profiles.value
  }
  return profiles.value.filter(profile => profile.name.toLowerCase().includes(text) || (digits.length > 0 && profile.bin?.includes(digits)))
})

type PickedFile = { name: string, size: number }

const schema = z.object({
  profileId: z.string().min(1, t('supplierCabinet.claim.errors.profile')),
  files: z.array(z.object({ name: z.string(), size: z.number() })).min(1, t('supplierCabinet.claim.errors.files')),
  comment: z.string().max(500, t('supplierCabinet.claim.errors.comment')),
})

const form = useForm({
  defaultValues: { profileId: '', files: [] as PickedFile[], comment: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: () => {
    sent.value = true
    toast({
      title: t('supplierCabinet.claim.sent.toastTitle'),
      description: t('supplierCabinet.claim.sent.toastBody'),
      tone: 'info',
    })
  },
})

const selectedId = useSelector(form.store, state => state.values.profileId)
const selected = computed(() => profiles.value.find(profile => profile.id === selectedId.value) ?? null)

const transferFacts = computed(() => {
  const profile = selected.value
  if (!profile) {
    return []
  }
  return [
    { term: t('supplierCabinet.claim.transfer.offers'), value: String(profile.offersCount) },
    { term: t('supplierCabinet.claim.transfer.documents'), value: String(profile.documentsCount) },
    { term: t('supplierCabinet.claim.transfer.terms'), value: profile.hasDeliveryTerms ? t('supplierCabinet.claim.transfer.termsYes') : t('supplierCabinet.claim.transfer.termsNo') },
    { term: t('supplierCabinet.claim.transfer.source'), value: profile.source, hint: t('supplierCabinet.claim.transfer.sourceHint') },
  ]
})

const sizeLabel = (size: number) => (size >= 1_000_000
  ? t('supplierCabinet.verification.sizeMb', { size: (size / 1_000_000).toFixed(1).replace('.', ',') })
  : t('supplierCabinet.verification.sizeKb', { size: Math.max(1, Math.round(size / 1000)) }))
const addFiles = (current: unknown, files: File[]): PickedFile[] => [
  ...(Array.isArray(current) ? (current as PickedFile[]) : []),
  ...files.map(file => ({ name: file.name, size: file.size })),
]
const removeFile = (current: unknown, index: number): PickedFile[] =>
  (Array.isArray(current) ? (current as PickedFile[]) : []).filter((_, position) => position !== index)
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.claim.title')"
      :description="$t('supplierCabinet.claim.description')"
      :back="{ to: '/supplier/verification', label: $t('supplierCabinet.claim.back') }"
    />

    <OEmptyState
      v-if="!can('PROFILE_MANAGE')"
      kind="no-data"
      icon="lock"
      :title="$t('supplierCabinet.common.noAccessTitle')"
      :description="$t('supplierCabinet.claim.noAccess')"
    >
      <template #actions>
        <OButton
          to="/supplier"
          variant="secondary"
        >
          {{ $t('supplierCabinet.common.backToOverview') }}
        </OButton>
      </template>
    </OEmptyState>

    <div
      v-else-if="viewState === 'loading'"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <OSkeleton
        shape="block"
        height="4rem"
      />
      <OSkeleton
        shape="block"
        height="10rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="sent"
      class="flex max-w-3xl flex-col gap-4"
    >
      <OAlert
        tone="success"
        :title="$t('supplierCabinet.claim.sent.title')"
      >
        {{ $t('supplierCabinet.claim.sent.body', { name: selected?.name ?? '' }) }}
      </OAlert>
      <div class="flex flex-wrap gap-2">
        <OButton
          to="/supplier/verification"
          icon-right="arrow"
        >
          {{ $t('supplierCabinet.claim.sent.toVerification') }}
        </OButton>
        <OButton
          to="/supplier"
          variant="secondary"
        >
          {{ $t('supplierCabinet.common.backToOverview') }}
        </OButton>
      </div>
    </div>

    <div
      v-else
      class="flex max-w-3xl flex-col gap-6"
    >
      <OAlert
        tone="info"
        :title="$t('supplierCabinet.claim.rule.title')"
      >
        {{ $t('supplierCabinet.claim.rule.body') }}
      </OAlert>

      <section
        aria-labelledby="claim-search"
        class="flex flex-col gap-3"
      >
        <h2
          id="claim-search"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('supplierCabinet.claim.search.title') }}
        </h2>
        <OInput
          v-model="query"
          type="search"
          icon-left="search"
          clearable
          :label="$t('supplierCabinet.claim.search.label')"
          :placeholder="$t('supplierCabinet.claim.search.placeholder')"
          :hint="$t('supplierCabinet.claim.search.hint')"
          inputmode="search"
        />
      </section>

      <OForm
        id="claim-form"
        :form="form"
        class="gap-6"
      >
        <OFormField
          v-slot="field"
          name="profileId"
          :label="$t('supplierCabinet.claim.search.results')"
          fieldset
          required
        >
          <OEmptyState
            v-if="profiles.length === 0"
            kind="no-data"
            icon="store"
            :title="$t('supplierCabinet.claim.empty.title')"
            :description="$t('supplierCabinet.claim.empty.description')"
          >
            <template #actions>
              <OButton
                to="/supplier/verification"
                variant="secondary"
              >
                {{ $t('supplierCabinet.claim.empty.action') }}
              </OButton>
            </template>
          </OEmptyState>
          <OEmptyState
            v-else-if="found.length === 0"
            kind="nothing-found"
            :description="$t('supplierCabinet.claim.search.nothing')"
          />
          <ul
            v-else
            class="grid grid-cols-1 gap-3 @3xl:grid-cols-2"
          >
            <li
              v-for="profile in found"
              :key="profile.id"
              class="min-w-0"
            >
              <OCard
                as="button"
                interactive
                class="h-full w-full"
                :variant="field.value === profile.id ? 'mint' : 'plain'"
                :aria-pressed="field.value === profile.id"
                @click="field.setValue(profile.id); field.onBlur()"
              >
                <span class="flex items-start justify-between gap-2">
                  <span class="min-w-0 text-sm font-semibold text-ink">{{ profile.name }}</span>
                  <OBadge
                    v-if="field.value === profile.id"
                    tone="success"
                    icon="check"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.claim.search.selected') }}
                  </OBadge>
                </span>
                <span class="text-xs text-muted">
                  {{ profile.bin ? $t('supplierCabinet.claim.search.bin', { bin: profile.bin }) : $t('supplierCabinet.claim.search.binUnknown') }}
                </span>
                <span class="text-xs text-muted">{{ profile.categories.join(' · ') }}</span>
                <span class="text-xs text-muted">{{ $t('supplierCabinet.claim.search.offers', { count: profile.offersCount }) }}</span>
              </OCard>
            </li>
          </ul>
        </OFormField>

        <section
          v-if="selected"
          aria-labelledby="claim-transfer"
        >
          <OCard>
            <h2
              id="claim-transfer"
              class="font-display text-base font-semibold text-ink"
            >
              {{ $t('supplierCabinet.claim.transfer.title', { name: selected.name }) }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('supplierCabinet.claim.transfer.description') }}
            </p>
            <ODescriptionList :items="transferFacts" />
          </OCard>
        </section>

        <section
          aria-labelledby="claim-evidence"
          class="flex flex-col gap-4"
        >
          <h2
            id="claim-evidence"
            class="font-display text-base font-semibold text-ink"
          >
            {{ $t('supplierCabinet.claim.evidence.title') }}
          </h2>
          <OFormField
            v-slot="field"
            name="files"
            :label="$t('supplierCabinet.claim.evidence.files')"
            required
            fieldset
          >
            <div class="flex flex-col gap-3">
              <OFileUpload
                accept=".pdf,.jpg,.jpeg,.png"
                :max-size-mb="10"
                multiple
                :label="$t('supplierCabinet.claim.evidence.uploadLabel')"
                :hint="$t('supplierCabinet.claim.evidence.uploadHint')"
                @select="field.setValue(addFiles(field.value, $event)); field.onBlur()"
              />
              <ul
                v-if="Array.isArray(field.value) && field.value.length > 0"
                class="flex flex-col gap-2"
              >
                <li
                  v-for="(file, index) in (field.value as PickedFile[])"
                  :key="`${index}-${file.name}`"
                  class="flex min-w-0 items-center gap-3 rounded-field border border-line bg-canvas px-3 py-2"
                >
                  <OIcon
                    name="file"
                    tone="mint"
                    :size="16"
                  />
                  <span class="min-w-0 flex-1 text-sm break-all text-ink">
                    {{ file.name }}
                    <span class="block text-xs text-muted">{{ sizeLabel(file.size) }}</span>
                  </span>
                  <OButton
                    icon="x"
                    variant="ghost"
                    size="sm"
                    :label="$t('supplierCabinet.verification.new.removeFile', { name: file.name })"
                    @click="field.setValue(removeFile(field.value, index))"
                  />
                </li>
              </ul>
            </div>
          </OFormField>
          <OFormTextarea
            name="comment"
            :label="$t('supplierCabinet.claim.evidence.comment')"
            :hint="$t('supplierCabinet.claim.evidence.commentHint')"
            :rows="3"
            :maxlength="500"
            counter
          />
          <div>
            <OFormSubmit
              icon-left="shield"
              class="max-md:hidden"
            >
              {{ $t('supplierCabinet.claim.submit') }}
            </OFormSubmit>
          </div>
        </section>
      </OForm>
    </div>

    <OMobileAction v-if="can('PROFILE_MANAGE') && viewState === 'ready' && !sent">
      <OButton
        type="submit"
        form="claim-form"
        block
        icon-left="shield"
      >
        {{ $t('supplierCabinet.claim.submit') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
