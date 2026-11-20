/**
 * Unified backend error format: RFC 9457 problem+json with a stable `code`
 * and field `errors` for validation (see docs/architecture/backend.md).
 */
export type ProblemFieldError = {
  field: string
  message: string
}

export type Problem = {
  type?: string
  title?: string
  status: number
  detail?: string
  instance?: string
  code: string
  /** Equals the `X-Request-Id` header; quote it to support (D-24). */
  requestId?: string
  errors?: ProblemFieldError[]
  /** D-34, `409 PRODUCT_ALREADY_EXISTS`: the product that already has this name and brand. */
  productId?: string
}

export const isProblem = (value: unknown): value is Problem =>
  typeof value === 'object'
  && value !== null
  && typeof (value as Problem).status === 'number'
  && typeof (value as Problem).code === 'string'

/** Extracts a Problem from an ofetch/$fetch error, if the backend sent one. */
export const toProblem = (error: unknown): Problem | null => {
  const data = (error as { data?: unknown } | null)?.data
  return isProblem(data) ? data : null
}
