/**
 * Shared vocabulary of independent facts and states (MVP_USER_STORIES §7).
 * One place maps each state to its label, tone and icon, so every screen says the same thing.
 *
 * These are UI view-model states. When the backend contracts for catalog/procurement land,
 * align the string values with the API enums instead of inventing new ones.
 */
import type { IconName } from './icons'

export type StatusTone = 'neutral' | 'info' | 'success' | 'warn' | 'error'

export type StatusMeta = {
  /** i18n key under `status.*` in i18n/locales/ru.json */
  labelKey: string
  tone: StatusTone
  icon: IconName
}

/** §7.3 — price: value + unit, plus where it came from and whether it needs refresh. */
export type PriceStatus = 'confirmed_by_supplier' | 'from_source' | 'needs_update' | 'unknown'
/** §7.3 — availability: confirmed / unknown / absent. Unknown is never shown as available. */
export type AvailabilityStatus = 'confirmed' | 'unknown' | 'absent'
/** §7.3 — delivery: known amount or rule / needs clarification. Free only when explicitly known. */
/** `pickup` (D-38): the cafe collects the order itself — a known 0, never «бесплатная доставка». */
export type DeliveryStatus = 'known' | 'free_confirmed' | 'needs_clarification' | 'pickup'
/** §7.3 — match between need and offer. */
export type MatchStatus = 'exact' | 'allowed_analog' | 'needs_confirmation' | 'unsuitable'
/** §7.3 — document: provided ≠ verified. */
export type DocumentStatus = 'provided' | 'verified'
/** §7.2 — request to one supplier; every state after `prepared` is marked by the user. */
export type RequestStatus = 'prepared' | 'awaiting_confirmation' | 'confirmed_by_user' | 'changed_by_user' | 'declined_by_user'
/** §7.1 — purchase lifecycle. */
export type PurchaseStatus = 'draft' | 'calculated' | 'recalculation_required'
/** §7.1 — calculation result completeness. */
export type ResultCompleteness = 'complete' | 'partial' | 'no_feasible_option'

export const priceStatus: Record<PriceStatus, StatusMeta> = {
  confirmed_by_supplier: { labelKey: 'status.price.confirmed_by_supplier', tone: 'success', icon: 'checkcircle' },
  from_source: { labelKey: 'status.price.from_source', tone: 'info', icon: 'link' },
  needs_update: { labelKey: 'status.price.needs_update', tone: 'warn', icon: 'refresh' },
  unknown: { labelKey: 'status.price.unknown', tone: 'warn', icon: 'question' },
}

export const availabilityStatus: Record<AvailabilityStatus, StatusMeta> = {
  confirmed: { labelKey: 'status.availability.confirmed', tone: 'success', icon: 'package' },
  unknown: { labelKey: 'status.availability.unknown', tone: 'warn', icon: 'question' },
  absent: { labelKey: 'status.availability.absent', tone: 'error', icon: 'x' },
}

export const deliveryStatus: Record<DeliveryStatus, StatusMeta> = {
  known: { labelKey: 'status.delivery.known', tone: 'info', icon: 'truck' },
  free_confirmed: { labelKey: 'status.delivery.free_confirmed', tone: 'success', icon: 'truck' },
  needs_clarification: { labelKey: 'status.delivery.needs_clarification', tone: 'warn', icon: 'truck' },
  pickup: { labelKey: 'status.delivery.pickup', tone: 'info', icon: 'store' },
}

export const matchStatus: Record<MatchStatus, StatusMeta> = {
  exact: { labelKey: 'status.match.exact', tone: 'success', icon: 'check' },
  allowed_analog: { labelKey: 'status.match.allowed_analog', tone: 'info', icon: 'compare' },
  needs_confirmation: { labelKey: 'status.match.needs_confirmation', tone: 'warn', icon: 'question' },
  unsuitable: { labelKey: 'status.match.unsuitable', tone: 'error', icon: 'x' },
}

export const documentStatus: Record<DocumentStatus, StatusMeta> = {
  provided: { labelKey: 'status.document.provided', tone: 'neutral', icon: 'file' },
  verified: { labelKey: 'status.document.verified', tone: 'success', icon: 'shield' },
}

export const requestStatus: Record<RequestStatus, StatusMeta> = {
  prepared: { labelKey: 'status.request.prepared', tone: 'neutral', icon: 'clipboard' },
  awaiting_confirmation: { labelKey: 'status.request.awaiting_confirmation', tone: 'info', icon: 'clock' },
  confirmed_by_user: { labelKey: 'status.request.confirmed_by_user', tone: 'success', icon: 'checkcircle' },
  changed_by_user: { labelKey: 'status.request.changed_by_user', tone: 'warn', icon: 'refresh' },
  declined_by_user: { labelKey: 'status.request.declined_by_user', tone: 'error', icon: 'x' },
}

export const purchaseStatus: Record<PurchaseStatus, StatusMeta> = {
  draft: { labelKey: 'status.purchase.draft', tone: 'neutral', icon: 'clipboard' },
  calculated: { labelKey: 'status.purchase.calculated', tone: 'info', icon: 'compare' },
  recalculation_required: { labelKey: 'status.purchase.recalculation_required', tone: 'warn', icon: 'refresh' },
}

export const resultCompleteness: Record<ResultCompleteness, StatusMeta> = {
  complete: { labelKey: 'status.result.complete', tone: 'success', icon: 'checkcircle' },
  partial: { labelKey: 'status.result.partial', tone: 'warn', icon: 'circlealert' },
  no_feasible_option: { labelKey: 'status.result.no_feasible_option', tone: 'error', icon: 'alert' },
}

export const statusVocabulary = {
  price: priceStatus,
  availability: availabilityStatus,
  delivery: deliveryStatus,
  match: matchStatus,
  document: documentStatus,
  request: requestStatus,
  purchase: purchaseStatus,
  result: resultCompleteness,
} as const

export type StatusKind = keyof typeof statusVocabulary
