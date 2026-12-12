<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { Organization } from '~/utils/api-types'

/**
 * F-ORG-02 · D-14, D-42. The organization: its name can be changed with ORGANIZATION_UPDATE
 * (`PATCH /api/organizations/{id}` with `version`), otherwise the page is read-only. The other requisites, ownership
 * transfer and deletion are not shown: they have no screens on the real API yet.
 */
const { t } = useI18n()
useHead({ title: () => t('org.settings.meta') })

const api = useApi()
const session = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()

const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
const canEdit = computed(() => session.can('ORGANIZATION_UPDATE'))
const organization = ref<Organization | null>(null)
const failed = ref(false)
const loading = ref(true)

const schema = z.object({
  name: z.string().trim().min(1, t('auth.errors.orgNameRequired')).max(200, t('auth.errors.nameMax')),
})
const form = useForm({
  defaultValues: { name: '' },
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    if (!organization.value) {
      return
    }
    try {
      organization.value = await api<Organization>(`/api/organizations/${organization.value.id}`, {
        method: 'PATCH',
        body: { name: value.name.trim(), version: organization.value.version },
      })
      form.reset({ name: organization.value.name })
      await session.refresh()
      toast({ title: t('org.settings.saved'), tone: 'success' })
    }
    catch (error) {
      handle(error, {
        form,
        title: t('org.settings.failed'),
        messages: { CONCURRENT_MODIFICATION: t('org.settings.stale') },
      })
      if (toApiError(error).code === 'CONCURRENT_MODIFICATION') {
        await load()
      }
    }
  },
})

const load = async (): Promise<void> => {
  if (!organizationId.value) {
    return
  }
  loading.value = true
  failed.value = false
  try {
    organization.value = await api<Organization>(`/api/organizations/${organizationId.value}`)
    form.reset({ name: organization.value.name })
  }
  catch {
    failed.value = true
  }
  finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<template>
  <div>
    <OPageHeader
      :title="t('org.settings.title')"
      :description="canEdit ? t('org.settings.description') : t('org.settings.descriptionReadOnly')"
    />

    <OAlert
      v-if="failed"
      tone="error"
      :title="t('org.error.title')"
    >
      {{ t('org.error.body') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          @click="load"
        >
          {{ t('org.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="loading"
      class="grid max-w-3xl gap-6"
      aria-busy="true"
    >
      <OSpinner
        class="self-start"
        :label="t('org.loading')"
      />
      <OSkeleton
        shape="block"
        height="10rem"
      />
    </div>

    <OCard
      v-else-if="organization"
      as="section"
      aria-labelledby="org-requisites"
      padding="lg"
      class="max-w-3xl"
    >
      <h2
        id="org-requisites"
        class="font-display text-lg font-semibold text-ink"
      >
        {{ t('org.settings.requisites') }}
      </h2>
      <OForm
        v-if="canEdit"
        :form="form"
      >
        <OFormInput
          name="name"
          :label="t('org.settings.fields.name')"
          :hint="t('org.settings.nameHint')"
          autocomplete="organization"
          required
        />
        <OFormSubmit class="self-start">
          {{ t('org.settings.save') }}
        </OFormSubmit>
      </OForm>
      <ODescriptionList
        v-else
        :items="[{ term: t('org.settings.fields.name'), value: organization.name }]"
      />
      <p class="text-xs text-muted">
        {{ t(`org.settings.type.${organization.type}`) }}
      </p>
    </OCard>
  </div>
</template>
