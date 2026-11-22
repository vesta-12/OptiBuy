export type UiLocale = 'ru' | 'kk'

/**
 * Switching the interface language: the choice is stored first (the `optibuy-locale` cookie),
 * then the page is reloaded so the server renders every string and every API answer
 * (categories, zones, validation messages) in the new language. Nothing happens for the current locale.
 */
export const switchLocale = async (
  current: string,
  next: UiLocale,
  store: (code: UiLocale) => Promise<unknown>,
  reload: () => void | Promise<void>,
): Promise<boolean> => {
  if (current === next) {
    return false
  }
  await store(next)
  await reload()
  return true
}
