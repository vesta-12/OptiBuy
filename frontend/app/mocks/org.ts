/**
 * Demo data for sign-in, account and organization mockups (docs/api/01-identity.md).
 * Everything here is synthetic: e-mails `@example.test`, phones `+7 700 000 00 xx`, no real people.
 * Shapes follow the API types (Member, Invitation, Branch, Organization…) so real requests can replace
 * these constants one by one. Dates sit at 12:00 UTC so they read the same in every time zone.
 */
import type { AuthProviders } from '~/types/auth'
import type { Permission } from '~/utils/permissions'

export type OrgKind = 'CAFE' | 'SUPPLIER'
export type MembershipRole = 'OWNER' | 'ADMIN' | 'PURCHASER' | 'ANALYST' | 'CATALOG_MANAGER'
export type BranchScope = { all: true } | { all: false, branchIds: string[] }
export type SignInMethod = 'PASSWORD' | 'PHONE' | 'GOOGLE' | 'APPLE' | 'TELEGRAM'
export type VerificationStatus = 'NOT_REQUIRED' | 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'

/* ---------------------------------------------------------------------------- providers */

/** `GET /api/auth/providers` — which sign-in methods are switched on at this stand (K-3). */
export type { AuthProviders } from '~/types/auth'

/** Decisions 06.11.2026: SMS/Telegram first, WhatsApp next, e-mail later. Demo only. */
export const demoProviders: AuthProviders = {
  password: false,
  google: false,
  apple: false,
  telegram: { enabled: true, botUsername: 'optibuy_demo_bot' },
  phone: { sms: true, whatsapp: false },
}

/** Explicit review fixtures: ?providers=email,whatsapp,google,apple; none; whatsapp-only. */
export const useDemoProviders = () => {
  const route = useRoute()
  return computed<AuthProviders>(() => {
    const raw = route.query.providers
    const extra = (typeof raw === 'string' ? raw : '').split(',')
    if (extra.includes('none') || extra.includes('whatsapp-only')) {
      return {
        password: false, google: false, apple: false,
        telegram: { enabled: false, botUsername: null },
        phone: { sms: false, whatsapp: extra.includes('whatsapp-only') },
      }
    }
    return {
      ...demoProviders,
      password: demoProviders.password || extra.includes('email'),
      google: demoProviders.google || extra.includes('google'),
      apple: demoProviders.apple || extra.includes('apple'),
      phone: { ...demoProviders.phone, whatsapp: demoProviders.phone.whatsapp || extra.includes('whatsapp') },
    }
  })
}

/* ---------------------------------------------------------------------------- roles */

export const rolesFor = (kind: OrgKind): MembershipRole[] =>
  kind === 'CAFE' ? ['OWNER', 'ADMIN', 'PURCHASER', 'ANALYST'] : ['OWNER', 'ADMIN', 'CATALOG_MANAGER', 'ANALYST']

/** Mirrors the permission matrix in docs/api/01-identity.md#права. */
const ROLE_PERMISSIONS: Record<OrgKind, Partial<Record<MembershipRole, Permission[]>>> = {
  CAFE: {
    OWNER: ['ORGANIZATION_READ', 'ORGANIZATION_UPDATE', 'ORGANIZATION_DELETE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'BRANCHES_MANAGE', 'CATALOG_READ', 'PURCHASES_READ', 'PURCHASES_EDIT', 'SUPPLIERS_READ', 'SUPPLIERS_MANAGE', 'REPORTS_READ'],
    ADMIN: ['ORGANIZATION_READ', 'ORGANIZATION_UPDATE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'BRANCHES_MANAGE', 'CATALOG_READ', 'PURCHASES_READ', 'PURCHASES_EDIT', 'SUPPLIERS_READ', 'SUPPLIERS_MANAGE', 'REPORTS_READ'],
    PURCHASER: ['ORGANIZATION_READ', 'CATALOG_READ', 'PURCHASES_READ', 'PURCHASES_EDIT', 'SUPPLIERS_READ'],
    ANALYST: ['ORGANIZATION_READ', 'CATALOG_READ', 'PURCHASES_READ', 'SUPPLIERS_READ', 'REPORTS_READ'],
  },
  SUPPLIER: {
    OWNER: ['ORGANIZATION_READ', 'ORGANIZATION_UPDATE', 'ORGANIZATION_DELETE', 'PROFILE_MANAGE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'SUPPLIER_DATA_READ', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE', 'REPORTS_READ'],
    ADMIN: ['ORGANIZATION_READ', 'ORGANIZATION_UPDATE', 'PROFILE_MANAGE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'SUPPLIER_DATA_READ', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE', 'REPORTS_READ'],
    CATALOG_MANAGER: ['ORGANIZATION_READ', 'SUPPLIER_DATA_READ', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE'],
    ANALYST: ['ORGANIZATION_READ', 'SUPPLIER_DATA_READ', 'REPORTS_READ'],
  },
}

/** Human-readable rights shown on role cards; `labelKey` lives under `org.rights.*`. */
const RIGHTS: Record<OrgKind, { permission: Permission, labelKey: string }[]> = {
  CAFE: [
    { permission: 'PURCHASES_EDIT', labelKey: 'purchasesEdit' },
    { permission: 'SUPPLIERS_MANAGE', labelKey: 'suppliersManage' },
    { permission: 'BRANCHES_MANAGE', labelKey: 'branchesManage' },
    { permission: 'MEMBERS_MANAGE', labelKey: 'membersManage' },
    { permission: 'ORGANIZATION_UPDATE', labelKey: 'organizationUpdate' },
    { permission: 'REPORTS_READ', labelKey: 'reportsRead' },
    { permission: 'ORGANIZATION_DELETE', labelKey: 'organizationDelete' },
  ],
  SUPPLIER: [
    { permission: 'CATALOG_MANAGE', labelKey: 'catalogManage' },
    { permission: 'DELIVERY_MANAGE', labelKey: 'deliveryManage' },
    { permission: 'DOCUMENTS_MANAGE', labelKey: 'documentsManage' },
    { permission: 'PROFILE_MANAGE', labelKey: 'profileManage' },
    { permission: 'MEMBERS_MANAGE', labelKey: 'membersManage' },
    { permission: 'REPORTS_READ', labelKey: 'reportsRead' },
    { permission: 'ORGANIZATION_DELETE', labelKey: 'organizationDelete' },
  ],
}

/** Splits the rights list into what the role can and cannot do (least privilege, D-14). */
export const roleRights = (kind: OrgKind, role: MembershipRole): { can: string[], cannot: string[] } => {
  const granted = new Set(ROLE_PERMISSIONS[kind][role] ?? [])
  const can: string[] = []
  const cannot: string[] = []
  for (const right of RIGHTS[kind]) {
    (granted.has(right.permission) ? can : cannot).push(right.labelKey)
  }
  return { can, cannot }
}

/* ---------------------------------------------------------------------------- organization */

export type DemoOrganization = {
  id: string
  type: OrgKind
  name: string
  legalName: string | null
  bin: string | null
  legalAddress: string | null
  contactEmail: string | null
  contactPhone: string | null
  verificationStatus: VerificationStatus
}

export const demoOrganizations: Record<OrgKind, DemoOrganization> = {
  CAFE: {
    id: 'org-cafe',
    type: 'CAFE',
    name: 'Кофейня «Пример»',
    legalName: 'ТОО «Пример Кофе» (демо)',
    bin: '123456789012',
    legalAddress: 'Алматы, ул. Примерная, 1 (демо)',
    contactEmail: 'cafe@example.test',
    contactPhone: '+7 700 000 00 01',
    verificationStatus: 'NOT_REQUIRED',
  },
  SUPPLIER: {
    id: 'org-supplier',
    type: 'SUPPLIER',
    name: 'Поставщик A',
    legalName: 'ТОО «Поставщик A» (демо)',
    bin: '210987654321',
    legalAddress: 'Алматы, ул. Складская, 5 (демо)',
    contactEmail: 'supplier@example.test',
    contactPhone: '+7 700 000 00 02',
    verificationStatus: 'PENDING',
  },
}

/* ---------------------------------------------------------------------------- zones and branches */

/** Delivery zones reference (F-REF, demo): districts of Almaty. */
export const demoZones: { id: string, name: string }[] = [
  { id: 'zone-alatau', name: 'Алатауский район' },
  { id: 'zone-almaly', name: 'Алмалинский район' },
  { id: 'zone-auezov', name: 'Ауэзовский район' },
  { id: 'zone-bostandyk', name: 'Бостандыкский район' },
  { id: 'zone-zhetysu', name: 'Жетысуский район' },
  { id: 'zone-medeu', name: 'Медеуский район' },
  { id: 'zone-nauryzbay', name: 'Наурызбайский район' },
  { id: 'zone-turksib', name: 'Турксибский район' },
]

/** `Branch` with the flat address fields the edit form works with. */
export type DemoOrgBranch = {
  id: string
  name: string
  street: string
  building: string
  unit: string | null
  comment: string | null
  deliveryZoneId: string | null
  contactName: string | null
  contactPhone: string | null
  isDefault: boolean
  archived: boolean
}

export const demoOrgBranches: DemoOrgBranch[] = [
  { id: 'br-abay', name: 'Кафе на Абая', street: 'пр. Абая', building: '10', unit: null, comment: 'Разгрузка со двора, звонить на входе', deliveryZoneId: 'zone-almaly', contactName: 'Айгерим', contactPhone: '+7 700 000 00 01', isDefault: true, archived: false },
  { id: 'br-dostyk', name: 'Кафе на Достык', street: 'пр. Достык', building: '50', unit: 'помещение 3', comment: null, deliveryZoneId: 'zone-medeu', contactName: null, contactPhone: null, isDefault: false, archived: false },
  { id: 'br-new', name: 'Новая точка', street: 'ул. Примерная', building: '15', unit: null, comment: null, deliveryZoneId: null, contactName: null, contactPhone: null, isDefault: false, archived: false },
  { id: 'br-old', name: 'Кафе на Сатпаева (закрыто)', street: 'ул. Сатпаева', building: '22', unit: null, comment: null, deliveryZoneId: 'zone-bostandyk', contactName: 'Данияр', contactPhone: '+7 700 000 00 05', isDefault: false, archived: true },
]

/* ---------------------------------------------------------------------------- members and invitations */

export type DemoMember = {
  membershipId: string
  displayName: string
  email: string | null
  phone: string | null
  role: MembershipRole
  branchScope: BranchScope
  joinedAt: string
  /** The signed-in demo user. */
  isMe?: boolean
}

export const demoMembers: Record<OrgKind, DemoMember[]> = {
  CAFE: [
    { membershipId: 'mb-1', displayName: 'Айгерим Демо', email: 'cafe@example.test', phone: '+7 700 000 00 01', role: 'OWNER', branchScope: { all: true }, joinedAt: '2026-09-01T12:00:00Z', isMe: true },
    { membershipId: 'mb-2', displayName: 'Данияр Пример', email: 'daniyar@example.test', phone: null, role: 'ADMIN', branchScope: { all: true }, joinedAt: '2026-09-12T12:00:00Z' },
    { membershipId: 'mb-3', displayName: 'Мадина Образец', email: 'madina@example.test', phone: '+7 700 000 00 03', role: 'PURCHASER', branchScope: { all: false, branchIds: ['br-abay'] }, joinedAt: '2026-10-02T12:00:00Z' },
    { membershipId: 'mb-4', displayName: 'Руслан Тестов', email: null, phone: '+7 700 000 00 04', role: 'PURCHASER', branchScope: { all: false, branchIds: ['br-abay', 'br-dostyk'] }, joinedAt: '2026-10-15T12:00:00Z' },
    { membershipId: 'mb-5', displayName: 'Асель Демо', email: 'asel@example.test', phone: null, role: 'ANALYST', branchScope: { all: true }, joinedAt: '2026-10-20T12:00:00Z' },
  ],
  SUPPLIER: [
    { membershipId: 'ms-1', displayName: 'Ержан Демо', email: 'supplier@example.test', phone: '+7 700 000 00 02', role: 'OWNER', branchScope: { all: true }, joinedAt: '2026-09-03T12:00:00Z', isMe: true },
    { membershipId: 'ms-2', displayName: 'Динара Демо', email: 'dinara@example.test', phone: null, role: 'ADMIN', branchScope: { all: true }, joinedAt: '2026-09-20T12:00:00Z' },
    { membershipId: 'ms-3', displayName: 'Тимур Прайсов', email: 'timur@example.test', phone: '+7 700 000 00 06', role: 'CATALOG_MANAGER', branchScope: { all: true }, joinedAt: '2026-10-05T12:00:00Z' },
    { membershipId: 'ms-4', displayName: 'Алия Отчётова', email: 'aliya@example.test', phone: null, role: 'ANALYST', branchScope: { all: true }, joinedAt: '2026-10-18T12:00:00Z' },
  ],
}

export type DemoInvitation = {
  id: string
  email: string | null
  phone: string | null
  role: MembershipRole
  branchScope: BranchScope
  invitedBy: string
  createdAt: string
  expiresAt: string
}

export const demoInvitations: Record<OrgKind, DemoInvitation[]> = {
  CAFE: [
    { id: 'inv-1', email: 'new.purchaser@example.test', phone: null, role: 'PURCHASER', branchScope: { all: false, branchIds: ['br-dostyk'] }, invitedBy: 'Айгерим Демо', createdAt: '2026-11-01T12:00:00Z', expiresAt: '2026-11-08T12:00:00Z' },
    { id: 'inv-2', email: null, phone: '+7 700 000 00 07', role: 'ANALYST', branchScope: { all: true }, invitedBy: 'Айгерим Демо', createdAt: '2026-10-30T12:00:00Z', expiresAt: '2026-11-06T12:00:00Z' },
  ],
  SUPPLIER: [
    { id: 'inv-3', email: 'manager@example.test', phone: null, role: 'CATALOG_MANAGER', branchScope: { all: true }, invitedBy: 'Ержан Демо', createdAt: '2026-11-01T12:00:00Z', expiresAt: '2026-11-08T12:00:00Z' },
  ],
}

/** `GET /api/invitations/{token}` — what a guest sees before signing in. */
export type InvitationPreview = {
  organizationName: string
  organizationType: OrgKind
  role: MembershipRole
  invitedBy: string
  expiresAt: string
  status: 'PENDING' | 'ACCEPTED' | 'REVOKED' | 'EXPIRED'
}

export const demoInvitationPreview: InvitationPreview = {
  organizationName: 'Кофейня «Пример»',
  organizationType: 'CAFE',
  role: 'PURCHASER',
  invitedBy: 'Айгерим Демо',
  expiresAt: '2026-11-08T12:00:00Z',
  status: 'PENDING',
}

/* ---------------------------------------------------------------------------- account */

export type DemoSession = {
  id: string
  device: string
  lastSeenAt: string
  current: boolean
}

export const demoSessions: DemoSession[] = [
  { id: 'ses-1', device: 'Chrome на Windows', lastSeenAt: '2026-11-03T09:00:00Z', current: true },
  { id: 'ses-2', device: 'Safari на iPhone', lastSeenAt: '2026-11-02T12:00:00Z', current: false },
  { id: 'ses-3', device: 'Firefox на Linux', lastSeenAt: '2026-10-27T12:00:00Z', current: false },
]

export type DemoIdentity = {
  method: SignInMethod
  /** Account label at the provider: e-mail, phone or @username. */
  label: string | null
  linkedAt: string | null
}

/** Linked methods carry a label; unlinked ones have `label: null`. */
export const demoIdentities: DemoIdentity[] = [
  { method: 'PASSWORD', label: 'cafe@example.test', linkedAt: '2026-09-01T12:00:00Z' },
  { method: 'PHONE', label: null, linkedAt: null },
  { method: 'GOOGLE', label: 'aigerim.demo@example.test', linkedAt: '2026-09-05T12:00:00Z' },
  { method: 'TELEGRAM', label: null, linkedAt: null },
  { method: 'APPLE', label: null, linkedAt: null },
]

export type DemoProfile = {
  displayName: string
  email: string
  emailVerified: boolean
  phone: string | null
  phoneVerified: boolean
}
