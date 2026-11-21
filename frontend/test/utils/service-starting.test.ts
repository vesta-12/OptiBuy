import { describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OServiceStarting from '~/components/domain/OServiceStarting.vue'
import { ApiError } from '~/utils/api-client'
import { createWaker, formatElapsed, isServiceStarting, retryWhileStarting, ServiceStartTimeout, SERVICE_GIVE_UP_MS, WAKE_INTERVAL_MS } from '~/utils/service-starting'

const failure = (status: number, code: string, withProblem = true) =>
  new ApiError({ status, code, message: code, problem: withProblem ? { status, code } : null, requestId: null })

describe('service starting (Q-05)', () => {
  it('recognises SERVICE_STARTING, network errors and bare gateway answers only', () => {
    expect(isServiceStarting(failure(503, 'SERVICE_STARTING'))).toBe(true)
    expect(isServiceStarting(failure(0, 'NETWORK_ERROR', false))).toBe(true)
    expect(isServiceStarting(failure(502, 'INTERNAL_ERROR', false))).toBe(true)
    expect(isServiceStarting(failure(429, 'INTERNAL_ERROR', false))).toBe(true)
    expect(isServiceStarting(failure(429, 'RATE_LIMITED'))).toBe(false)
    expect(isServiceStarting(failure(500, 'INTERNAL_ERROR'))).toBe(false)
    expect(isServiceStarting(failure(401, 'UNAUTHENTICATED'))).toBe(false)
    expect(isServiceStarting(new Error('x'))).toBe(false)
  })

  it('retries every interval until the call succeeds and reports the state', async () => {
    const pauses: number[] = []
    const states: boolean[] = []
    let calls = 0
    const result = await retryWhileStarting(async () => {
      calls++
      if (calls < 3) throw failure(503, 'SERVICE_STARTING')
      return 'me'
    }, { sleep: async (ms) => { pauses.push(ms) }, onChange: v => states.push(v) })
    expect(result).toBe('me')
    expect(pauses).toEqual([5000, 5000])
    expect(states).toEqual([true, false])
  })

  it('throws any other error at once', async () => {
    let calls = 0
    await expect(retryWhileStarting(async () => {
      calls++
      throw failure(500, 'INTERNAL_ERROR')
    }, { sleep: async () => undefined })).rejects.toThrow('INTERNAL_ERROR')
    expect(calls).toBe(1)
  })

  it('gives up after 6 minutes of asking every 5 seconds', async () => {
    let time = 0
    let calls = 0
    await expect(retryWhileStarting(async () => {
      calls++
      throw failure(503, 'SERVICE_STARTING')
    }, { now: () => time, sleep: async (ms) => { time += ms } })).rejects.toBeInstanceOf(ServiceStartTimeout)
    expect(SERVICE_GIVE_UP_MS).toBe(360_000)
    expect(calls).toBe(73) // attempts at 0, 5 s ... 360 s
    expect(time).toBe(360_000)
  })

  it('formats elapsed time as m:ss', () => {
    expect(formatElapsed(80_000)).toBe('1:20')
    expect(formatElapsed(5_000)).toBe('0:05')
    expect(formatElapsed(-1)).toBe('0:00')
  })

  it('wakes the backend from the browser at once and then every 20 s until stopped', () => {
    vi.useFakeTimers()
    try {
      const fetcher = vi.fn(async () => new Response(null))
      const waker = createWaker('https://backend.example/api/auth/csrf', { fetcher: fetcher as unknown as typeof fetch })
      expect(fetcher).not.toHaveBeenCalled()
      waker.start()
      expect(fetcher).toHaveBeenCalledTimes(1)
      expect(fetcher).toHaveBeenCalledWith('https://backend.example/api/auth/csrf', { mode: 'no-cors', cache: 'no-store', credentials: 'omit' })
      vi.advanceTimersByTime(WAKE_INTERVAL_MS * 3)
      expect(fetcher).toHaveBeenCalledTimes(4)
      waker.start() // a second start does not double the timer
      vi.advanceTimersByTime(WAKE_INTERVAL_MS)
      expect(fetcher).toHaveBeenCalledTimes(5)
      waker.stop()
      vi.advanceTimersByTime(WAKE_INTERVAL_MS * 5)
      expect(fetcher).toHaveBeenCalledTimes(5)
    }
    finally {
      vi.useRealTimers()
    }
  })

  it('ignores a failing wake request and never wakes without a URL', async () => {
    vi.useFakeTimers()
    try {
      const failing = vi.fn(async () => {
        throw new TypeError('blocked')
      })
      createWaker('https://b/x', { fetcher: failing as unknown as typeof fetch }).start()
      await Promise.resolve()
      expect(failing).toHaveBeenCalledTimes(1)
      const off = vi.fn(async () => new Response(null))
      const waker = createWaker('', { fetcher: off as unknown as typeof fetch })
      waker.start()
      vi.advanceTimersByTime(WAKE_INTERVAL_MS * 3)
      expect(off).not.toHaveBeenCalled()
    }
    finally {
      vi.useRealTimers()
    }
  })

  it('renders a polite status with the waiting text', async () => {
    const wrapper = await mountSuspended(OServiceStarting)
    expect(wrapper.get('[role="status"]').attributes('aria-live')).toBe('polite')
    expect(wrapper.text()).toContain('Сервис запускается, это займёт несколько минут')
  })
})
