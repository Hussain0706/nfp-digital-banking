import { createContext, useCallback, useContext, useState, type ReactNode } from 'react'
import * as RadixToast from '@radix-ui/react-toast'
import { IconX } from '@tabler/icons-react'

export type ToastTone = 'info' | 'success' | 'warning' | 'danger'

interface ToastItem {
  id: string
  title: string
  description?: string
  tone: ToastTone
}

interface ToastContextValue {
  pushToast: (toast: Omit<ToastItem, 'id'>) => void
}

const ToastContext = createContext<ToastContextValue | null>(null)

const toneBorder: Record<ToastTone, string> = {
  info: 'border-l-blue-600',
  success: 'border-l-status-success',
  warning: 'border-l-status-warning',
  danger: 'border-l-status-danger',
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])

  const pushToast = useCallback((toast: Omit<ToastItem, 'id'>) => {
    const id = crypto.randomUUID()
    setItems((prev) => [...prev, { ...toast, id }])
  }, [])

  const removeToast = useCallback((id: string) => {
    setItems((prev) => prev.filter((item) => item.id !== id))
  }, [])

  return (
    <ToastContext.Provider value={{ pushToast }}>
      <RadixToast.Provider swipeDirection="right" duration={5000}>
        {children}
        {items.map((item) => (
          <RadixToast.Root
            key={item.id}
            onOpenChange={(open) => {
              if (!open) removeToast(item.id)
            }}
            className={`bg-white border border-rule border-l-4 ${toneBorder[item.tone]} rounded-card shadow-overlay p-4 flex items-start justify-between gap-3`}
          >
            <div>
              <RadixToast.Title className="text-sm font-medium text-ink-900">
                {item.title}
              </RadixToast.Title>
              {item.description && (
                <RadixToast.Description className="text-xs text-ink-600 mt-1">
                  {item.description}
                </RadixToast.Description>
              )}
            </div>
            <RadixToast.Close
              aria-label="Dismiss notification"
              className="text-ink-400 hover:text-ink-900 p-0.5 rounded-control focus:outline-none focus:ring-2 focus:ring-blue-600"
            >
              <IconX size={16} stroke={1.5} />
            </RadixToast.Close>
          </RadixToast.Root>
        ))}
        <RadixToast.Viewport
          aria-live="polite"
          className="fixed bottom-4 right-4 z-50 flex flex-col gap-2 w-[360px] max-w-[92vw] outline-none"
        />
      </RadixToast.Provider>
    </ToastContext.Provider>
  )
}

export function useToast() {
  const ctx = useContext(ToastContext)
  if (!ctx) {
    throw new Error('useToast must be used within ToastProvider')
  }
  return ctx
}
