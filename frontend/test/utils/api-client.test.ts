import { describe, expect, it, vi } from 'vitest'
import {
  createApiClient,
  isApiError,
  newIdempotencyKey,
  toApiError,
  type ApiError,
  type FetchOptions,
} from '../../app/utils/api-client'
import { createAttemptKey } from '../../app/utils/session'
import validationFixture from '../../../docs/api/fixtures/identity/branch-archive-is-default.json'

/** What `$fetch` throws for an HTTP error. */
const httpError = (status: number, data: unknown, requestId?: string) => ({
  status,
  data,
  response: { headers: { get: (name: string) => (name === 'x-request-id' ? (requestId ?? null) : null) } },
})

const csrfProblem = { status: 403, code: 'CSRF_INVALID', title: 'Forbidden' }

const setup = (responses: Array<unknown | Error>, cookie: string | null = 'token-1') => {
  const calls: Array<{ url: string, options: FetchOptions }> = []
  const queue = [...responses]
  const fetcher = vi.fn(async (url: string, options: FetchOptions) => {
    calls.push({ url, options })
    const next = queue.shift()
    if (next instanceof Error || (next && typeof next === 'object' && 'status' in (next as object) && 'data' in (next as object))) {
      throw next
    }
    return next
  })
  const refreshCsrf = vi.fn(async () => 'token-fresh')
  const client = createApiClient({ fetcher, readCsrf: () => cookie, refreshCsrf })
  return { client, calls, fetcher, refreshCsrf }
}

describe('api client: error mapping', () => {
  it('turns problem+json into ApiError with code, status and requestId', async () => {
    const problem = { ...validationFixture.body }
    const { client } = setup([httpError(409, problem)])
    const failure = await client.request('/api/x').catch((error: unknown) => error)
    expect(isApiError(failure)).toBe(true)
    const error = failure as ApiError
    expect(error.status).toBe(409)
    expect(error.code).toBe('BRANCH_IS_DEFAULT')
    expect(error.requestId).toBe(problem.requestId)
    expect(error.problem?.detail).toContain('основной')
  })

  it('falls back to the X-Request-Id header when the body is not a Problem (proxy 502)', () => {
    const error = toApiError(httpError(502, '<html>Bad gateway</html>', 'req-77'))
    expect(error.problem).toBeNull()
    expect(error.status).toBe(502)
    expect(error.code).toBe('INTERNAL_ERROR')
    expect(error.requestId).toBe('req-77')
  })

  it('marks a failed connection as NETWORK_ERROR', () => {
    const error = toApiError(new TypeError('Failed to fetch'))
    expect(error.status).toBe(0)
    expect(error.code).toBe('NETWORK_ERROR')
  })

  it('keeps field errors of a validation problem for the form', async () => {
    const problem = {
      status: 400,
      code: 'VALIDATION_FAILED',
      requestId: 'r1',
      errors: [{ field: 'address.street', message: 'Укажите улицу' }],
    }
    const { client } = setup([httpError(400, problem)])
    const error = await client.request('/api/x', { method: 'POST', body: {} }).catch((e: unknown) => e as ApiError)
    expect((error as ApiError).problem?.errors).toEqual([{ field: 'address.street', message: 'Укажите улицу' }])
  })
})

describe('api client: CSRF', () => {
  it('sends the token on unsafe methods only', async () => {
    const { client, calls } = setup([{ ok: 1 }, { ok: 2 }])
    await client.request('/api/a')
    await client.request('/api/b', { method: 'POST', body: { a: 1 } })
    expect(calls[0]!.options.headers).not.toHaveProperty('X-XSRF-TOKEN')
    expect(calls[1]!.options.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1' })
  })

  it('fetches a token before the first unsafe request when there is no cookie', async () => {
    const { client, calls, refreshCsrf } = setup([{ ok: 1 }], null)
    await client.request('/api/b', { method: 'POST' })
    expect(refreshCsrf).toHaveBeenCalledTimes(1)
    expect(calls[0]!.options.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-fresh' })
  })

  it('on 403 CSRF_INVALID refreshes the token and repeats once with the same Idempotency-Key', async () => {
    const { client, calls, refreshCsrf } = setup([httpError(403, csrfProblem), { id: 'org-1' }])
    const result = await client.request('/api/organizations', { method: 'POST', body: { name: 'A' }, idempotencyKey: 'key-1' })
    expect(result).toEqual({ id: 'org-1' })
    expect(refreshCsrf).toHaveBeenCalledTimes(1)
    expect(calls).toHaveLength(2)
    expect(calls[0]!.options.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-1', 'Idempotency-Key': 'key-1' })
    expect(calls[1]!.options.headers).toMatchObject({ 'X-XSRF-TOKEN': 'token-fresh', 'Idempotency-Key': 'key-1' })
  })

  it('does not loop: a second CSRF failure is reported', async () => {
    const { client, calls } = setup([httpError(403, csrfProblem), httpError(403, csrfProblem)])
    const error = await client.request('/api/x', { method: 'POST' }).catch((e: unknown) => e as ApiError)
    expect((error as ApiError).code).toBe('CSRF_INVALID')
    expect(calls).toHaveLength(2)
  })

  it('does not retry other 403 errors', async () => {
    const { client, calls } = setup([httpError(403, { status: 403, code: 'ACCESS_DENIED' })])
    await expect(client.request('/api/x', { method: 'POST' })).rejects.toMatchObject({ code: 'ACCESS_DENIED' })
    expect(calls).toHaveLength(1)
  })
})

describe('api client: Idempotency-Key', () => {
  it('is sent only when given', async () => {
    const { client, calls } = setup([{}, {}])
    await client.request('/api/a', { method: 'POST' })
    await client.request('/api/b', { method: 'POST', idempotencyKey: 'k' })
    expect(calls[0]!.options.headers).not.toHaveProperty('Idempotency-Key')
    expect(calls[1]!.options.headers).toMatchObject({ 'Idempotency-Key': 'k' })
  })

  it('generates v4-shaped UUIDs', () => {
    expect(newIdempotencyKey()).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}$/)
  })

  it('keeps one key per attempt: the same body reuses it, a changed body or a success starts a new one', () => {
    let counter = 0
    const attempt = createAttemptKey(() => `key-${++counter}`)
    const body = { name: 'Кофейня', type: 'CAFE' }
    expect(attempt.keyFor(body)).toBe('key-1')
    expect(attempt.keyFor({ ...body })).toBe('key-1') // retry after a failure
    expect(attempt.keyFor({ ...body, name: 'Другая' })).toBe('key-2') // edited form
    attempt.done()
    expect(attempt.keyFor({ ...body, name: 'Другая' })).toBe('key-3') // after success
  })
})
