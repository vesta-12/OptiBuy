import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OServiceStarting from '~/components/domain/OServiceStarting.vue'
import { ApiError } from '~/utils/api-client'
import { isServiceStarting, retryWhileStarting } from '~/utils/service-starting'

const failure = (status: number, code: string, withProblem = true) =>
  new ApiError({ status, code, message: code, problem: withProblem ? { status, code } : null, requestId: null })

describe('service starting (Q-05)', () => {
  it('recognises SERVICE_STARTING, network errors and bare gateway answers only', () => {
    expect(isServiceStarting(failure(503, 'SERVICE_STARTING'))).toBe(true)
    expect(isServiceStarting(failure(0, 'NETWORK_ERROR', false))).toBe(true)
    expect(isServiceStarting(failure(502, 'INTERNAL_ERROR', false))).toBe(true)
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

  it('renders a polite status with the waiting text', async () => {
    const wrapper = await mountSuspended(OServiceStarting)
    expect(wrapper.get('[role="status"]').attributes('aria-live')).toBe('polite')
    expect(wrapper.text()).toContain('Сервис запускается, это займёт до двух минут')
  })
})
