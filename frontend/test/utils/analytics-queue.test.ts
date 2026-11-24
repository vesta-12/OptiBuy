import { describe, expect, it, vi } from 'vitest'
import type { AnalyticsEvent } from '../../app/utils/api-types-analytics'
import {
  apiErrorKey,
  buildEvent,
  classifyResponse,
  createAnalyticsQueue,
  FLUSH_THRESHOLD,
  isOptedOut,
  KEEPALIVE_BATCH,
  MAX_QUEUE,
  QUEUE_KEY,
  routeTemplate,
  setOptOut,
  type BatchSender,
  type KeyValueStorage,
} from '../../app/utils/analytics-queue'

const memoryStorage = (): KeyValueStorage & { data: Map<string, string> } => {
  const data = new Map<string, string>()
  return {
    data,
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => {
      data.set(key, value)
    },
    removeItem: (key) => {
      data.delete(key)
    },
  }
}

const event = (n: number): AnalyticsEvent =>
  buildEvent({ name: 'ACTION', page: '/catalog', role: 'CAFE', key: `K${n}`, at: new Date('2026-11-24T10:00:00Z') })

const queued = (storage: ReturnType<typeof memoryStorage>): AnalyticsEvent[] =>
  JSON.parse(storage.data.get(QUEUE_KEY) ?? '[]') as AnalyticsEvent[]

describe('routeTemplate: no real ids reach the server', () => {
  it('turns route parameters into kebab-case placeholders', () => {
    expect(routeTemplate('/catalog/:productId()')).toBe('/catalog/[product-id]')
    expect(routeTemplate('/purchases/:purchaseId()/requests/:subOrderId()')).toBe('/purchases/[purchase-id]/requests/[sub-order-id]')
  })

  it('drops the query and the hash, keeps the root, falls back to /other', () => {
    expect(routeTemplate('/catalog?q=молоко#top')).toBe('/catalog')
    expect(routeTemplate('/')).toBe('/')
    expect(routeTemplate(undefined)).toBe('/other')
    expect(routeTemplate('/Каталог')).toBe('/other')
  })
})

describe('buildEvent and keys', () => {
  it('normalises the key, clamps numbers and leaves empty fields out', () => {
    const built = buildEvent({ name: 'TIMING', page: '/cart', role: 'CAFE', key: 'plan-recalculate', durationMs: 9_999_999, value: -5 })
    expect(built.key).toBe('PLAN_RECALCULATE')
    expect(built.durationMs).toBe(3_600_000)
    expect(built.value).toBe(0)
    expect(built).not.toHaveProperty('step')
  })

  it('an unsafe page becomes /other', () => {
    expect(buildEvent({ name: 'PAGE_VIEW', page: '/catalog/42?x=1', role: 'CAFE' }).page).toBe('/other')
  })

  it('error keys carry the status only', () => {
    expect(apiErrorKey(409)).toBe('API_409')
    expect(apiErrorKey(0)).toBe('API_NETWORK')
  })

  it('classifies answers: 2xx sent, 400 dropped, analytics off stops, the rest retries', () => {
    expect(classifyResponse(202)).toBe('ok')
    expect(classifyResponse(400)).toBe('drop')
    expect(classifyResponse(503, 'ANALYTICS_UNAVAILABLE')).toBe('unavailable')
    expect(classifyResponse(503, 'SERVICE_STARTING')).toBe('retry')
    expect(classifyResponse(500)).toBe('retry')
    expect(classifyResponse(0)).toBe('retry')
  })
})

describe('analytics queue', () => {
  it('keeps at most 1000 events and evicts the oldest', () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'retry')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    for (let i = 0; i < MAX_QUEUE + 5; i++) {
      queue.enqueue(event(i))
    }
    const events = queued(storage)
    expect(events).toHaveLength(MAX_QUEUE)
    expect(events[0]?.key).toBe('K5')
  })

  it('flushes by itself at the threshold and removes what the server accepted', async () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'ok')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    for (let i = 0; i < FLUSH_THRESHOLD; i++) {
      queue.enqueue(event(i))
    }
    await queue.flush()
    expect(send).toHaveBeenCalledTimes(1)
    expect(send.mock.calls[0]?.[0]).toHaveLength(FLUSH_THRESHOLD)
    expect(queue.size()).toBe(0)
  })

  it('keeps the events after a network or server error, drops them after a 400', async () => {
    const storage = memoryStorage()
    let answer: Awaited<ReturnType<BatchSender>> = 'retry'
    const queue = createAnalyticsQueue({ storage: () => storage, send: async () => answer })
    queue.enqueue(event(1))
    queue.enqueue(event(2))
    await queue.flush()
    expect(queue.size()).toBe(2)
    answer = 'drop'
    await queue.flush()
    expect(queue.size()).toBe(0)
  })

  it('a thrown sender is a retry, not a lost batch', async () => {
    const storage = memoryStorage()
    const offline: BatchSender = async () => {
      throw new Error('offline')
    }
    const queue = createAnalyticsQueue({ storage: () => storage, send: offline })
    queue.enqueue(event(1))
    await queue.flush()
    expect(queue.size()).toBe(1)
  })

  it('stops for good when the server says analytics is unavailable', async () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'unavailable')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    queue.enqueue(event(1))
    await queue.flush()
    expect(queue.isStopped()).toBe(true)
    queue.enqueue(event(2))
    await queue.flush()
    expect(send).toHaveBeenCalledTimes(1)
  })

  it('a hidden page sends one keepalive batch of at most 200 events', async () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'retry')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    for (let i = 0; i < 250; i++) {
      storage.data.set(QUEUE_KEY, JSON.stringify([...queued(storage), event(i)]))
    }
    send.mockImplementation(async () => 'ok')
    await queue.flush({ keepalive: true })
    expect(send).toHaveBeenCalledTimes(1)
    expect(send.mock.calls[0]?.[0]).toHaveLength(KEEPALIVE_BATCH)
    expect(send.mock.calls[0]?.[1]).toEqual({ keepalive: true })
    expect(queue.size()).toBe(50)
  })

  it('opting out collects nothing and forgets what was waiting', async () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'ok')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    queue.enqueue(event(1))
    queue.setOptOut(true)
    expect(isOptedOut(storage)).toBe(true)
    expect(queue.size()).toBe(0)
    queue.enqueue(event(2))
    await queue.flush()
    expect(queue.size()).toBe(0)
    expect(send).not.toHaveBeenCalled()
    setOptOut(storage, false)
    queue.enqueue(event(3))
    expect(queue.size()).toBe(1)
  })

  it('sign-out sends the queue and empties it even when sending fails', async () => {
    const storage = memoryStorage()
    const send = vi.fn<BatchSender>(async () => 'retry')
    const queue = createAnalyticsQueue({ storage: () => storage, send })
    queue.enqueue(event(1))
    await queue.flushAndClear()
    expect(send).toHaveBeenCalledTimes(1)
    expect(queue.size()).toBe(0)
  })

  it('blocked storage never throws', () => {
    const broken: KeyValueStorage = {
      getItem: () => { throw new Error('blocked') },
      setItem: () => { throw new Error('blocked') },
      removeItem: () => { throw new Error('blocked') },
    }
    const queue = createAnalyticsQueue({ storage: () => broken, send: async () => 'ok' })
    expect(() => queue.enqueue(event(1))).not.toThrow()
    expect(queue.size()).toBe(0)
  })
})
