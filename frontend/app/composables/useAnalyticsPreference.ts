/**
 * The «Анонимная статистика для улучшения OptiBuy» switch (D-40): on by default, kept in this browser
 * (`optibuy-analytics-optout` in localStorage). Switching off also forgets the events waiting to be sent.
 * The cafe's own activity (Итоги года) is separate and does not follow this switch.
 */
import { isOptedOut, setOptOut } from '~/utils/analytics-queue'

const storage = (): Storage | null => {
  try {
    return window.localStorage
  }
  catch {
    return null
  }
}

export const useAnalyticsPreference = () => {
  const enabled = ref(true)

  onMounted(() => {
    enabled.value = !isOptedOut(storage())
  })

  const setEnabled = (value: boolean): void => {
    enabled.value = value
    setOptOut(storage(), !value)
  }

  return { enabled, setEnabled }
}
