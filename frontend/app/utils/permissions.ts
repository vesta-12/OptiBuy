/**
 * Permissions of a membership, as returned in `me.memberships[].permissions`
 * (docs/api/01-identity.md#права). The UI only hides what is not allowed; the server decides.
 */
export type Permission
  = | 'ORGANIZATION_READ' | 'ORGANIZATION_UPDATE' | 'ORGANIZATION_DELETE'
    | 'MEMBERS_READ' | 'MEMBERS_MANAGE' | 'BRANCHES_MANAGE'
    | 'CATALOG_READ' | 'PURCHASES_READ' | 'PURCHASES_EDIT' | 'SUPPLIERS_READ' | 'SUPPLIERS_MANAGE'
    | 'PROFILE_MANAGE' | 'SUPPLIER_DATA_READ' | 'CATALOG_MANAGE' | 'DELIVERY_MANAGE' | 'DOCUMENTS_MANAGE'
    | 'REPORTS_READ'

const CAFE_READ: Permission[] = ['ORGANIZATION_READ', 'CATALOG_READ', 'PURCHASES_READ', 'SUPPLIERS_READ']
const SUPPLIER_READ: Permission[] = ['ORGANIZATION_READ', 'SUPPLIER_DATA_READ']

/**
 * Permissions of a membership. The contract puts them in `me.memberships[].permissions`; backend v0
 * does not send them yet (roles OWNER / MEMBER only), so until it does the UI derives them from the
 * role matrix in docs/api/01-identity.md#права. MEMBER is the analyst (read-only). Hiding an
 * action is a convenience; the server still checks every call.
 */
export const membershipPermissions = (
  organizationType: 'CAFE' | 'SUPPLIER',
  role: string,
  fromServer?: Permission[],
): Permission[] => {
  if (fromServer) {
    return fromServer
  }
  const managing = role === 'OWNER' || role === 'ADMIN'
  const owner: Permission[] = role === 'OWNER' ? ['ORGANIZATION_DELETE'] : []
  if (organizationType === 'SUPPLIER') {
    if (managing) {
      return [...SUPPLIER_READ, 'ORGANIZATION_UPDATE', 'PROFILE_MANAGE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE', 'REPORTS_READ', ...owner]
    }
    if (role === 'CATALOG_MANAGER') {
      return [...SUPPLIER_READ, 'CATALOG_MANAGE', 'DELIVERY_MANAGE', 'DOCUMENTS_MANAGE']
    }
    return [...SUPPLIER_READ, 'REPORTS_READ']
  }
  if (managing) {
    return [...CAFE_READ, 'ORGANIZATION_UPDATE', 'MEMBERS_READ', 'MEMBERS_MANAGE', 'BRANCHES_MANAGE', 'PURCHASES_EDIT', 'SUPPLIERS_MANAGE', 'REPORTS_READ', ...owner]
  }
  if (role === 'PURCHASER') {
    return [...CAFE_READ, 'PURCHASES_EDIT']
  }
  return [...CAFE_READ, 'REPORTS_READ']
}
