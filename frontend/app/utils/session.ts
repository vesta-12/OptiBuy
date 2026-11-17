/**
 * Pure rules of the session: which organization is active, which cabinet the account belongs to,
 * where it lands. The reactive store is `useSession`; keeping the rules here keeps them testable.
 */
import { newIdempotencyKey } from './api-client'
import type { Me, Membership, OrganizationType } from './api-types'

export type AccountKind = 'CAFE' | 'SUPPLIER' | 'STAFF'

/** The choice of the active organization is stored per user: `<userId>:<organizationId>`. */
export const encodeActiveOrganization = (userId: string, organizationId: string): string => `${userId}:${organizationId}`

export const decodeActiveOrganization = (stored: string | null | undefined, userId: string): string | null => {
  if (!stored) {
    return null
  }
  const separator = stored.indexOf(':')
  if (separator < 0 || stored.slice(0, separator) !== userId) {
    return null
  }
  return stored.slice(separator + 1) || null
}

/** The remembered organization if the user still belongs to it, otherwise the first membership. */
export const pickMembership = (me: Me | null, stored: string | null | undefined): Membership | null => {
  if (!me || me.memberships.length === 0) {
    return null
  }
  const rememberedId = decodeActiveOrganization(stored, me.id)
  return me.memberships.find(item => item.organizationId === rememberedId) ?? me.memberships[0] ?? null
}

export const kindOf = (me: Me | null, active: Membership | null): AccountKind | null => {
  if (!me) {
    return null
  }
  if (active) {
    return active.organizationType
  }
  return me.staffRole ? 'STAFF' : null
}

export const homePathFor = (kind: AccountKind | null): string =>
  kind === 'SUPPLIER' ? '/supplier' : kind === 'STAFF' ? '/admin' : '/'

/** Accepts only an in-app path; anything else (other origin, `//host`) falls back. */
export const safeRedirect = (value: unknown, fallback = '/'): string =>
  typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') && !value.includes('\\') ? value : fallback

export const isOrganizationType = (value: unknown): value is OrganizationType => value === 'CAFE' || value === 'SUPPLIER'

/**
 * One `Idempotency-Key` per submit attempt: a retry of the SAME request body (after a network
 * error or a timeout) reuses the key, a changed body gets a new one, a success forgets it.
 */
export const createAttemptKey = (generate: () => string = newIdempotencyKey) => {
  let key: string | null = null
  let body: string | null = null
  return {
    keyFor(payload: unknown): string {
      const serialized = JSON.stringify(payload)
      if (key === null || body !== serialized) {
        key = generate()
        body = serialized
      }
      return key
    },
    done(): void {
      key = null
      body = null
    },
  }
}
