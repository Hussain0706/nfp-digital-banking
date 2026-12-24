import { useId } from 'react'
import * as RadixSelect from '@radix-ui/react-select'
import { IconCheck, IconChevronDown } from '@tabler/icons-react'

export interface SelectOption {
  value: string
  label: string
}

export interface SelectProps {
  label: string
  value: string
  onValueChange: (value: string) => void
  options: SelectOption[]
  placeholder?: string
  error?: string
  disabled?: boolean
}

export function Select({
  label,
  value,
  onValueChange,
  options,
  placeholder = 'Select an option',
  error,
  disabled = false,
}: SelectProps) {
  const triggerId = useId()

  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={triggerId} className="text-xs font-medium text-ink-900">
        {label}
      </label>
      <RadixSelect.Root value={value} onValueChange={onValueChange} disabled={disabled}>
        <RadixSelect.Trigger
          id={triggerId}
          aria-invalid={Boolean(error)}
          className={[
            'h-10 w-full inline-flex items-center justify-between rounded-control bg-white px-3 text-sm text-ink-900',
            'border transition-colors duration-ui ease-out',
            'focus:outline-none focus:ring-2 focus:ring-blue-600 focus:border-blue-600',
            'disabled:bg-paper disabled:text-ink-400 disabled:cursor-not-allowed',
            error ? 'border-status-danger' : 'border-rule',
          ].join(' ')}
        >
          <RadixSelect.Value placeholder={placeholder} />
          <RadixSelect.Icon className="text-ink-600">
            <IconChevronDown size={16} stroke={1.5} />
          </RadixSelect.Icon>
        </RadixSelect.Trigger>
        <RadixSelect.Portal>
          <RadixSelect.Content
            position="popper"
            sideOffset={4}
            className="z-50 min-w-[var(--radix-select-trigger-width)] rounded-control bg-white border border-rule shadow-overlay py-1"
          >
            <RadixSelect.Viewport>
              {options.map((opt) => (
                <RadixSelect.Item
                  key={opt.value}
                  value={opt.value}
                  className="relative flex items-center justify-between px-3 py-2 text-sm text-ink-900 cursor-pointer select-none outline-none data-[highlighted]:bg-blue-100 data-[highlighted]:text-navy-900"
                >
                  <RadixSelect.ItemText>{opt.label}</RadixSelect.ItemText>
                  <RadixSelect.ItemIndicator className="text-blue-600">
                    <IconCheck size={16} stroke={1.75} />
                  </RadixSelect.ItemIndicator>
                </RadixSelect.Item>
              ))}
            </RadixSelect.Viewport>
          </RadixSelect.Content>
        </RadixSelect.Portal>
      </RadixSelect.Root>
      {error && <p className="text-xs text-status-danger">{error}</p>}
    </div>
  )
}
