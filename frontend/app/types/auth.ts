/** GET /api/auth/providers (docs/api/01-identity.md). Flags describe availability, not identity. */
export type AuthProviders = {
  password: boolean
  google: boolean
  apple: boolean
  telegram: { enabled: boolean, botUsername: string | null }
  phone: { sms: boolean, whatsapp: boolean }
}
export type SignInMethodId = 'sms' | 'telegram' | 'whatsapp' | 'email' | 'google' | 'apple'
export type PhoneChannel = 'SMS' | 'WHATSAPP'
