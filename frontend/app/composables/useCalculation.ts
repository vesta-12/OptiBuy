/**
 * Calculation of a need (F-OPT-*): the latest result, run a new one, read one by id. A calculation is
 * not an order; the result is shown as it came, nothing is relaxed or filled in on the client.
 */
import type { Calculation } from '~/utils/api-types-procurement'
import { isApiError } from '~/utils/api-client'

export type CalculationLoadState = 'idle' | 'loading' | 'ready' | 'none' | 'error'

export const useCalculation = (cartId: string) => {
  const api = useProcurementApi()
  const { t } = useI18n()
  const { toast } = useToast()
  const { handle } = useErrorHandling()

  const calculation = ref<Calculation | null>(null)
  const state = ref<CalculationLoadState>('idle')
  const running = ref(false)

  /** `none` — the need was never calculated (the API answers 404). */
  const loadLatest = async (): Promise<void> => {
    state.value = 'loading'
    try {
      calculation.value = await api.latestCalculation(cartId)
      state.value = calculation.value ? 'ready' : 'none'
    }
    catch (error) {
      state.value = 'error'
      throw error
    }
  }

  const loadById = async (calculationId: string): Promise<void> => {
    state.value = 'loading'
    try {
      calculation.value = await api.getCalculation(cartId, calculationId)
      state.value = 'ready'
    }
    catch (error) {
      state.value = 'error'
      throw error
    }
  }

  /**
   * Starts a calculation for the version of the need the user sees. Resolves to the result or `null`
   * (the reason is already shown: missing data, a concurrent change, a network failure).
   */
  const run = async (cartVersion: number): Promise<Calculation | null> => {
    running.value = true
    try {
      calculation.value = await api.runCalculation(cartId, cartVersion)
      state.value = 'ready'
      return calculation.value
    }
    catch (error) {
      if (isApiError(error) && error.code === 'CONCURRENT_MODIFICATION') {
        toast({ title: t('cart.conflict.title'), description: t('cart.conflict.text'), tone: 'warn' })
      }
      else {
        handle(error, {
          title: t('cart.calculate.failed'),
          messages: {
            CALCULATION_PRECONDITION: t('cart.calculate.blockedText'),
            CART_CHECKED_OUT: t('cart.errors.checkedOut'),
          },
        })
      }
      return null
    }
    finally {
      running.value = false
    }
  }

  return { calculation, state, running, loadLatest, loadById, run }
}
