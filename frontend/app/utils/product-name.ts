/**
 * D-34: the brand is part of the product, so it is visible in the name: «Сметана 20 % 400 г «Ферма Алатау»».
 * Same rule as the server `displayName`: the name alone when there is no brand or the name already contains the
 * brand (case-insensitive). Use it where the API gives `name` and `brand` separately (cart, plan, purchase lines,
 * seller rows); catalog products already carry `displayName`.
 */
export const productDisplayName = (name: string, brand?: string | null): string => {
  const title = name.trim()
  const mark = brand?.trim()
  if (!mark || title.toLocaleLowerCase().includes(mark.toLocaleLowerCase())) {
    return title
  }
  return `${title} «${mark}»`
}

/** The name the API sent, or the one built from name and brand when the response has no `displayName` yet. */
export const displayNameOf = (product: { name: string, brand?: string | null, displayName?: string | null }): string =>
  product.displayName?.trim() || productDisplayName(product.name, product.brand)

/** Brand line under/next to the title only when the display name does not already show it. */
export const brandIsInName = (displayName: string, brand?: string | null): boolean => {
  const mark = brand?.trim()
  return !mark || displayName.toLocaleLowerCase().includes(mark.toLocaleLowerCase())
}

/** Operator side: `AdminProduct` has a localized name; the Russian one plus the brand (D-34). */
export const adminProductName = (product: { name: { ru: string }, brand: string | null, displayName?: string | null }): string =>
  displayNameOf({ name: product.name.ru, brand: product.brand, displayName: product.displayName })

const brandKey = (brand?: string | null): string => (brand ?? '').replace(/[«»"'“”„]/g, '').replace(/\s+/g, ' ').trim().toLocaleLowerCase()

/** Same comparison as the server (case, spaces and quotes ignored; two missing brands are the same). */
export const sameBrand = (left?: string | null, right?: string | null): boolean => brandKey(left) === brandKey(right)
