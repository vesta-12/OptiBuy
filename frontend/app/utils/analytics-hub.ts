/**
 * The place where screens report product-analytics events (D-40). The browser plugin installs the sink;
 * on the server, before it is installed, and for users who are signed out or opted out every call does nothing,
 * so a screen can call `trackFunnel(...)` without checks. Events carry no ids, names or texts — only the step,
 * a short key and a number.
 */
import type { FunnelStep } from './api-types-analytics'

export type AnalyticsSink = {
  funnel: (step: FunnelStep, value?: number) => void
  timing: (key: string, durationMs: number) => void
  clientError: (status: number) => void
  action: (key: string, value?: number) => void
  /** Before sign-out: sends the queue (the session still lives) and empties it. */
  flushForLogout: () => Promise<void>
}

let sink: AnalyticsSink | null = null

export const installAnalytics = (next: AnalyticsSink | null): void => {
  sink = next
}

export const trackFunnel = (step: FunnelStep, value?: number): void => sink?.funnel(step, value)
export const trackTiming = (key: string, durationMs: number): void => sink?.timing(key, durationMs)
export const trackAction = (key: string, value?: number): void => sink?.action(key, value)
export const trackClientError = (status: number): void => sink?.clientError(status)
export const flushAnalyticsForLogout = async (): Promise<void> => {
  try {
    await sink?.flushForLogout()
  }
  catch {
    // Signing out never waits for statistics.
  }
}

/** Steps that are recorded by entering a screen (cafe role); the rest are reported by the screens themselves. */
export const FUNNEL_BY_TEMPLATE: Readonly<Record<string, FunnelStep>> = {
  '/catalog/[product-id]': 'PRODUCT_OPEN',
  '/cart': 'CART_OPEN',
  '/cart/checkout': 'CHECKOUT_OPEN',
  '/purchases/[purchase-id]/requests/[sub-order-id]': 'REQUEST_OPENED',
}
