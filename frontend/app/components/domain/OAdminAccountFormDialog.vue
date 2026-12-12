<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { AdminApplication, CreatedAccount } from '~/utils/api-types-admin-platform'
import type { AdminApi } from '~/utils/admin-api'
import { applyServerErrors } from '~/utils/forms'

/**
 * Creates an account in two ways (D-42): approving an application (`mode="approve"`, the e-mail, organization and phone
 * come from the application and stay editable, the contact person is typed) or by hand (`mode="create"`: cafe,
 * supplier or staff). After success the dialog shows the temporary password ONCE (<OOneTimePassword>); closing it
 * drops the password. `done` fires at once so the list behind reloads while the password is still on screen.
 */
const open = defineModel<boolean>('open', { default: false })

const props = defineProps<{
  mode: 'approve' | 'create'
  api: Pick<AdminApi, 'applications' | 'accounts'>
  application?: AdminApplication | null
}>()

const emit = defineEmits<{ done: [result: CreatedAccount], stale: [] }>()

const { t } = useI18n()
const { report } = useAdminErrors()
const formId = useId()
const siteUrl = useSiteUrl()

type Values = { email: string, displayName: string, phone: string, organizationName: string, kind: string }

const schema = z.object({
  email: z.string().trim().min(1, t('admin.accountForm.errors.email')).email(t('admin.accountForm.errors.email')).max(200, t('admin.accountForm.errors.max')),
  displayName: z.string().trim().min(1, t('admin.accountForm.errors.displayName')).max(200, t('admin.accountForm.errors.max')),
  phone: z.string().trim().max(40, t('admin.accountForm.errors.max')),
  organizationName: z.string().trim().max(200, t('admin.accountForm.errors.max')),
  kind: z.string(),
}).superRefine((value, context) => {
  if (props.mode === 'approve' && value.phone.length < 5) {
    context.addIssue({ code: 'custom', path: ['phone'], message: t('admin.accountForm.errors.phone') })
  }
  if (value.kind !== 'STAFF' && value.organizationName.length === 0) {
    context.addIssue({ code: 'custom', path: ['organizationName'], message: t('admin.accountForm.errors.organization') })
  }
})

const initial = (): Values => ({
  email: props.application?.email ?? '',
  displayName: '',
  phone: props.application?.phone ?? '',
  organizationName: props.application?.organizationName ?? '',
  kind: props.mode === 'approve' ? (props.application?.clientType ?? 'CAFE') : 'CAFE',
})

const created = ref<CreatedAccount | null>(null)

const form = useForm({
  defaultValues: initial(),
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const email = value.email.trim()
    const phone = value.phone.trim()
    try {
      const result = props.mode === 'approve' && props.application
        ? await props.api.applications.approve(props.application.id, {
            email, displayName: value.displayName.trim(), organizationName: value.organizationName.trim(), phone, version: props.application.version,
          })
        : await props.api.accounts.create({
            email,
            displayName: value.displayName.trim(),
            phone: phone || null,
            kind: value.kind as 'CAFE' | 'SUPPLIER' | 'STAFF',
            ...(value.kind === 'STAFF' ? {} : { organizationName: value.organizationName.trim() }),
          })
      created.value = result
      emit('done', result)
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.code === 'EMAIL_TAKEN') {
        applyServerErrors(form, { status: 409, code: error.code, errors: [{ field: 'email', message: t('admin.errors.EMAIL_TAKEN') }] })
      }
      else if (error.problem?.errors?.length) {
        applyServerErrors(form, error.problem)
      }
      else {
        const stale = await report(error, { messages: { APPLICATION_HANDLED: t('admin.applications.errors.handled') } })
        if (stale || error.code === 'APPLICATION_HANDLED' || error.code === 'NOT_FOUND') {
          emit('stale')
          open.value = false
        }
      }
    }
  },
})

watch(open, (isOpen) => {
  if (isOpen) {
    created.value = null
    form.reset(initial())
  }
  else {
    // The temporary password never outlives the dialog.
    created.value = null
  }
})

const kindValue = useSelector(form.store, state => state.values.kind)
const showOrganization = computed(() => props.mode === 'approve' || kindValue.value !== 'STAFF')
const kindOptions = computed(() => (['CAFE', 'SUPPLIER', 'STAFF'] as const).map(value => ({ value, label: t(`admin.accounts.kinds.${value}`) })))
const title = computed(() => (created.value
  ? t('admin.accountForm.createdTitle')
  : props.mode === 'approve' ? t('admin.accountForm.approveTitle') : t('admin.accountForm.createTitle')))
</script>

<template>
  <ODialog
    v-model:open="open"
    size="lg"
    :title="title"
    :description="created ? undefined : (props.mode === 'approve' ? $t('admin.accountForm.approveDescription') : $t('admin.accountForm.createDescription'))"
  >
    <OOneTimePassword
      v-if="created"
      :login="created.account.email"
      :password="created.temporaryPassword"
      :site-url="siteUrl"
    />
    <OForm
      v-else
      :id="formId"
      :form="form"
      class="gap-4"
    >
      <OFormSelect
        v-if="props.mode === 'create'"
        name="kind"
        :label="$t('admin.accountForm.kind')"
        :options="kindOptions"
        required
      />
      <OFormInput
        name="email"
        type="email"
        autocomplete="off"
        :label="$t('admin.accountForm.email')"
        required
      />
      <OFormInput
        name="displayName"
        autocomplete="off"
        :label="$t('admin.accountForm.displayName')"
        :hint="$t('admin.accountForm.displayNameHint')"
        required
      />
      <OFormInput
        v-if="showOrganization"
        name="organizationName"
        autocomplete="off"
        :label="$t('admin.accountForm.organizationName')"
        required
      />
      <OFormInput
        name="phone"
        type="tel"
        autocomplete="off"
        :label="$t('admin.accountForm.phone')"
        :required="props.mode === 'approve'"
      />
    </OForm>
    <template #footer>
      <template v-if="created">
        <OButton @click="open = false">
          {{ $t('admin.accountForm.done') }}
        </OButton>
      </template>
      <template v-else>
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
          {{ props.mode === 'approve' ? $t('admin.accountForm.approveSubmit') : $t('admin.accountForm.createSubmit') }}
        </OButton>
      </template>
    </template>
  </ODialog>
</template>
