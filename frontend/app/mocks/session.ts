/**
 * Demo session for page mockups. NOT authentication: the role is picked in the account menu
 * so reviewers can see every cabinet. Real code reads `GET /api/auth/me` (docs/api/01-identity.md)
 * and the server checks every permission; hiding a button here is only a convenience.
 */

import type { Permission } from '~/utils/permissions'

export type { Permission }

export type DemoRole
  = | 'CAFE_OWNER' | 'CAFE_PURCHASER' | 'CAFE_ANALYST'
    | 'SUPPLIER_OWNER' | 'SUPPLIER_CATALOG_MANAGER'
    | 'OPERATOR'

export type AccountKind = 'CAFE' | 'SUPPLIER' | 'STAFF'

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

/** Where a role lands after switching: its own home. */
export const homePathFor = (kind: AccountKind): string =>
  kind === 'SUPPLIER' ? '/supplier' : kind === 'STAFF' ? '/admin' : '/'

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

export const useDemoSession = () => {
  const role = useCookie<DemoRole>('optibuy-demo-role', { default: () => 'CAFE_OWNER', sameSite: 'lax' })
  const branchId = useCookie<string>('optibuy-demo-branch', { default: () => demoBranches[0]!.id, sameSite: 'lax' })

  const definition = computed(() => ROLES[role.value] ?? ROLES.CAFE_OWNER)
  const kind = computed(() => definition.value.kind)
  const organization = computed(() => ORGANIZATIONS[kind.value])
  const me = computed(() => PEOPLE[kind.value])
  const branches = computed(() => (kind.value === 'CAFE' ? demoBranches : []))
  const currentBranch = computed(() => branches.value.find(branch => branch.id === branchId.value) ?? branches.value[0] ?? null)

  const can = (permission: Permission): boolean => definition.value.permissions.includes(permission)

  const setRole = (next: DemoRole) => {
    role.value = next
  }
  const setBranch = (id: string) => {
    branchId.value = id
  }

  return { role, kind, definition, organization, me, branches, currentBranch, can, setRole, setBranch }
}
