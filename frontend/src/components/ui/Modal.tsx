import type { ReactNode } from 'react'
import * as Dialog from '@radix-ui/react-dialog'
import { IconX } from '@tabler/icons-react'

export interface ModalProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  children: ReactNode
  footer?: ReactNode
}

export function Modal({ open, onOpenChange, title, description, children, footer }: ModalProps) {
  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-navy-950/45 transition-opacity duration-ui ease-out" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 w-[92vw] max-w-md -translate-x-1/2 -translate-y-1/2 rounded-card bg-white border border-rule shadow-overlay p-6 focus:outline-none">
          <div className="flex items-start justify-between gap-4 mb-4">
            <div>
              <Dialog.Title className="font-serif text-xl font-semibold text-navy-900">
                {title}
              </Dialog.Title>
              {description && (
                <Dialog.Description className="text-xs text-ink-600 mt-1">
                  {description}
                </Dialog.Description>
              )}
            </div>
            <Dialog.Close
              aria-label="Close dialog"
              className="rounded-control p-1 text-ink-600 hover:bg-paper hover:text-ink-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
            >
              <IconX size={18} stroke={1.5} />
            </Dialog.Close>
          </div>
          <div className="text-sm text-ink-900">{children}</div>
          {footer && <div className="mt-6 flex items-center justify-end gap-3">{footer}</div>}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  )
}
