import { describe, expect, it } from 'vitest'
import { coldStartFetch, createWakeGate, DEFAULT_API_COLD_START_WAIT_MS, NO_WAIT_HEADER, serviceStarting, wantsNoWait } from '../../server/utils/cold-start'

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
    expect(calls()).toBe(7) // 1 real + 5 probes + 1 real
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
    expect(calls()).toBe(4) // refused, refused probe, answered probe, real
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

  it('holds a browser request for 20 s by default', () => {
    expect(DEFAULT_API_COLD_START_WAIT_MS).toBe(20_000)
  })

  it('SSR (no-wait) makes one attempt and gives up at once on a gateway answer or a refused connection', async () => {
    const t = clock()
    const gate = script([() => gateway(503), ok])
    const response = await coldStartFetch(gate.base, { method: 'GET', waitMs: 20_000, noWait: true, onGiveUp: giveUp, ...t })('http://b/x')
    expect(await response.text()).toBe('gave up')
    expect(gate.calls()).toBe(1)
    const down = script([failRefused, ok])
    expect(await (await coldStartFetch(down.base, { method: 'GET', waitMs: 20_000, noWait: true, onGiveUp: giveUp, ...t })('http://b/x')).text()).toBe('gave up')
    expect(down.calls()).toBe(1)
    expect(t.pauses).toEqual([])
  })

  it('no-wait passes a real answer and an unrelated error through', async () => {
    const t = clock()
    const good = script([ok])
    expect((await coldStartFetch(good.base, { method: 'GET', waitMs: 20_000, noWait: true, onGiveUp: giveUp, ...t })('http://b/x')).status).toBe(200)
    const lost = script([failReset])
    await expect(coldStartFetch(lost.base, { method: 'POST', waitMs: 20_000, noWait: true, onGiveUp: giveUp, ...t })('http://b/x')).rejects.toThrow()
  })

  it('the no-wait header is honoured only as exactly "1" and does nothing else', () => {
    expect(NO_WAIT_HEADER).toBe('x-optibuy-no-wait')
    expect(wantsNoWait('1')).toBe(true)
    for (const value of [undefined, '', '0', 'true', 'yes', '1 ', ['1']]) expect(wantsNoWait(value as string | undefined)).toBe(false)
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

  describe('Render edge 429 and single-flight', () => {
    const edge429 = (retryAfter?: string) => new Response('Too Many Requests', {
      status: 429,
      headers: retryAfter ? { 'content-type': 'text/html', 'retry-after': retryAfter } : { 'content-type': 'text/html' },
    })
    const own429 = () => new Response('{}', { status: 429, headers: { 'content-type': 'application/problem+json' } })
    const run = (base: typeof fetch, t: ReturnType<typeof clock>, extra: Record<string, unknown> = {}) =>
      coldStartFetch(base, { method: 'GET', waitMs: 20_000, onGiveUp: giveUp, gate: createWakeGate(), ...t, ...extra })

    it('treats a 429 without problem+json like a starting gateway: retried', async () => {
      const t = clock()
      const { base } = script([() => edge429(), () => edge429(), ok])
      expect((await run(base, t)('http://b/api/auth/me')).status).toBe(200)
    })

    it('SSR gives up at once on such a 429', async () => {
      const t = clock()
      const { base, calls } = script([() => edge429(), ok])
      expect(await (await run(base, t, { noWait: true })('http://b/api/auth/me')).text()).toBe('gave up')
      expect(calls()).toBe(1)
    })

    it('passes the own 429 problem+json of the backend through, not retried', async () => {
      const t = clock()
      const { base, calls } = script([own429, ok])
      expect((await run(base, t)('http://b/api/auth/login')).status).toBe(429)
      expect(calls()).toBe(1)
      expect(t.pauses).toEqual([])
    })

    it('does not retry a POST that got a 429', async () => {
      const t = clock()
      const { base, calls } = script([() => edge429(), ok])
      expect((await run(base, t, { method: 'POST' })('http://b/api/auth/login')).status).toBe(429)
      expect(calls()).toBe(1)
    })

    it('honours Retry-After (seconds) when longer than the backoff step, capped at 10 s', async () => {
      const t = clock()
      const { base } = script([() => edge429('4'), () => edge429('60'), ok])
      await run(base, t)('http://b/x')
      expect(t.pauses).toEqual([4000, 10_000])
    })

    it('honours a Retry-After HTTP date and ignores a shorter or unreadable one', async () => {
      const t = clock()
      const date = new Date(Date.now() + 3500).toUTCString()
      const { base } = script([() => edge429(date), () => edge429('junk'), () => edge429('0'), ok])
      await run(base, t)('http://b/x')
      expect(t.pauses[0]).toBeGreaterThanOrEqual(2000)
      expect(t.pauses[0]).toBeLessThanOrEqual(3500)
      expect(t.pauses.slice(1)).toEqual([2000, 3000])
    })

    it('N concurrent requests during start: one probe per backoff step, all succeed once it is up', async () => {
      const t = clock()
      const gate = createWakeGate()
      let up = false
      const seen: string[] = []
      const base = (async (input: RequestInfo | URL) => {
        const url = String(input)
        seen.push(url)
        if (url.endsWith('/api/auth/csrf') && t.pauses.length >= 3) up = true
        return up ? ok() : edge429()
      }) as typeof fetch
      const go = coldStartFetch(base, { method: 'GET', waitMs: 20_000, onGiveUp: giveUp, gate, ...t })
      const results = await Promise.all(Array.from({ length: 8 }, (_, i) => go(`http://b/api/item/${i}`)))
      expect(results.map(r => r.status)).toEqual(Array(8).fill(200))
      // 8 first attempts (all found it starting; the first one started the probe), then one probe per pause, then 8 real ones
      expect(seen.filter(u => u.endsWith('/api/auth/csrf'))).toHaveLength(3)
      expect(seen.filter(u => u.includes('/api/item/'))).toHaveLength(16)
      expect(t.pauses).toEqual([1000, 2000, 3000])
    })

    it('a request arriving while a probe runs waits for it instead of hitting the backend', async () => {
      const t = clock()
      const gate = createWakeGate()
      let up = false
      const seen: string[] = []
      const base = (async (input: RequestInfo | URL) => {
        seen.push(String(input))
        if (String(input).endsWith('/csrf') && t.pauses.length >= 2) up = true
        return up ? ok() : edge429()
      }) as typeof fetch
      const go = coldStartFetch(base, { method: 'GET', waitMs: 20_000, onGiveUp: giveUp, gate, ...t })
      const first = go('http://b/api/a')
      await new Promise(resolve => setTimeout(resolve, 0))
      const late = go('http://b/api/b')
      expect((await Promise.all([first, late])).map(r => r.status)).toEqual([200, 200])
      expect(seen.filter(u => u.endsWith('/api/b'))).toHaveLength(1)
    })

    it('SSR does not wait while a probe is running', async () => {
      const t = clock()
      const gate = createWakeGate()
      gate.probes.set('http://b', new Promise<boolean>(() => undefined))
      const { base, calls } = script([ok])
      const ssr = await coldStartFetch(base, { method: 'GET', waitMs: 20_000, noWait: true, onGiveUp: giveUp, gate, ...t })('http://b/api/b')
      expect(await ssr.text()).toBe('gave up')
      expect(calls()).toBe(0)
    })

    it('every waiter gives up with the fallback at its deadline when the backend never comes up', async () => {
      const t = clock()
      const gate = createWakeGate()
      const { base } = script([() => edge429()])
      const go = coldStartFetch(base, { method: 'GET', waitMs: 20_000, onGiveUp: giveUp, gate, ...t })
      const results = await Promise.all([go('http://b/api/a'), go('http://b/api/b'), go('http://b/api/c')])
      for (const r of results) expect(await r.text()).toBe('gave up')
      expect(gate.probes.size).toBe(0)
    })
  })
})
