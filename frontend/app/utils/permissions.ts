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
