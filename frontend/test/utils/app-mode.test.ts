import { describe, expect, it } from 'vitest'
import { blockedApiPath, isAdminApiPath, normalizeApiPath, parseAppMode } from '../../server/utils/app-mode'
import { hasSessionCookie, landingDecision, rewriteLandingHtml } from '../../server/utils/landing'

describe('parseAppMode', () => {
  it('defaults to public', () => {
    expect(parseAppMode(undefined)).toBe('public')
    expect(parseAppMode('nonsense')).toBe('public')
    expect(parseAppMode('admin')).toBe('admin')
    expect(parseAppMode('all')).toBe('all')
  })
})

describe('proxy blocking (D-42)', () => {
  const sneaky = [
    '/api/admin/accounts', '/api/admin', '/api/admin/', '/api/ADMIN/x', '/api/%61dmin/x', '/api/%2561dmin/x',
    '/api/admin?x=1', '/api//admin/x', '/api/./admin/x', '/api/x/../admin/x', '/api/x/%2e%2e/admin/x', '/api/%2e/admin/x',
    '/api/admin;jsessionid=1/x', '/api\\admin\\x', '/api/admin%2fx', '/api/%e0%a4%a/admin',
  ]
  it.each(sneaky)('answers 404 in public mode for %s', (path) => {
    expect(blockedApiPath('public', path)).toBe(true)
  })

  it('passes ordinary calls', () => {
    for (const path of ['/api/auth/me', '/api/organizations/1/members', '/api/public/applications', '/api/administrators', '/api/catalog/admin-tools']) {
      expect(blockedApiPath('public', path)).toBe(false)
    }
  })

  it('blocks /api/public/** in admin mode only', () => {
    expect(blockedApiPath('admin', '/api/public/applications')).toBe(true)
    expect(blockedApiPath('admin', '/api/%70ublic/applications')).toBe(true)
    expect(blockedApiPath('admin', '/api/admin/accounts')).toBe(false)
    expect(blockedApiPath('all', '/api/admin/accounts')).toBe(false)
    expect(blockedApiPath('all', '/api/public/applications')).toBe(false)
  })

  it('normalizes the path', () => {
    expect(normalizeApiPath('/api/a/../b/./c?x=%2e%2e')).toBe('/api/b/c')
    expect(isAdminApiPath('/api/admin/x')).toBe(true)
  })
})

describe('landing (D-42)', () => {
  it('rewrites asset urls to /landing and keeps hash links', () => {
    const html = '<link rel="stylesheet" href="./styles.css"><img src="./assets/a.svg"><video data-webm="./media/x.webm"></video>'
      + '<script src="./script.js" defer></script><script src="./apply.js"></script><a href="#faq">FAQ</a><a href="/auth/login">in</a>'
    const out = rewriteLandingHtml(html)
    expect(out).toContain('href="/landing/styles.css"')
    expect(out).toContain('src="/landing/assets/a.svg"')
    expect(out).toContain('data-webm="/landing/media/x.webm"')
    expect(out).toContain('src="/landing/script.js"')
    expect(out).toContain('src="/landing/apply.js"')
    expect(out).toContain('href="#faq"')
    expect(out).not.toContain('"./')
    expect(out).not.toContain('<base')
  })

  it('reads the backend session cookie', () => {
    expect(hasSessionCookie('a=1; OPTIBUY_SESSION=abc')).toBe(true)
    expect(hasSessionCookie('XSRF-TOKEN=1')).toBe(false)
    expect(hasSessionCookie(undefined)).toBe(false)
  })

  const request = (patch: Partial<Parameters<typeof landingDecision>[0]>) =>
    landingDecision({ method: 'GET', path: '/', cookie: undefined, mode: 'public', ...patch })

  it('serves the landing at / only to a visitor without a session', () => {
    expect(request({})).toBe('landing')
    expect(request({ path: '/?apply=1' })).toBe('landing')
    expect(request({ method: 'HEAD' })).toBe('landing')
    expect(request({ cookie: 'OPTIBUY_SESSION=x' })).toBe('pass')
    expect(request({ method: 'POST' })).toBe('pass')
    expect(request({ path: '/catalog' })).toBe('pass')
  })

  it('serves /welcome always, and sends admin /welcome to the sign-in page', () => {
    expect(request({ path: '/welcome', cookie: 'OPTIBUY_SESSION=x' })).toBe('landing')
    expect(request({ path: '/welcome', mode: 'admin' })).toBe('to-login')
    expect(request({ mode: 'admin' })).toBe('pass')
    expect(request({ mode: 'all' })).toBe('pass')
    expect(request({ path: '/welcome', mode: 'all' })).toBe('landing')
  })
})
