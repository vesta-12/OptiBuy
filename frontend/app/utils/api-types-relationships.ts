/**
 * Types of the supplier marks of a cafe (docs/api/05-relationships.md, D-35): «Мои поставщики» and the
 * hidden suppliers (the cafe's own black list). Only the cafe organization sees and changes them.
 */
import type { Uuid } from './api-types'

export type SupplierMark = 'MINE' | 'BLOCKED'

/** `supplierId`s of the published catalog. A supplier has at most one mark. */
export type SupplierMarks = { mine: Uuid[], blocked: Uuid[] }
