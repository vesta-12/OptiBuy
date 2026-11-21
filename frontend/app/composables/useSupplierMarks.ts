/**
 * «Мои поставщики» and hidden suppliers of the active cafe organization (D-35, docs/api/05-relationships.md):
 * one shared state, loaded once per organization, so the supplier list, the supplier page, the catalog and the
 * product page agree. A change is shown at once and rolled back with a toast if the server refuses
 * (`~/utils/supplier-marks`). Without the right (a supplier account, no PURCHASES_*) the marks are unknown.
 */
import type { SupplierMark, SupplierMarks } from '~/utils/api-types-relationships'
import type { Cell } from '~/utils/cart-store'
import { createSupplierMarksApi, createSupplierMarksStore, markOf } from '~/utils/supplier-marks'

const cell = <T>(source: Ref<T>): Cell<T> => ({
  get: () => source.value,
  set: (value) => {
    source.value = value
  },
})

export const useSupplierMarks = () => {
  const request = useApi()
  const session = useSession()
  const { t } = useI18n()
  const { handle } = useErrorHandling()

  const marks = useState<SupplierMarks | null>('optibuy:supplier-marks', () => null)
  const loadedFor = useState<string | null>('optibuy:supplier-marks-for', () => null)
  const failed = useState<boolean>('optibuy:supplier-marks-failed', () => false)
  const busy = useState<string[]>('optibuy:supplier-marks-busy', () => [])

  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))
  const canEdit = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_EDIT'))

  const api = createSupplierMarksApi(request, () => organizationId.value ?? '')
  const store = createSupplierMarksStore({
    api,
    marks: cell(marks),
    onError: (error) => {
      failed.value = true
      handle(error, { title: t('supplierMarks.saveFailed'), messages: { NOT_FOUND: t('supplierMarks.notFound') } })
    },
  })

  /** Loads the marks of the active organization once; another organization drops the old ones. */
  const load = async (): Promise<void> => {
    const id = organizationId.value
    if (!canRead.value || !id) {
      marks.value = null
      loadedFor.value = null
      return
    }
    if (loadedFor.value === id && marks.value) {
      return
    }
    if (loadedFor.value !== id) {
      marks.value = null
    }
    failed.value = false
    loadedFor.value = id
    await store.load()
    if (!marks.value) {
      loadedFor.value = null
    }
  }

  const run = async (supplierId: string, job: () => Promise<boolean>): Promise<boolean> => {
    busy.value = [...busy.value, supplierId]
    try {
      return await job()
    }
    finally {
      busy.value = busy.value.filter(id => id !== supplierId)
    }
  }

  const mark = (supplierId: string, value: SupplierMark): Promise<boolean> => run(supplierId, () => store.mark(supplierId, value))
  const clear = (supplierId: string): Promise<boolean> => run(supplierId, () => store.clear(supplierId))

  /** `serverMine` is the `mine` flag of a list row: it is the answer until the marks are loaded. */
  const markFor = (supplierId: string, serverMine = false): SupplierMark | null =>
    marks.value ? markOf(marks.value, supplierId) : serverMine ? 'MINE' : null

  const isBusy = (supplierId: string): boolean => busy.value.includes(supplierId)
  /** `true` once the marks are known and there is not a single «мой поставщик». */
  const hasNoMine = computed(() => marks.value !== null && marks.value.mine.length === 0)

  onMounted(() => {
    void load()
  })
  watch(organizationId, () => {
    void load()
  })

  return { marks, failed, canRead, canEdit, hasNoMine, load, mark, clear, markFor, isBusy }
}
