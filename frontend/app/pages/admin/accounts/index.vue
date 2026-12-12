<script setup lang="ts">
import type { AdminAccountKind } from '~/utils/api-types-admin-platform'
import { ALL, filterValue, triState, withAll } from '~/utils/admin-view'
import { formatDateTime } from '~/utils/format'

/**
 * /admin/accounts (D-42): every user account with its organizations. Search by e-mail, name, phone or organization;
 * filters by kind and blocked. «Создать аккаунт» opens the creation dialog that ends in a one-time password.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
useHead({ title: () => t('admin.accounts.title') })
useOperatorGuard()
const api = useAdminApi()

const list = useAdminList(
  query => api.accounts.list({
    q: query.q,
    kind: filterValue<AdminAccountKind>(query.kind),
    blocked: triState(query.blocked),
    sort: 'createdAt',
    page: query.page,
    size: query.size,
  }),
  { q: '', kind: routeParam(route.query.kind) ?? ALL, blocked: ALL },
)

const kindOptions = computed(() => withAll(t('admin.accounts.allKinds'), (['CAFE', 'SUPPLIER', 'STAFF', 'NONE'] as const).map(value => ({ value, label: t(`admin.accounts.kinds.${value}`) }))))
const blockedOptions = computed(() => withAll(t('admin.accounts.allBlocked'), [
  { value: 'NO', label: t('admin.accounts.active') },
  { value: 'YES', label: t('admin.accounts.blocked') },
]))
const columns = computed(() => [
  { key: 'displayName', label: t('admin.accounts.columns.name') },
  { key: 'email', label: t('admin.accounts.columns.email') },
  { key: 'kind', label: t('admin.accounts.columns.kind') },
  { key: 'organizations', label: t('admin.accounts.columns.organizations') },
  { key: 'lastLoginAt', label: t('admin.accounts.columns.lastLogin') },
  { key: 'blocked', label: t('admin.accounts.columns.status') },
])

const createOpen = ref(false)
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.accounts.title')"
      :description="$t('admin.accounts.description')"
    >
      <template #actions>
        <OButton
          icon-left="plus"
          @click="createOpen = true"
        >
          {{ $t('admin.accounts.create') }}
        </OButton>
      </template>
    </OPageHeader>
    <div class="flex min-w-0 flex-col gap-5">
      <div class="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-3">
        <OInput
          v-model="list.filters.q"
          type="search"
          icon-left="search"
          clearable
          class="sm:col-span-1"
          :label="$t('admin.common.search')"
          :placeholder="$t('admin.accounts.searchPlaceholder')"
        />
        <OSelect
          v-model="list.filters.kind"
          :label="$t('admin.accounts.kindLabel')"
          :options="kindOptions"
        />
        <OSelect
          v-model="list.filters.blocked"
          :label="$t('admin.accounts.blockedLabel')"
          :options="blockedOptions"
        />
      </div>
      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.accounts.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-displayName="{ row }">
          <NuxtLink
            :to="`/admin/accounts/${row.id}`"
            class="font-semibold wrap-break-word text-action underline-offset-2 hover:underline"
          >
            {{ row.displayName }}
          </NuxtLink>
        </template>
        <template #cell-email="{ row }">
          <span class="wrap-break-word">{{ row.email }}</span>
        </template>
        <template #cell-kind="{ row }">
          {{ $t(`admin.accounts.kinds.${row.kind}`) }}
        </template>
        <template #cell-organizations="{ row }">
          <span v-if="row.organizations.length">{{ row.organizations.map(item => item.name).join(', ') }}</span>
          <span
            v-else
            class="text-muted"
          >—</span>
        </template>
        <template #cell-lastLoginAt="{ row }">
          <template v-if="row.lastLoginAt">
            {{ formatDateTime(row.lastLoginAt) }}
          </template>
          <span
            v-else
            class="text-muted"
          >{{ $t('admin.accounts.neverSignedIn') }}</span>
        </template>
        <template #cell-blocked="{ row }">
          <OBadge
            :tone="row.blocked ? 'error' : 'success'"
            size="sm"
          >
            {{ row.blocked ? $t('admin.accounts.blocked') : $t('admin.accounts.active') }}
          </OBadge>
        </template>
      </OAdminList>
    </div>
    <OAdminAccountFormDialog
      v-model:open="createOpen"
      mode="create"
      :api="api"
      @done="list.refresh()"
    />
  </div>
</template>
