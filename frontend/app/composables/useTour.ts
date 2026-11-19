/**
 * First-run guided tour of one page. Call `useTour('<key>', { ready })` from the page's `<script setup>`; `ready`
 * says the page data is loaded so the `data-tour` anchors exist. The tour starts once per page visit for a user whose
 * tour state is active and has not seen this tour (see `utils/tour-state.ts`). driver.js and its CSS are loaded lazily,
 * in the browser only, so SSR and the bundle of other pages are untouched.
 */
import type { Driver } from 'driver.js'
import type { MaybeRefOrGetter } from 'vue'
import type { TourState } from '~/utils/api-types'
import { markSeen, restart as restartState, saveTourState, shouldShow, skipAll } from '~/utils/tour-state'
import { resolveTourSteps, TOURS, type TourKey } from '~/utils/tours'

/** Delay after the page is ready: lets the layout settle before anchors are measured. */
const START_DELAY_MS = 400

/** Saves the tour state: the session's `me.tour` is updated at once, then the server gets it (see `saveTourState`). */
export const useTourState = () => {
  const session = useSession()
  const api = useApi()
  const save = (next: TourState): Promise<void> => saveTourState(next, {
    apply: (state) => {
      if (session.me.value) {
        session.me.value = { ...session.me.value, tour: state }
      }
    },
    put: state => api<TourState>('/api/auth/me/tour', { method: 'PUT', body: state }),
  })
  return { save }
}

type MountedTour = { key: TourKey, start: () => void }

/** The tour of the page that is mounted now (browser only): «Показать подсказки» in the account menu starts it again. */
let mounted: MountedTour | null = null

const escapeHtml = (text: string): string =>
  text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')

export const useTour = (key: TourKey, options: { ready?: MaybeRefOrGetter<boolean> } = {}): void => {
  if (!import.meta.client) {
    return
  }
  const session = useSession()
  const tourState = useTourState()
  const serviceStarting = useServiceStarting()
  const route = useRoute()
  const { t } = useI18n()

  let instance: Driver | null = null
  let timer: ReturnType<typeof setTimeout> | undefined
  let started = false
  let disposed = false

  const userId = (): string | null => session.me.value?.id ?? null
  const isReady = (): boolean => toValue(options.ready ?? true)
  const canStart = (force: boolean): boolean => {
    const id = userId()
    return id !== null && isReady() && !serviceStarting.starting.value && (force || shouldShow(session.me.value?.tour, key))
  }

  const stop = (): void => {
    clearTimeout(timer)
    const current = instance
    instance = null
    try {
      current?.destroy()
    }
    catch {
      // the page is already gone
    }
  }

  const launch = async (): Promise<void> => {
    const [{ driver }] = await Promise.all([import('driver.js'), import('driver.js/dist/driver.css')])
    const id = userId()
    if (disposed || !id) {
      return
    }
    const steps = resolveTourSteps(TOURS[key])
    if (steps.length === 0) {
      return
    }
    const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    let closed = false

    const finish = (skip: boolean): void => {
      if (closed) {
        return
      }
      closed = true
      const state = session.me.value?.tour
      if (state) {
        void tourState.save(skip ? skipAll(state) : markSeen(state, key))
      }
      const current = instance
      instance = null
      current?.destroy()
    }

    const created = driver({
      steps: steps.map(({ def, element }) => ({
        ...(element ? { element } : {}),
        popover: {
          title: escapeHtml(t(def.titleKey)),
          description: escapeHtml(t(def.bodyKey)),
          ...(def.side ? { side: def.side, align: 'center' as const } : {}),
        },
      })),
      popoverClass: 'o-tour',
      showProgress: steps.length > 1,
      progressText: t('tour.progress', { current: '{{current}}', total: '{{total}}' }),
      nextBtnText: t('tour.buttons.next'),
      prevBtnText: t('tour.buttons.prev'),
      doneBtnText: t('tour.buttons.done'),
      closeBtnLabel: t('tour.buttons.close'),
      allowClose: true,
      // A stray click on the dimmed page must not end the tour: it closes with × / Esc / the buttons only.
      overlayClickBehavior: 'none',
      // A dark brand tone is readable on both themes (the ink token turns light in the dark theme).
      overlayColor: 'var(--darkbrand)',
      overlayOpacity: 0.6,
      stagePadding: 6,
      animate: !reduceMotion,
      smoothScroll: !reduceMotion,
      onPopoverRender: (popover) => {
        if (!popover.footer.querySelector('.o-tour-skip')) {
          const skip = document.createElement('button')
          skip.type = 'button'
          skip.className = 'o-tour-skip'
          skip.textContent = t('tour.buttons.skipAll')
          skip.addEventListener('click', () => finish(true))
          popover.footer.appendChild(skip)
        }
        // keyboard users operate the popover right away
        requestAnimationFrame(() => popover.nextButton.focus({ preventScroll: true }))
      },
      onDestroyStarted: (_element, _step, hook) => {
        // our own destroy() calls (route change, unmount, a newer tour) do not count as "seen"
        if (hook.reason === 'api' || hook.reason === 'replaced') {
          closed = true
          instance = null
          hook.driver.destroy()
          return
        }
        finish(false)
      },
    })
    instance = created
    created.drive()
  }

  const fire = (force: boolean): void => {
    if (disposed || !canStart(force)) {
      return
    }
    started = true
    launch().catch(() => {
      // the tour is a hint: a failed lazy import must never break the page
      started = false
    })
  }

  const schedule = (force = false): void => {
    clearTimeout(timer)
    if (started || disposed || !canStart(force)) {
      return
    }
    void nextTick(() => {
      timer = setTimeout(() => fire(force), force ? 350 : START_DELAY_MS)
    })
  }

  watch([isReady, userId, () => serviceStarting.starting.value], () => schedule(), { immediate: true })

  // The page component may stay mounted while the route changes (another product): that is a new visit.
  watch(() => route.path, () => {
    stop()
    started = false
    schedule()
  })

  const self: MountedTour = {
    key,
    start: () => {
      stop()
      started = false
      schedule(true)
    },
  }
  mounted = self

  onBeforeUnmount(() => {
    disposed = true
    stop()
    if (mounted === self) {
      mounted = null
    }
  })
}

/** «Показать подсказки» (account menu): turns the tour on again and starts the tour of the current page, if it has one. */
export const useTourControl = () => {
  const session = useSession()
  const tourState = useTourState()
  const restart = (): void => {
    if (!session.me.value) {
      return
    }
    void tourState.save(restartState())
    mounted?.start()
  }
  return { restart }
}
