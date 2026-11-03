/**
 * Item model of <ODropdownMenu>. A plain object list keeps menus declarative and testable:
 * actions go through `onSelect`, navigation through `to`.
 */
import type { IconName } from './icons'

export type MenuItem
  = | {
    type?: 'item'
    id: string
    label: string
    icon?: IconName
    /** Internal route: the item renders as a link and navigates on select. */
    to?: string
    /** Muted second line under the label. */
    hint?: string
    /** Destructive action (delete, leave): error colour; the label must still say what happens. */
    danger?: boolean
    disabled?: boolean
    /** Defined (true or false) → the item is a checkbox and shows a check mark while true. */
    checked?: boolean
    onSelect?: () => void
  }
  | { type: 'separator', id: string }
  | { type: 'label', id: string, label: string }
