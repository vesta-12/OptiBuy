import { describe, expect, it } from 'vitest'
import { ApiError } from '~/utils/api-client'
import { attemptThenWaitInBackground, type BackgroundOutcome } from '~/utils/service-starting'

const starting = () => new ApiError({ status: 503, code: 'SERVICE_STARTING', message: 'x', problem: { status: 503, code: 'SERVICE_STARTING' }, requestId: null })
const unauthorized = () => new ApiError({ status: 401, code: 'UNAUTHENTICATED', message: 'x', problem: { status: 401, code: 'UNAUTHENTICATED' }, requestId: null })

/** A sleep that waits until the test releases it, so "the loop is still running" is observable. */
const gate = () => {
  const waiting: Array<() => void> = []
  return {
    sleep: () => new Promise<void>(resolve => waiting.push(resolve)),
    release: () => waiting.shift()?.(),
    pending: () => waiting.length,
  }
}
const tick = () => new Promise<void>(resolve => setTimeout(resolve, 0))
const noop = () => undefined

describe('attemptThenWaitInBackground (Q-07: app init must not await the wait loop)', () => {
  it('returns at once with starting=true while the backend is down, then flips it off in the background', async () => {
    const sleeper = gate()
    const states: boolean[] = []
    const settled: Array<BackgroundOutcome<string>> = []
    let up = false
    const attempt = async () => {
      if (!up) throw starting()
      return 'me'
    }
    const outcome = await attemptThenWaitInBackground(attempt, {
      sleep: sleeper.sleep,
      onChange: v => states.push(v),
      onSettled: o => settled.push(o),
    })
    // resolved although the service is still down: initialisation (middleware) can finish, the app mounts
    expect(outcome).toEqual({ ready: false })
    expect(states).toEqual([true])
    expect(settled).toEqual([])
    await tick()
    expect(sleeper.pending()).toBe(1)

    up = true
    sleeper.release()
    await tick()
    expect(states).toEqual([true, false])
    expect(settled).toEqual([{ status: 'done', value: 'me' }])
  })

  it('settles with the answer of the background loop (readMe turns a 401 into "signed out", so a guest lands on login)', async () => {
    const sleeper = gate()
    const settled: Array<BackgroundOutcome<string>> = []
    let calls = 0
    const attempt = async () => {
      calls++
      if (calls === 1) throw starting()
      return 'signed-out'
    }
    await attemptThenWaitInBackground(attempt, { sleep: sleeper.sleep, onChange: noop, onSettled: o => settled.push(o) })
    sleeper.release()
    await tick()
    expect(settled).toEqual([{ status: 'done', value: 'signed-out' }])
  })

  it('reports a timeout without clearing the state, and other errors as failed', async () => {
    let clock = 0
    const settled: Array<BackgroundOutcome<string>> = []
    const states: boolean[] = []
    await attemptThenWaitInBackground(async () => {
      throw starting()
    }, {
      now: () => clock,
      sleep: async () => {
        clock += 400_000
      },
      onChange: v => states.push(v),
      onSettled: o => settled.push(o),
    })
    await tick()
    expect(settled).toEqual([{ status: 'timeout' }])
    expect(states).toEqual([true])

    const failed: Array<BackgroundOutcome<string>> = []
    let calls = 0
    await attemptThenWaitInBackground(async () => {
      calls++
      throw calls === 1 ? starting() : new Error('boom')
    }, { sleep: async () => undefined, onChange: noop, onSettled: o => failed.push(o) })
    await tick()
    expect(failed[0]?.status).toBe('failed')
  })

  it('returns the value of a first attempt that works and rethrows errors that are not "starting"', async () => {
    const outcome = await attemptThenWaitInBackground(async () => 'ok', { onChange: noop, onSettled: noop })
    expect(outcome).toEqual({ ready: true, value: 'ok' })
    await expect(attemptThenWaitInBackground(async () => {
      throw unauthorized()
    }, { onChange: noop, onSettled: noop })).rejects.toBeInstanceOf(ApiError)
  })

  it('skips the first try when the server render already found the service starting', async () => {
    const sleeper = gate()
    let calls = 0
    const outcome = await attemptThenWaitInBackground(async () => {
      calls++
      throw starting()
    }, { assumeStarting: true, sleep: sleeper.sleep, onChange: noop, onSettled: noop })
    expect(outcome).toEqual({ ready: false })
    // only the background loop's own first call has happened; the awaited first try was skipped
    await tick()
    expect(calls).toBe(1)
  })
})
