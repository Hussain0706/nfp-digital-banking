import { IconEye } from '@tabler/icons-react'
import { maskAccountNumber } from '../../utils/formatters'

export interface MaskedAccountProps {
  accountNumber?: string | null
  revealedNumber?: string | null
  onRevealClick?: () => void
}

export function MaskedAccount({ accountNumber, revealedNumber, onRevealClick }: MaskedAccountProps) {
  const display = revealedNumber ?? maskAccountNumber(accountNumber)

  return (
    <span className="inline-flex items-center gap-2 font-mono text-sm text-ink-900">
      <span>{display}</span>
      {onRevealClick && !revealedNumber && (
        <button
          type="button"
          onClick={onRevealClick}
          className="inline-flex items-center gap-1 text-xs font-sans font-medium text-blue-600 hover:underline focus:outline-none focus:ring-2 focus:ring-blue-600 rounded-control px-1"
        >
          <IconEye size={14} stroke={1.5} aria-hidden="true" />
          Show
        </button>
      )}
    </span>
  )
}
