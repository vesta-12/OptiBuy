/**
 * Types of «Найти поставщика» (docs/api/10-sourcing.md, D-36). Found suppliers are not platform
 * members: they are shown only to the cafe that made the request.
 */
import type { Uuid } from './api-types'
import type { Instant } from './api-types-catalog'

export type SourcingChannel = 'WHATSAPP' | 'EMAIL' | 'TELEGRAM' | 'PHONE' | 'WEBSITE'

/** Channels the cafe marks with «Написать»; calls and the website are never marked. */
export type MarkableChannel = Extract<SourcingChannel, 'WHATSAPP' | 'EMAIL' | 'TELEGRAM'>

export type SourcingContact = {
  channel: SourcingChannel
  /** WHATSAPP/PHONE — E.164; EMAIL — address; TELEGRAM — name without @; WEBSITE — https URL. */
  value: string
  display: string
  /** true: the channel is derived (WhatsApp from a Kazakh mobile number), not found. */
  derived: boolean
}

export type SourcingCandidate = {
  id: Uuid
  name: string
  address: string | null
  source: 'TWOGIS' | 'WEB'
  sourceUrl: string | null
  reasons: string[]
  contacts: SourcingContact[]
  contactedChannels: SourcingChannel[]
}

export type SourcingRequest = {
  id: Uuid
  query: string
  quantity: string | null
  note: string | null
  category: { id: Uuid, name: string } | null
  message: string
  candidates: SourcingCandidate[]
  createdAt: Instant
}

export type CreateSourcingRequest = {
  query: string
  quantity?: string
  note?: string
}
