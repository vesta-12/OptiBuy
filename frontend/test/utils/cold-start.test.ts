import { describe, expect, it } from 'vitest'
import { coldStartFetch, serviceStarting } from '../../server/utils/cold-start'

const gateway = (status = 502) => new Response('Bad Gateway', { status, headers: { 'content-type': 'text/html' } })
const ok = () => new Response('{"ok":true}', { status: 200, headers: { 'content-type': 'application/json' } })
const refused = () => Object.assign(new TypeError('fetch failed'), { cause: Object.assign(new Error('connect'), { code: 'ECONNREFUSED' }) })
const reset = () => Object.assign(new TypeError('fetch failed'), { cause: Object.assign(new Error('reset'), { code: 'ECONNRESET' }) })

/** A fake clock: sleeping advances it, so the 150 s wait is tested instantly. */
function clock() {
  let time = 0
  const pauses: number[] = []
  return {
    pauses,
    now: () => time,
    sleep: async (ms: number) => {
      pauses.push(ms)
      time += ms
    },
  }
}

function script(steps: Array<() => Response>) {
  let calls = 0
  const base = (async () => {
    const step = steps[Math.min(calls, steps.length - 1)]!
    calls++
    return step()
  }) as typeof fetch
  return { base, calls: () => calls }
}

const failRefused = (): Response => {
  throw refused()
}
const failReset = (): Response => {
  throw reset()
}

const giveUp = () => new Response('gave up', { status: 503 })

describe('api proxy cold start (Q-05)', () => {
  it('retries a GET on the gateway 502/503/504 until the backend answers, with growing pauses', async () => {
    const t = clock()
    const { base, calls } = script([() => gateway(), () => gateway(503), () => gateway(504), () => gateway(), () => gateway(), ok])
    const response = await coldStartFetch(base, { method: 'GET', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')
    expect(response.status).toBe(200)
    expect(calls()).toBe(6)
    expect(t.pauses).toEqual([1000, 2000, 3000, 5000, 5000])
  })

  it('passes on a 503 that is the backend\'s own problem+json', async () => {
    const t = clock()
    const own = () => new Response('{}', { status: 503, headers: { 'content-type': 'application/problem+json' } })
    const { base, calls } = script([own])
    const response = await coldStartFetch(base, { method: 'GET', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')
    expect(response.status).toBe(503)
    expect(calls()).toBe(1)
  })

  it('never re-sends a POST that got a response', async () => {
    const t = clock()
    const { base, calls } = script([() => gateway(), ok])
    const response = await coldStartFetch(base, { method: 'POST', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')
    expect(response.status).toBe(502)
    expect(calls()).toBe(1)
  })

  it('retries a POST only when the connection was refused', async () => {
    const t = clock()
    const { base, calls } = script([failRefused, failRefused, ok])
    const response = await coldStartFetch(base, { method: 'POST', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')
    expect(response.status).toBe(200)
    expect(calls()).toBe(3)
  })

  it('does not retry a POST on a reset connection (it may have been processed) but retries a GET', async () => {
    const t = clock()
    const post = script([failReset, ok])
    await expect(coldStartFetch(post.base, { method: 'POST', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')).rejects.toThrow()
    expect(post.calls()).toBe(1)
    const get = script([failReset, ok])
    expect((await coldStartFetch(get.base, { method: 'GET', waitMs: 150_000, onGiveUp: giveUp, ...t })('http://b/x')).status).toBe(200)
  })

  it('gives up with the fallback answer when the wait runs out', async () => {
    const t = clock()
    const { base } = script([() => gateway()])
    const response = await coldStartFetch(base, { method: 'GET', waitMs: 20_000, onGiveUp: giveUp, ...t })('http://b/x')
    expect(await response.text()).toBe('gave up')
    expect(t.pauses.reduce((a, b) => a + b, 0)).toBe(20_000)
  })

  it('does nothing when the wait is 0', async () => {
    const t = clock()
    const { base, calls } = script([() => gateway(), ok])
    const response = await coldStartFetch(base, { method: 'GET', waitMs: 0, onGiveUp: giveUp, ...t })('http://b/x')
    expect(response.status).toBe(502)
    expect(calls()).toBe(1)
  })

  it('writes SERVICE_STARTING in the language asked for, with the request id', () => {
    const ru = serviceStarting('/api/auth/me?x=1', undefined, 'r-1')
    expect(ru.body).toMatchObject({ status: 503, code: 'SERVICE_STARTING', requestId: 'r-1', instance: '/api/auth/me' })
    expect(ru.language).toBe('ru')
    expect(serviceStarting('/api/x', 'kk-KZ,kk;q=0.9', 'r-2').language).toBe('kk')
  })
})
