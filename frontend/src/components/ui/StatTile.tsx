import type { ReactNode } from 'react'
import { Card } from './Card'
import { Skeleton } from './Skeleton'

export interface StatTileProps {
  label: string
  value: ReactNode
  note?: string
  loading?: boolean
}

export function StatTile({ label, value, note, loading = false }: StatTileProps) {
  return (
    <Card className="p-5">
      <p className="text-label uppercase text-ink-600 font-medium">{label}</p>
      {loading ? (
        <div className="mt-2 space-y-2">
          <Skeleton className="h-7 w-32" />
          <Skeleton className="h-3 w-24" />
        </div>
      ) : (
        <>
          <div className="mt-2 font-serif text-2xl font-semibold text-navy-900 tabular-nums">
            {value}
          </div>
          {note && <p className="mt-1 text-xs text-ink-600">{note}</p>}
        </>
      )}
    </Card>
  )
}
