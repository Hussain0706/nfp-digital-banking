import type { ReactNode } from 'react'

export type BadgeTone = 'neutral' | 'info' | 'success' | 'warning' | 'danger'

const toneClasses: Record<BadgeTone, string> = {
  neutral: 'bg-paper text-ink-600 border-rule',
  info: 'bg-blue-100 text-blue-600 border-blue-100',
  success: 'bg-emerald-50 text-status-success border-emerald-200',
  warning: 'bg-amber-50 text-status-warning border-amber-200',
  danger: 'bg-red-50 text-status-danger border-red-200',
}

export function Badge({ tone = 'neutral', children }: { tone?: BadgeTone; children: ReactNode }) {
  return (
    <span
      className={`inline-flex items-center px-2 py-0.5 rounded-control border text-label uppercase font-medium ${toneClasses[tone]}`}
    >
      {children}
    </span>
  )
}
