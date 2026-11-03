/**
 * Preview of non-happy states on mockup pages: add `?state=empty|loading|error` to any page URL.
 * Every screen must show loading, empty, error and unknown data clearly (FUNCTIONAL_SPEC F-X-07);
 * this switch lets reviewers see them without a backend. Real pages derive the state from requests.
 */
export type DemoViewState = 'ready' | 'empty' | 'loading' | 'error'

const STATES: DemoViewState[] = ['ready', 'empty', 'loading', 'error']

export const useDemoViewState = () => {
  const route = useRoute()
  return computed<DemoViewState>(() => {
    const value = route.query.state
    return typeof value === 'string' && STATES.includes(value as DemoViewState) ? (value as DemoViewState) : 'ready'
  })
}
