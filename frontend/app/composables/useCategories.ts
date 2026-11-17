/**
 * Reference categories (`GET /api/reference/categories`, docs/api/02-reference.md): loaded once and
 * kept in shared state — the reference changes rarely and the browser revalidates it by ETag.
 * Gives the tree and the filterable attribute definitions of a category.
 */
import type { Category } from '~/utils/api-types-catalog'
import { categoryTree } from '~/utils/catalog-api'
import { toApiError, type ApiError } from '~/utils/api-client'

export const useCategories = () => {
  const api = useApi()
  const categories = useState<Category[]>('optibuy:categories', () => [])
  const loaded = useState<boolean>('optibuy:categories-loaded', () => false)
  const pending = ref(false)
  const error = shallowRef<ApiError | null>(null)

  const load = async (): Promise<void> => {
    if (loaded.value || pending.value) {
      return
    }
    pending.value = true
    error.value = null
    try {
      categories.value = await api<Category[]>('/api/reference/categories')
      loaded.value = true
    }
    catch (raised) {
      error.value = toApiError(raised)
    }
    finally {
      pending.value = false
    }
  }

  onMounted(() => {
    void load()
  })

  const tree = computed(() => categoryTree(categories.value))
  const byId = (id: string | null | undefined): Category | null =>
    (id ? categories.value.find(category => category.id === id) ?? null : null)

  return { categories, tree, byId, pending, error, load, loaded }
}
