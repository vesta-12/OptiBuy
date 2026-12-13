/** The admin panel does not exist for anyone but staff (as on the server): the page answers 404. */
export const useOperatorGuard = (): void => {
  const { me } = useSession()
  if (me.value?.staffRole !== 'OPERATOR') {
    throw createError({ statusCode: 404, statusMessage: 'Not found', fatal: true })
  }
}
