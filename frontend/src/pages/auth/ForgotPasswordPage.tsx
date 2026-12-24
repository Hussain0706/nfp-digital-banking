import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { extractApiError } from '../../api/client'
import { forgotPassword, resetPassword } from '../../api/profileAndNotifications'
import { AuthSplitLayout } from '../../components/layout/AuthSplitLayout'
import { Button, Input, useToast } from '../../components/ui'

export function ForgotPasswordPage() {
  const navigate = useNavigate()
  const { pushToast } = useToast()

  const [step, setStep] = useState<1 | 2>(1)
  const [email, setEmail] = useState('')
  const [otp, setOtp] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [infoMessage, setInfoMessage] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function handleRequestOtp(e: FormEvent) {
    e.preventDefault()
    setError(null)
    if (!email.trim() || !email.includes('@')) {
      setError('Enter the email address registered with your account.')
      return
    }
    setSubmitting(true)
    try {
      const res = await forgotPassword(email.trim())
      setInfoMessage(res.message)
      setStep(2)
    } catch (err) {
      setError(extractApiError(err).message)
    } finally {
      setSubmitting(false)
    }
  }

  async function handleResetPassword(e: FormEvent) {
    e.preventDefault()
    setError(null)
    if (!/^\d{6}$/.test(otp.trim())) {
      setError('Enter the 6-digit verification code sent to your email.')
      return
    }
    if (newPassword.length < 12) {
      setError('New password must be at least 12 characters long.')
      return
    }
    if (newPassword !== confirmPassword) {
      setError('New password and confirmation do not match.')
      return
    }
    setSubmitting(true)
    try {
      const res = await resetPassword({
        email: email.trim(),
        otp: otp.trim(),
        newPassword,
      })
      pushToast({
        tone: 'success',
        title: 'Password updated',
        description: res.message,
      })
      navigate('/login')
    } catch (err) {
      setError(extractApiError(err).message)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <AuthSplitLayout
      title={step === 1 ? 'Reset your password' : 'Verify code & set password'}
      subtitle={
        step === 1
          ? 'Enter your registered email address to receive a single-use 6-digit verification code.'
          : 'Enter the 6-digit code from your email and choose a strong new password.'
      }
    >
      <div className="space-y-4">
        {infoMessage && (
          <div className="p-3 bg-blue-100 border border-blue-600/30 rounded-control text-xs text-navy-900">
            {infoMessage}
          </div>
        )}

        {error && (
          <div
            role="alert"
            className="p-3 bg-paper border border-status-danger rounded-control text-sm text-status-danger"
          >
            {error}
          </div>
        )}

        {step === 1 ? (
          <form onSubmit={(e) => void handleRequestOtp(e)} className="space-y-4" noValidate>
            <Input
              label="Registered email address"
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@example.com"
            />
            <Button type="submit" variant="primary" loading={submitting} className="w-full">
              Send reset verification code
            </Button>
          </form>
        ) : (
          <form onSubmit={(e) => void handleResetPassword(e)} className="space-y-4" noValidate>
            <Input
              label="Email address"
              type="email"
              value={email}
              disabled
            />
            <Input
              label="6-digit verification code"
              inputMode="numeric"
              maxLength={6}
              value={otp}
              onChange={(e) => setOtp(e.target.value)}
              placeholder="123456"
            />
            <Input
              label="New password"
              type="password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              placeholder="At least 12 characters"
            />
            <Input
              label="Confirm new password"
              type="password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              placeholder="Repeat new password"
            />
            <div className="flex items-center gap-3">
              <Button
                type="button"
                variant="secondary"
                disabled={submitting}
                onClick={() => {
                  setError(null)
                  setStep(1)
                }}
              >
                Back
              </Button>
              <Button type="submit" variant="primary" loading={submitting} className="flex-1">
                Update password
              </Button>
            </div>
          </form>
        )}

        <div className="pt-2 text-xs text-ink-600 flex items-center justify-between">
          <Link to="/login" className="text-blue-600 font-medium hover:underline">
            Return to sign in
          </Link>
          <Link to="/register" className="text-ink-400 hover:text-ink-600">
            Open an account
          </Link>
        </div>
      </div>
    </AuthSplitLayout>
  )
}
