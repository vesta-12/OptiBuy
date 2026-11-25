/**
 * D-41: <meta name="theme-color"> for the browser bar and the installed app window, from the --surface tokens.
 * Browser only: the server does not know the user's choice (color-mode keeps it in localStorage), and tags
 * rendered on the server are not replaced by unhead in the browser — the browser would keep the first match.
 * The installed app's launch colour comes from theme_color in the manifest.
 */
import tokensCss from '~/assets/css/tokens.css?raw'
import { surfaceColors, themeColorMeta } from '~/utils/theme-color'

export default defineNuxtPlugin(() => {
  const colors = surfaceColors(tokensCss)
  if (!colors) {
    return
  }
  const colorMode = useColorMode()
  useHead({
    meta: computed(() => themeColorMeta(colors, colorMode.preference)),
  })
})
