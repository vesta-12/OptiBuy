import { beforeEach, describe, expect, it } from 'vitest'
import { registerEndpoint } from '@nuxt/test-utils/runtime'
import {
  decodeActiveOrganization,
  encodeActiveOrganization,
  homePathFor,
  kindOf,
  pickMembership,
  safeRedirect,
} from '../../app/utils/session'
import { membershipPermissions } from '../../app/utils/permissions'
import type { Me } from '../../app/utils/api-types'

const cafeOwner: Me = {
  id: 'u1',
  displayName: 'Айгерим',
  email: 'a@example.test',
  staffRole: null,
  tour: { active: false, seen: [] },
  memberships: [
    { organizationId: 'org-1', organizationName: 'Кофейня', organizationType: 'CAFE', role: 'OWNER' },
    { organizationId: 'org-2', organizationName: 'Пекарня', organizationType: 'CAFE', role: 'MEMBER' },
  ],
}

describe('session rules', () => {
  it('remembers the active organization per user', () => {
    const stored = encodeActiveOrganization('u1', 'org-2')
    expect(decodeActiveOrganization(stored, 'u1')).toBe('org-2')
    expect(decodeActiveOrganization(stored, 'u2')).toBeNull()
    expect(pickMembership(cafeOwner, stored)?.organizationId).toBe('org-2')
  })

  it('falls back to the first membership when the remembered one is gone', () => {
    expect(pickMembership(cafeOwner, encodeActiveOrganization('u1', 'org-deleted'))?.organizationId).toBe('org-1')
    expect(pickMembership(cafeOwner, null)?.organizationId).toBe('org-1')
    expect(pickMembership({ ...cafeOwner, memberships: [] }, null)).toBeNull()
  })

  it('derives the cabinet from the organization type, staff without organization is STAFF', () => {
    expect(kindOf(cafeOwner, cafeOwner.memberships[0]!)).toBe('CAFE')
    expect(kindOf({ ...cafeOwner, memberships: [], staffRole: 'OPERATOR' }, null)).toBe('STAFF')
    expect(kindOf({ ...cafeOwner, memberships: [] }, null)).toBeNull()
    expect(kindOf(null, null)).toBeNull()
    expect(homePathFor('SUPPLIER')).toBe('/supplier')
    expect(homePathFor('STAFF')).toBe('/admin')
    expect(homePathFor('CAFE')).toBe('/')
  })

  it('accepts only in-app redirect paths', () => {
    expect(safeRedirect('/carts/1?x=2')).toBe('/carts/1?x=2')
    expect(safeRedirect('//evil.example')).toBe('/')
    expect(safeRedirect('https://evil.example')).toBe('/')
    expect(safeRedirect('/\\evil')).toBe('/')
    expect(safeRedirect(undefined, '/supplier')).toBe('/supplier')
  })

  it('derives permissions from the role until the server sends them', () => {
    expect(membershipPermissions('CAFE', 'OWNER')).toContain('BRANCHES_MANAGE')
    expect(membershipPermissions('CAFE', 'MEMBER')).not.toContain('BRANCHES_MANAGE')
    expect(membershipPermissions('CAFE', 'MEMBER')).not.toContain('PURCHASES_EDIT')
    expect(membershipPermissions('SUPPLIER', 'OWNER')).toContain('CATALOG_MANAGE')
    expect(membershipPermissions('SUPPLIER', 'OWNER')).not.toContain('BRANCHES_MANAGE')
    expect(membershipPermissions('CAFE', 'OWNER', ['ORGANIZATION_READ'])).toEqual(['ORGANIZATION_READ'])
  })
})

type TestEvent = { node: { res: { statusCode: number } }, web: { request: Request } }

/** Plays the backend for `useApi` (Nitro test endpoints; their h3 events carry the web request). */
const respond = (event: TestEvent, status: number, body: unknown) => {
  event.node.res.statusCode = status
  return body
}

describe('useSession', () => {
  let signedIn = false
  let loginBodies: unknown[] = []
  let registered: unknown[] = []
  let loggedOut = 0

  registerEndpoint('/api/auth/csrf', () => ({ headerName: 'X-XSRF-TOKEN', parameterName: '_csrf', token: 'csrf-token' }))
  registerEndpoint('/api/auth/me', (event: TestEvent) => (signedIn
    ? cafeOwner
    : respond(event, 401, { status: 401, code: 'UNAUTHENTICATED', requestId: 'r-me' })))
  registerEndpoint('/api/auth/login', {
    method: 'POST',
    handler: async (event: TestEvent) => {
      const body = await event.web.request.json()
      loginBodies.push(body)
      if (body.password !== 'correct horse battery') {
        return respond(event, 401, { status: 401, code: 'INVALID_CREDENTIALS', requestId: 'r-login' })
      }
      signedIn = true
      return cafeOwner
    },
  })
  registerEndpoint('/api/auth/register', {
    method: 'POST',
    handler: async (event: TestEvent) => {
      registered.push(await event.web.request.json())
      return respond(event, 201, { id: 'u1', email: 'a@example.test', displayName: 'Айгерим' })
    },
  })
  registerEndpoint('/api/auth/logout', {
    method: 'POST',
    handler: (event: TestEvent) => {
      loggedOut += 1
      signedIn = false
      return respond(event, 204, null)
    },
  })

  beforeEach(() => {
    signedIn = false
    loginBodies = []
    registered = []
    loggedOut = 0
    clearNuxtState()
    useCookie('optibuy-active-org').value = null
  })

  it('treats 401 from /me as signed out and loads only once', async () => {
    const session = useSession()
    expect(await session.load()).toBeNull()
    expect(session.isAuthenticated.value).toBe(false)
    expect(session.loaded.value).toBe(true)
    signedIn = true
    expect(await session.load()).toBeNull() // cached for this page load
    expect((await session.load(true))?.id).toBe('u1')
    expect(session.isAuthenticated.value).toBe(true)
  })

  it('signs in and exposes memberships, cabinet kind and permissions', async () => {
    const session = useSession()
    await session.login('a@example.test', 'correct horse battery')
    expect(loginBodies).toEqual([{ email: 'a@example.test', password: 'correct horse battery' }])
    expect(session.kind.value).toBe('CAFE')
    expect(session.activeMembership.value?.organizationId).toBe('org-1')
    expect(session.can('BRANCHES_MANAGE')).toBe(true)
  })

  it('reports wrong credentials as INVALID_CREDENTIALS and stays signed out', async () => {
    const session = useSession()
    await expect(session.login('a@example.test', 'nope')).rejects.toMatchObject({ code: 'INVALID_CREDENTIALS', status: 401, requestId: 'r-login' })
    expect(session.isAuthenticated.value).toBe(false)
  })

  it('registration creates the account, then signs in with the same credentials', async () => {
    const session = useSession()
    await session.register({ email: 'a@example.test', password: 'correct horse battery', displayName: 'Айгерим' })
    expect(registered).toEqual([{ email: 'a@example.test', password: 'correct horse battery', displayName: 'Айгерим' }])
    expect(session.isAuthenticated.value).toBe(true)
  })

  it('remembers the chosen organization and ignores foreign ids', async () => {
    const session = useSession()
    await session.login('a@example.test', 'correct horse battery')
    session.selectOrganization('org-2')
    expect(session.activeMembership.value?.organizationId).toBe('org-2')
    expect(session.can('BRANCHES_MANAGE')).toBe(false) // MEMBER in the second organization
    session.selectOrganization('someone-elses-org')
    expect(session.activeMembership.value?.organizationId).toBe('org-2')
  })

  it('logout clears the session', async () => {
    const session = useSession()
    await session.login('a@example.test', 'correct horse battery')
    await session.logout()
    expect(loggedOut).toBe(1)
    expect(session.isAuthenticated.value).toBe(false)
  })
})
