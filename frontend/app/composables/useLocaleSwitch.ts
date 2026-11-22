import { switchLocale, type UiLocale } from '~/utils/locale-switch'

/** One way to change the interface language everywhere (menu, profile, auth layout). */
export const useLocaleSwitch = () => {
  const { locale, setLocale } = useI18n()

  const switchTo = async (code: UiLocale): Promise<void> => {
    await switchLocale(locale.value, code, setLocale, () => {
      if (import.meta.client) {
        window.location.reload()
      }
    })
  }

  return { switchTo }
}
