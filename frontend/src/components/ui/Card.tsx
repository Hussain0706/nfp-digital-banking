import type { HTMLAttributes, ReactNode } from 'react'

export function Card({ className = '', children, ...props }: HTMLAttributes<HTMLDivElement>) {
  return (
    <div
      className={`bg-white border border-rule rounded-card ${className}`}
      {...props}
    >
      {children}
    </div>
  )
}

export function CardHeader({ className = '', children }: { className?: string; children: ReactNode }) {
  return (
    <div className={`px-6 py-4 border-b border-rule flex items-center justify-between gap-4 ${className}`}>
      {children}
    </div>
  )
}

export function CardTitle({ className = '', children }: { className?: string; children: ReactNode }) {
  return (
    <h2 className={`font-serif text-xl font-semibold text-navy-900 ${className}`}>
      {children}
    </h2>
  )
}

export function CardContent({ className = '', children }: { className?: string; children: ReactNode }) {
  return <div className={`p-6 ${className}`}>{children}</div>
}
