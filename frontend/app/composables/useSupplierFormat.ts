/**
 * Texts of packs, units and price bases for the supplier cabinet (supplierCabinet.packKinds / units / per).
 * The pack label is built from the structured fields; `label` from the API is not parsed.
 */
import type { MeasureUnit, OfferPackSpec, PackKind } from '~/utils/api-types-catalog'
import { contentNumber, isPackValid, supplierPackTotal, type PriceBasis } from '~/utils/supplier-view'

export const useSupplierFormat = () => {
  const { t, locale } = useI18n()
  const number = (value: number) => new Intl.NumberFormat(locale.value === 'kk' ? 'kk-KZ' : 'ru-RU', { maximumFractionDigits: 3 }).format(value)
  const unitLabel = (unit: MeasureUnit) => t(`supplierCabinet.units.${unit}`)
  const kindLabel = (kind: PackKind) => t(`supplierCabinet.packKinds.${kind}`)
  const perLabel = (per: PriceBasis) => t(`supplierCabinet.per.${per}`)

  /** «Ящик 6 × 1 л», «Мешок 25 кг». */
  const packLabel = (pack: OfferPackSpec): string => {
    const content = `${number(contentNumber(pack))} ${unitLabel(pack.content.unit)}`
    return pack.innerCount > 1 ? `${kindLabel(pack.kind)} ${pack.innerCount} × ${content}` : `${kindLabel(pack.kind)} ${content}`
  }
  /** «Ящик 6 × 1 л = 6 л»; a single item has no equation. */
  const packEquation = (pack: OfferPackSpec): string => {
    if (!isPackValid(pack)) {
      return t('supplierCabinet.packInvalid')
    }
    const total = supplierPackTotal(pack)
    return pack.innerCount > 1 ? `${packLabel(pack)} = ${number(total.value)} ${unitLabel(total.unit)}` : packLabel(pack)
  }
  return { number, unitLabel, kindLabel, perLabel, packLabel, packEquation }
}
