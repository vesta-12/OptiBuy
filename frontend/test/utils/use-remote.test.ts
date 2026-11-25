import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { defineComponent, h } from 'vue'
import { ApiError } from '~/utils/api-client'

const flush = async (): Promise<void> => {
  for (let i = 0; i < 5; i++) {
    await Promise.resolve()
  }
}

const mountRemote = async (load: () => Promise<string>) => {
  let result!: ReturnType<typeof useRemote<string>>
  await mountSuspended(defineComponent({
    setup() {
      result = useRemote(load, [])
      return () => h('div')
    },
  }))
  await flush()
  return result
}

const failure = (status: number) => new ApiError({ status, code: 'X', message: 'x', problem: null, requestId: null })

describe('useRemote online re-run (D-41)', () => {
  it('reloads a network failure when the browser comes back online', async () => {
    let calls = 0
    const remote = await mountRemote(async () => {
      calls += 1
      if (calls === 1) {
        throw failure(0)
      }
      return 'ok'
    })
    expect(remote.error.value?.status).toBe(0)
    window.dispatchEvent(new Event('online'))
    await flush()
    expect(calls).toBe(2)
    expect(remote.data.value).toBe('ok')
    expect(remote.error.value).toBeNull()
  })

  it('does not reload other errors', async () => {
    let calls = 0
    const remote = await mountRemote(async () => {
      calls += 1
      throw failure(403)
    })
    expect(remote.error.value?.status).toBe(403)
    window.dispatchEvent(new Event('online'))
    await flush()
    expect(calls).toBe(1)
  })
})
