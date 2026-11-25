/**
 * D-41: the browser/installed-app bar colour (<meta name="theme-color">) is the --surface token
 * of each theme, read from tokens.css itself so there is no second copy of the colours.
 */
export type SurfaceColors = { light: string, dark: string }

const DARK_BLOCK = '[data-theme="dark"]'

const surfaceIn = (css: string): string | null => css.match(/--surface:\s*([^;]+);/)?.[1]?.trim() ?? null

/** Returns null when tokens.css no longer has the expected light and dark blocks. */
export const surfaceColors = (tokensCss: string): SurfaceColors | null => {
  const split = tokensCss.indexOf(DARK_BLOCK)
  if (split < 0) {
    return null
  }
  const light = surfaceIn(tokensCss.slice(0, split))
  const dark = surfaceIn(tokensCss.slice(split))
  return light && dark ? { light, dark } : null
}

type ThemeColorMeta = { key: string, name: 'theme-color', content: string, media?: string }

/**
 * `system` (or a preference not known yet, e.g. during SSR) → one tag per system theme, matched by media;
 * an explicit choice → a single tag with that theme's colour.
 */
export const themeColorMeta = (colors: SurfaceColors, preference: string): ThemeColorMeta[] => {
  if (preference === 'light' || preference === 'dark') {
    return [{ key: 'theme-color', name: 'theme-color', content: colors[preference] }]
  }
  return [
    { key: 'theme-color-light', name: 'theme-color', media: '(prefers-color-scheme: light)', content: colors.light },
    { key: 'theme-color-dark', name: 'theme-color', media: '(prefers-color-scheme: dark)', content: colors.dark },
  ]
}
