import { forwardRef, useId, type InputHTMLAttributes } from 'react'

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string
  error?: string
  hint?: string
}

export const Input = forwardRef<HTMLInputElement, InputProps>(
  ({ label, error, hint, id, className = '', ...props }, ref) => {
    const generatedId = useId()
    const inputId = id ?? generatedId
    const errorId = `${inputId}-error`
    const hintId = `${inputId}-hint`

    return (
      <div className="flex flex-col gap-1.5">
        <label htmlFor={inputId} className="text-xs font-medium text-ink-900">
          {label}
        </label>
        <input
          ref={ref}
          id={inputId}
          aria-invalid={Boolean(error)}
          aria-describedby={error ? errorId : hint ? hintId : undefined}
          className={[
            'h-10 w-full rounded-control bg-white px-3 text-sm text-ink-900',
            'placeholder:text-ink-400 border transition-colors duration-ui ease-out',
            'focus:outline-none focus:ring-2 focus:ring-blue-600 focus:border-blue-600',
            'disabled:bg-paper disabled:text-ink-400 disabled:cursor-not-allowed',
            error ? 'border-status-danger' : 'border-rule',
            className,
          ].join(' ')}
          {...props}
        />
        {error ? (
          <p id={errorId} className="text-xs text-status-danger">
            {error}
          </p>
        ) : hint ? (
          <p id={hintId} className="text-xs text-ink-600">
            {hint}
          </p>
        ) : null}
      </div>
    )
  },
)

Input.displayName = 'Input'
