/**
 * Variant styling for OptiBuy components (tailwind-variants + tailwind-merge).
 *
 * tailwind-merge must know our custom theme keys, otherwise `rounded-component`
 * and `shadow-soft` would not be deduplicated against other rounded-/shadow- classes.
 */
import { cnMerge, createTV, type TWMConfig } from 'tailwind-variants'

const config: TWMConfig = {
  twMerge: true,
  twMergeConfig: {
    extend: {
      theme: {
        radius: ['control', 'component', 'screen-card', 'panel', 'field'],
        shadow: ['soft', 'lift'],
        font: ['display'],
      },
    },
  },
}

export const tv = createTV(config)

export type { VariantProps } from 'tailwind-variants'

/** Joins classes and resolves Tailwind conflicts (later wins). */
export const cn = (...classes: Parameters<typeof cnMerge>) => cnMerge(...classes)(config) ?? ''
