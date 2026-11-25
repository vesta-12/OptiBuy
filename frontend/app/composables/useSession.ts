/**
 * Session of the signed-in user (F-AUTH-03, F-AUTH-10): `GET /api/auth/me` is the single source.
 * `me` lives in `useState`, so SSR and the browser share it. The active organization is chosen from
 * the memberships and remembered per user in a cookie. Permissions only hide actions; the server decides.
 */
import type { Me, Membership } from '~/utils/api-types'
import { isApiError } from '~/utils/api-client'
import { membershipPermissions, type Permission } from '~/utils/permissions'
import {
  encodeActiveOrganization,
  homePathFor,
  kindOf,
  pickMembership,
  type AccountKind,
} from '~/utils/session'

export type RegisterInput = { email: string, password: string, displayName: string }

export const useSession = () => {
  const api = useApi()
  const serviceStarting = useServiceStarting()
  const router = useRouter()
  const me = useState<Me | null>('optibuy:me', () => null)
  const loaded = useState<boolean>('optibuy:me-loaded', () => false)
  const activeCookie = useCookie<string | null>('optibuy-active-org', {
    sameSite: 'lax',
    maxAge: 60 * 60 * 24 * 365,
    default: () => null,
  })

  const isAuthenticated = computed(() => me.value !== null)
  const memberships = computed<Membership[]>(() => me.value?.memberships ?? [])
  const activeMembership = computed(() => pickMembership(me.value, activeCookie.value))
  const kind = computed<AccountKind | null>(() => kindOf(me.value, activeMembership.value))
  const permissions = computed<Permission[]>(() => {
    const active = activeMembership.value
    return active ? membershipPermissions(active.organizationType, active.role, active.permissions) : []
  })
  const can = (permission: Permission): boolean => permissions.value.includes(permission)
  const homePath = computed(() => homePathFor(kind.value))

  /** Reads `me`. A 401 is the normal answer for a visitor and means "signed out", not an error. */
  const readMe = async (): Promise<void> => {
    try {
      me.value = await api<Me>('/api/auth/me')
    }
    catch (error) {
      if (isApiError(error) && error.status === 401) {
        me.value = null
      }
      else {
        throw error
      }
    }
  }

  /**
   * While the backend wakes up (Q-05) the browser keeps asking every few seconds and the starting page is shown;
   * the server makes one try and leaves `loaded` false, so the browser asks again after hydration.
   */
  const refresh = async (): Promise<Me | null> => {
    // Q-07: never awaits the wait loop (it would block hydration, and the starting page could not mount). When the
    // backend comes up, the route is entered again so the guard decides with a real session.
    const outcome = await serviceStarting.run(async () => {
      await readMe()
      return true
    }, (settled) => {
      if (settled.status === 'timeout') {
        return
      }
      if (settled.status === 'done') {
        loaded.value = true
      }
      const route = router.currentRoute.value
      void router.replace({ path: route.path, query: route.query, hash: route.hash, force: true })
    })
    if (outcome) {
      loaded.value = true
    }
    return me.value
  }

  /** Loads `me` once per page load (SSR and browser); pass `force` to re-read it. */
  const load = async (force = false): Promise<Me | null> => {
    if (loaded.value && !force) {
      return me.value
    }
    return refresh()
  }

  const login = async (email: string, password: string): Promise<Me> => {
    const signedIn = await api<Me>('/api/auth/login', { method: 'POST', body: { email, password } })
    me.value = signedIn
    loaded.value = true
    return signedIn
  }

  /** The backend creates the account only (201); the user is signed in right away with the same credentials. */
  const register = async (input: RegisterInput): Promise<Me> => {
    await api('/api/auth/register', { method: 'POST', body: input })
    return login(input.email, input.password)
  }

  const logout = async (): Promise<void> => {
    // D-40: queued statistics leave while the session still lives (and are then emptied).
    await flushAnalyticsForLogout()
    try {
      await api('/api/auth/logout', { method: 'POST' })
    }
    finally {
      me.value = null
      loaded.value = true
    }
  }

  const selectOrganization = (organizationId: string): void => {
    if (me.value && memberships.value.some(item => item.organizationId === organizationId)) {
      activeCookie.value = encodeActiveOrganization(me.value.id, organizationId)
    }
  }

  return {
    me, loaded, starting: serviceStarting.starting, isAuthenticated, memberships, activeMembership, kind, permissions, homePath,
    can, load, refresh, login, register, logout, selectOrganization,
  }
}
