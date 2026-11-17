/**
 * Demo session for page mockups. NOT authentication: the role is picked in the account menu
 * so reviewers can see every cabinet. Real code reads `GET /api/auth/me` (docs/api/01-identity.md)
 * and the server checks every permission; hiding a button here is only a convenience.
 */

import type { Permission } from '~/utils/permissions'
import type { AccountKind } from '~/utils/session'

export type { Permission }

export type DemoRole
  = | 'CAFE_OWNER' | 'CAFE_PURCHASER' | 'CAFE_ANALYST'
    | 'SUPPLIER_OWNER' | 'SUPPLIER_CATALOG_MANAGER'
    | 'OPERATOR'

export type { AccountKind }

export type DemoBranch = {
  id: string
  name: string
  address: string
  zone: string | null
  contactName: string | null
  contactPhone: string | null
  isDefault: boolean
}

type RoleDefinition = {
  kind: AccountKind
  /** i18n key of the role name (shell.roles.*). */
  labelKey: string
  permissions: Permission[]
}

const CAFE_READ: Permission[] = ['ORGANIZATION_READ', 'CATALOG_READ', 'PURCHASES_READ', 'SUPPLIERS_READ']

// Mirrors the role matrix in docs/api/01-identity.md#права.
const ROLES: Record<DemoRole, RoleDefinition> = {
  CAFE_OWNER: {
    kind: 'CAFE',
    labelKey: 'shell.roles.cafeOwner',
    permissions: [...CAFE_READ, 'ORGANIZATION_UPDATE', 'ORGANIZATION_DELETE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'BRANCHES_MANAGE', 'PURCHASES_EDIT', 'SUPPLIERS_MANAGE', 'REPORTS_READ'],
  },
  CAFE_PURCHASER: {
    kind: 'CAFE',
    labelKey: 'shell.roles.cafePurchaser',
    permissions: [...CAFE_READ, 'PURCHASES_EDIT'],
  },
  CAFE_ANALYST: {
    kind: 'CAFE',
    labelKey: 'shell.roles.cafeAnalyst',
    permissions: [...CAFE_READ, 'REPORTS_READ'],
  },
  SUPPLIER_OWNER: {
    kind: 'SUPPLIER',
    labelKey: 'shell.roles.supplierOwner',
    permissions: ['ORGANIZATION_READ', 'ORGANIZATION_UPDATE', 'ORGANIZATION_DELETE', 'PROFILE_MANAGE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'SUPPLIER_DATA_READ', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE', 'REPORTS_READ'],
  },
  SUPPLIER_CATALOG_MANAGER: {
    kind: 'SUPPLIER',
    labelKey: 'shell.roles.supplierCatalogManager',
    permissions: ['ORGANIZATION_READ', 'SUPPLIER_DATA_READ', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE'],
  },
  OPERATOR: {
    kind: 'STAFF',
    labelKey: 'shell.roles.operator',
    permissions: [],
  },
}

export const DEMO_ROLES = Object.keys(ROLES) as DemoRole[]

export const roleDefinition = (role: DemoRole): RoleDefinition => ROLES[role]

export { homePathFor } from '~/utils/session'

export const demoBranches: DemoBranch[] = [
  { id: 'br-abay', name: 'Кафе на Абая', address: 'Алматы, пр. Абая, 10 (демо)', zone: 'Алмалинский район', contactName: 'Айгерим', contactPhone: '+7 700 000 00 01', isDefault: true },
  { id: 'br-dostyk', name: 'Кафе на Достык', address: 'Алматы, пр. Достык, 50 (демо)', zone: 'Медеуский район', contactName: null, contactPhone: null, isDefault: false },
  { id: 'br-new', name: 'Новая точка', address: 'Алматы, адрес уточняется (демо)', zone: null, contactName: null, contactPhone: null, isDefault: false },
]

const ORGANIZATIONS: Record<AccountKind, { id: string, name: string }> = {
  CAFE: { id: 'org-cafe', name: 'Кофейня «Пример»' },
  SUPPLIER: { id: 'org-supplier', name: 'Поставщик A' },
  STAFF: { id: 'org-staff', name: 'OptiBuy' },
}

const PEOPLE: Record<AccountKind, { displayName: string, email: string }> = {
  CAFE: { displayName: 'Айгерим Демо', email: 'cafe@example.test' },
  SUPPLIER: { displayName: 'Ержан Демо', email: 'supplier@example.test' },
  STAFF: { displayName: 'Оператор Демо', email: 'operator@example.test' },
}

/** Demo roles exist only on the test stand: `NUXT_PUBLIC_DEV_PAGES=true` and a role picked in the account menu. */
export const useDemoRole = () => {
  const config = useRuntimeConfig()
  const cookie = useCookie<DemoRole | null>('optibuy-demo-role', { default: () => null, sameSite: 'lax' })
  const role = computed<DemoRole | null>(() => (config.public.devPages && cookie.value && cookie.value in ROLES ? cookie.value : null))
  const set = (next: DemoRole | null) => {
    cookie.value = next
  }
  return { role, set, enabled: Boolean(config.public.devPages) }
}

type SessionDefinition = { kind: AccountKind, labelKey: string, permissions: Permission[] }

/**
 * What the cabinet shell and pages read about the current user. With a real session
 * (`GET /api/auth/me`) it is the real account, organization and branches; only on the test stand
 * (dev pages on) a reviewer may switch a demo role, which then replaces them.
 * The demo data inside pages stays demo until their own API tasks land.
 */
export const useDemoSession = () => {
  const demo = useDemoRole()
  const real = useSession()
  const realBranches = useBranches()
  const branchId = useCookie<string>('optibuy-demo-branch', { default: () => demoBranches[0]!.id, sameSite: 'lax' })

  const isDemo = computed(() => demo.role.value !== null)

  const role = computed<string>(() => demo.role.value ?? real.activeMembership.value?.role ?? 'CAFE_OWNER')
  const definition = computed<SessionDefinition>(() => {
    if (demo.role.value) {
      return ROLES[demo.role.value]
    }
    const kind = real.kind.value ?? 'CAFE'
    return {
      kind,
      labelKey: kind === 'STAFF' ? 'shell.roles.operator' : `org.roles.${real.activeMembership.value?.role ?? 'MEMBER'}`,
      permissions: real.permissions.value,
    }
  })
  const kind = computed<AccountKind>(() => definition.value.kind)
  const organization = computed(() => {
    if (demo.role.value) {
      return ORGANIZATIONS[kind.value]
    }
    const active = real.activeMembership.value
    return active ? { id: active.organizationId, name: active.organizationName } : ORGANIZATIONS[kind.value]
  })
  const me = computed(() => {
    if (demo.role.value) {
      return PEOPLE[kind.value]
    }
    return { displayName: real.me.value?.displayName ?? '', email: real.me.value?.email ?? '' }
  })

  const branches = computed<DemoBranch[]>(() => {
    if (demo.role.value) {
      return kind.value === 'CAFE' ? demoBranches : []
    }
    return kind.value === 'CAFE'
      ? realBranches.active.value.map(branch => ({
          id: branch.id,
          name: branch.name,
          address: [branch.address.street, branch.address.building].filter(Boolean).join(', '),
          zone: branch.deliveryZoneName,
          contactName: branch.contactName,
          contactPhone: branch.contactPhone,
          isDefault: branch.isDefault,
        }))
      : []
  })
  const currentBranch = computed(() => {
    if (demo.role.value) {
      return branches.value.find(branch => branch.id === branchId.value) ?? branches.value[0] ?? null
    }
    return branches.value.find(branch => branch.id === realBranches.current.value?.id) ?? null
  })

  const can = (permission: Permission): boolean => definition.value.permissions.includes(permission)

  const setRole = (next: DemoRole) => {
    demo.set(next)
  }
  const setBranch = (id: string) => {
    if (demo.role.value) {
      branchId.value = id
    }
    else {
      realBranches.select(id)
    }
  }

  return { role, kind, definition, organization, me, branches, currentBranch, can, setRole, setBranch, isDemo, demoEnabled: demo.enabled, clearDemo: () => demo.set(null) }
}
