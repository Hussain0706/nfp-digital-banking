import type { ReactNode } from 'react'
import { IconInbox } from '@tabler/icons-react'
import { Skeleton } from './Skeleton'

export interface DataColumn<T> {
  key: string
  header: string
  align?: 'left' | 'right'
  render: (row: T) => ReactNode
}

export interface DataTableProps<T> {
  columns: DataColumn<T>[]
  rows: T[]
  getRowKey: (row: T) => string
  loading?: boolean
  emptyMessage?: string
  emptyAction?: ReactNode
  onRowClick?: (row: T) => void
  selectedKey?: string
}

export function DataTable<T>({
  columns,
  rows,
  getRowKey,
  loading = false,
  emptyMessage = 'No records match the current selection.',
  emptyAction,
  onRowClick,
  selectedKey,
}: DataTableProps<T>) {
  if (loading) {
    return (
      <div className="bg-white border border-rule rounded-card p-6 space-y-3">
        <Skeleton className="h-4 w-full" />
        <Skeleton className="h-4 w-full" />
        <Skeleton className="h-4 w-5/6" />
        <Skeleton className="h-4 w-4/6" />
      </div>
    )
  }

  if (rows.length === 0) {
    return (
      <div className="bg-white border border-rule rounded-card px-6 py-12 text-center">
        <div className="inline-flex items-center justify-center w-9 h-9 rounded-control border border-rule text-ink-600 mb-3">
          <IconInbox size={18} stroke={1.5} aria-hidden="true" />
        </div>
        <p className="text-sm text-ink-600">{emptyMessage}</p>
        {emptyAction && <div className="mt-4">{emptyAction}</div>}
      </div>
    )
  }

  return (
    <>
      {/* Desktop & tablet dense statement table */}
      <div className="hidden md:block bg-white border border-rule rounded-card overflow-x-auto">
        <table className="w-full border-collapse text-left">
          <thead>
            <tr className="border-b border-rule bg-paper">
              {columns.map((col) => (
                <th
                  key={col.key}
                  className={`px-4 py-3 text-label uppercase font-medium text-ink-600 ${
                    col.align === 'right' ? 'text-right' : 'text-left'
                  }`}
                >
                  {col.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-rule">
            {rows.map((row) => {
              const key = getRowKey(row)
              const isSelected = selectedKey === key
              return (
                <tr
                  key={key}
                  onClick={onRowClick ? () => onRowClick(row) : undefined}
                  className={[
                    'transition-colors duration-ui ease-out',
                    onRowClick ? 'cursor-pointer hover:bg-blue-100/50' : '',
                    isSelected ? 'bg-blue-100' : 'bg-white',
                  ].join(' ')}
                >
                  {columns.map((col) => (
                    <td
                      key={col.key}
                      className={`px-4 py-3 text-sm text-ink-900 ${
                        col.align === 'right' ? 'text-right' : 'text-left'
                      }`}
                    >
                      {col.render(row)}
                    </td>
                  ))}
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>

      {/* Mobile stacked row layout (< 768px) */}
      <div className="md:hidden space-y-3">
        {rows.map((row) => {
          const key = getRowKey(row)
          return (
            <div
              key={key}
              onClick={onRowClick ? () => onRowClick(row) : undefined}
              className="bg-white border border-rule rounded-card p-4 space-y-2"
            >
              {columns.map((col) => (
                <div key={col.key} className="flex items-center justify-between gap-4 text-sm">
                  <span className="text-label uppercase text-ink-600">{col.header}</span>
                  <span className="text-ink-900 text-right">{col.render(row)}</span>
                </div>
              ))}
            </div>
          )
        })}
      </div>
    </>
  )
}
