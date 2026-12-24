import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import {
  registerCustomer,
  resendEmailOtp,
  setTransactionPin,
  verifyEmailOtp,
} from '../../api/auth'
import { extractApiError } from '../../api/client'
import { AuthSplitLayout } from '../../components/layout/AuthSplitLayout'
import { Button, Input, useToast } from '../../components/ui'
import { useAuth } from '../../context/AuthContext'

const detailsSchema = z
  .object({
    firstName: z.string().trim().min(1, 'First name is required.').max(100),
    lastName: z.string().trim().min(1, 'Last name is required.').max(100),
    email: z.string().trim().email('Enter a valid email address.'),
    phone: z
      .string()
      .trim()
      .regex(/^(\+91)?[6-9]\d{9}$/, 'Enter a valid 10-digit Indian mobile number.'),
    password: z
      .string()
      .min(12, 'Password must be at least 12 characters.')
      .regex(/[A-Z]/, 'Include at least one uppercase letter.')
      .regex(/[a-z]/, 'Include at least one lowercase letter.')
      .regex(/\d/, 'Include at least one digit.')
      .regex(/[^A-Za-z0-9]/, 'Include at least one special character.'),
    confirmPassword: z.string().min(1, 'Confirm your password.'),
  })
  .refine((v) => v.password === v.confirmPassword, {
    path: ['confirmPassword'],
    message: 'Passwords do not match.',
  })

const otpSchema = z.object({
  otp: z.string().trim().regex(/^\d{6}$/, 'Enter the 6-digit verification code.'),
})

const pinSchema = z
  .object({
    pin: z.string().trim().regex(/^(\d{4}|\d{6})$/, 'Transaction PIN must be 4 or 6 digits.'),
    confirmPin: z.string().trim(),
  })
  .refine((v) => v.pin === v.confirmPin, {
    path: ['confirmPin'],
    message: 'Transaction PINs do not match.',
  })

type DetailsForm = z.infer<typeof detailsSchema>
type OtpForm = z.infer<typeof otpSchema>
type PinForm = z.infer<typeof pinSchema>

const STEPS = ['Personal details', 'Email verification', 'Transaction PIN'] as const

export function RegisterPage() {
  const { login } = useAuth()
  const { pushToast } = useToast()
  const navigate = useNavigate()

  const [step, setStep] = useState<1 | 2 | 3>(1)
  const [registeredEmail, setRegisteredEmail] = useState('')
  const [registeredPassword, setRegisteredPassword] = useState('')
  const [serverError, setServerError] = useState<string | null>(null)
  const [cooldown, setCooldown] = useState(0)

  useEffect(() => {
    if (cooldown <= 0) return
    const timer = window.setTimeout(() => setCooldown((c) => c - 1), 1000)
    return () => window.clearTimeout(timer)
  }, [cooldown])

  const detailsForm = useForm<DetailsForm>({ resolver: zodResolver(detailsSchema) })
  const otpForm = useForm<OtpForm>({ resolver: zodResolver(otpSchema) })
  const pinForm = useForm<PinForm>({ resolver: zodResolver(pinSchema) })

  async function handleDetailsSubmit(values: DetailsForm) {
    setServerError(null)
    try {
      await registerCustomer({
        firstName: values.firstName,
        lastName: values.lastName,
        email: values.email,
        phone: values.phone,
        password: values.password,
      })
      setRegisteredEmail(values.email)
      setRegisteredPassword(values.password)
      setCooldown(60)
      setStep(2)
      pushToast({
        tone: 'info',
        title: 'Verification code sent',
        description: 'Check your email inbox (Mailpit in local dev) for the 6-digit code.',
      })
    } catch (err) {
      setServerError(extractApiError(err).message)
    }
  }

  async function handleOtpSubmit(values: OtpForm) {
    setServerError(null)
    try {
      await verifyEmailOtp({ email: registeredEmail, otp: values.otp })
      await login(registeredEmail, registeredPassword)
      setStep(3)
      pushToast({
        tone: 'success',
        title: 'Email verified',
        description: 'Set a transaction PIN to protect future transfers.',
      })
    } catch (err) {
      setServerError(extractApiError(err).message)
    }
  }

  async function handleResendOtp() {
    setServerError(null)
    try {
      await resendEmailOtp({ email: registeredEmail })
      setCooldown(60)
      pushToast({ tone: 'info', title: 'New verification code sent' })
    } catch (err) {
      setServerError(extractApiError(err).message)
    }
  }

  async function handlePinSubmit(values: PinForm) {
    setServerError(null)
    try {
      await setTransactionPin({ pin: values.pin })
      pushToast({
        tone: 'success',
        title: 'Registration complete',
        description: 'Your NFP profile is ready.',
      })
      navigate('/dashboard', { replace: true })
    } catch (err) {
      setServerError(extractApiError(err).message)
    }
  }

  return (
    <AuthSplitLayout
      title="Open a personal profile"
      subtitle="Complete the three steps below to verify your identity and configure your transaction PIN."
    >
      {/* 3-step progress indicator */}
      <ol aria-label="Registration steps" className="grid grid-cols-3 gap-2 mb-6">
        {STEPS.map((label, idx) => {
          const stepNum = (idx + 1) as 1 | 2 | 3
          const isCurrent = step === stepNum
          const isDone = step > stepNum
          return (
            <li
              key={label}
              className={`border-t-2 pt-2 text-xs ${
                isCurrent
                  ? 'border-blue-600 text-navy-900 font-medium'
                  : isDone
                    ? 'border-status-success text-status-success font-medium'
                    : 'border-rule text-ink-400'
              }`}
            >
              <span className="block text-label uppercase">Step {stepNum}</span>
              <span className="truncate block">{label}</span>
            </li>
          )
        })}
      </ol>

      {serverError && (
        <div
          role="alert"
          className="mb-4 rounded-control border border-status-danger/40 bg-red-50 px-3 py-2.5 text-xs text-status-danger"
        >
          {serverError}
        </div>
      )}

      {step === 1 && (
        <form onSubmit={detailsForm.handleSubmit(handleDetailsSubmit)} className="space-y-4" noValidate>
          <div className="grid grid-cols-2 gap-3">
            <Input
              label="First name"
              placeholder="Aarav"
              error={detailsForm.formState.errors.firstName?.message}
              {...detailsForm.register('firstName')}
            />
            <Input
              label="Last name"
              placeholder="Sharma"
              error={detailsForm.formState.errors.lastName?.message}
              {...detailsForm.register('lastName')}
            />
          </div>
          <Input
            label="Email address"
            type="email"
            placeholder="aarav.sharma@example.com"
            error={detailsForm.formState.errors.email?.message}
            {...detailsForm.register('email')}
          />
          <Input
            label="Mobile number"
            placeholder="+919876543210"
            error={detailsForm.formState.errors.phone?.message}
            {...detailsForm.register('phone')}
          />
          <Input
            label="Password"
            type="password"
            hint="Minimum 12 characters with uppercase, lowercase, digit, and symbol."
            error={detailsForm.formState.errors.password?.message}
            {...detailsForm.register('password')}
          />
          <Input
            label="Confirm password"
            type="password"
            error={detailsForm.formState.errors.confirmPassword?.message}
            {...detailsForm.register('confirmPassword')}
          />
          <Button
            type="submit"
            variant="primary"
            loading={detailsForm.formState.isSubmitting}
            className="w-full"
          >
            Continue to email verification
          </Button>
          <p className="text-xs text-ink-600 text-center pt-1">
            Already registered?{' '}
            <Link to="/login" className="text-blue-600 font-medium hover:underline">
              Sign in
            </Link>
          </p>
        </form>
      )}

      {step === 2 && (
        <form onSubmit={otpForm.handleSubmit(handleOtpSubmit)} className="space-y-4" noValidate>
          <p className="text-xs text-ink-600">
            Enter the 6-digit code sent to <span className="font-medium text-ink-900">{registeredEmail}</span>.
          </p>
          <div className="rounded-control border border-blue-200 bg-blue-50 px-3 py-2 text-xs text-navy-900">
            Local dev mode: OTP emails are routed to the Mailpit sandbox inbox at{' '}
            <a
              href="http://localhost:8025"
              target="_blank"
              rel="noreferrer"
              className="font-medium text-blue-600 underline"
            >
              http://localhost:8025
            </a>{' '}
            instead of external Gmail/SMTP.
          </div>
          <Input
            label="6-digit verification code"
            inputMode="numeric"
            maxLength={6}
            placeholder="482910"
            error={otpForm.formState.errors.otp?.message}
            {...otpForm.register('otp')}
          />
          <Button
            type="submit"
            variant="primary"
            loading={otpForm.formState.isSubmitting}
            className="w-full"
          >
            Verify email
          </Button>
          <div className="flex items-center justify-between pt-1">
            <Button
              type="button"
              variant="ghost"
              size="sm"
              disabled={cooldown > 0}
              onClick={() => void handleResendOtp()}
            >
              {cooldown > 0 ? `Resend code in ${cooldown}s` : 'Resend code'}
            </Button>
            <Button type="button" variant="ghost" size="sm" onClick={() => setStep(1)}>
              Edit email
            </Button>
          </div>
        </form>
      )}

      {step === 3 && (
        <form onSubmit={pinForm.handleSubmit(handlePinSubmit)} className="space-y-4" noValidate>
          <p className="text-xs text-ink-600">
            Choose a 4- or 6-digit transaction PIN. This PIN is separate from your sign-in password
            and is required for transfers.
          </p>
          <Input
            label="Transaction PIN"
            type="password"
            inputMode="numeric"
            maxLength={6}
            placeholder="4 or 6 digits"
            error={pinForm.formState.errors.pin?.message}
            {...pinForm.register('pin')}
          />
          <Input
            label="Confirm transaction PIN"
            type="password"
            inputMode="numeric"
            maxLength={6}
            error={pinForm.formState.errors.confirmPin?.message}
            {...pinForm.register('confirmPin')}
          />
          <Button
            type="submit"
            variant="primary"
            loading={pinForm.formState.isSubmitting}
            className="w-full"
          >
            Save PIN and enter portal
          </Button>
        </form>
      )}
    </AuthSplitLayout>
  )
}
