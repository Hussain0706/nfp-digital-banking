import { formatINR } from '../../utils/formatters'

export type MoneyKind = 'neutral' | 'debit' | 'credit'

export interface MoneyTextProps {
  amount: string | number
  kind?: MoneyKind
  showTag?: boolean
  className?: string
}

export function MoneyText({ amount, kind = 'neutral', showTag = false, className = '' }: MoneyTextProps) {
  const formatted = formatINR(amount)
  const prefix = kind === 'debit' ? '-' : kind === 'credit' ? '+' : ''
  const toneClass =
    kind === 'debit'
      ? 'text-ink-900'
      : kind === 'credit'
        ? 'text-status-success'
        : 'text-ink-900'

  return (
    <span className={`tabular-nums font-medium ${toneClass} ${className}`}>
      {prefix}
      {formatted}
      {showTag && kind !== 'neutral' && (
        <span className="ml-1.5 text-label uppercase text-ink-600">
          {kind === 'debit' ? 'DR' : 'CR'}
        </span>
      )}
    </span>
  )
}
