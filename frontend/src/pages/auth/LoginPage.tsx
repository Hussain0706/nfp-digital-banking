import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { extractApiError } from '../../api/client'
import { AuthSplitLayout } from '../../components/layout/AuthSplitLayout'
import { Button, Input, useToast } from '../../components/ui'
import { useAuth } from '../../context/AuthContext'

const loginSchema = z.object({
  email: z.string().trim().email('Enter a valid email address.'),
  password: z.string().min(1, 'Enter your password.'),
})

type LoginFormValues = z.infer<typeof loginSchema>

export function LoginPage() {
  const { login } = useAuth()
  const { pushToast } = useToast()
  const navigate = useNavigate()
  const location = useLocation()
  const [serverError, setServerError] = useState<string | null>(null)

  const from = (location.state as { from?: string } | null)?.from || '/dashboard'

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginFormValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { email: '', password: '' },
  })

  async function onSubmit(values: LoginFormValues) {
    setServerError(null)
    try {
      const result = await login(values.email, values.password)
      pushToast({
        tone: 'success',
        title: `Welcome, ${result.user.firstName}`,
        description: 'Session established.',
      })
      navigate(from, { replace: true })
    } catch (err) {
      const apiErr = extractApiError(err)
      setServerError(apiErr.message)
    }
  }

  return (
    <AuthSplitLayout
      title="Sign in to your account"
      subtitle="Enter your registered email address and password to access NFP."
    >
      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
        {serverError && (
          <div
            role="alert"
            className="rounded-control border border-status-danger/40 bg-red-50 px-3 py-2.5 text-xs text-status-danger"
          >
            {serverError}
          </div>
        )}

        <Input
          label="Email address"
          type="email"
          autoComplete="email"
          placeholder="aarav.sharma@example.com"
          error={errors.email?.message}
          {...register('email')}
        />

        <Input
          label="Password"
          type="password"
          autoComplete="current-password"
          placeholder="Enter your password"
          error={errors.password?.message}
          {...register('password')}
        />

        <div className="flex justify-end">
          <Link to="/forgot-password" className="text-xs text-blue-600 hover:underline">
            Forgot password?
          </Link>
        </div>

        <Button type="submit" variant="primary" loading={isSubmitting} className="w-full">
          Sign in
        </Button>

        <div className="pt-2 flex items-center justify-between text-xs text-ink-600">
          <span>
            New customer?{' '}
            <Link to="/register" className="text-blue-600 font-medium hover:underline">
              Open an account
            </Link>
          </span>
          <Link to="/dev/styleguide" className="text-ink-400 hover:text-ink-600">
            Styleguide
          </Link>
        </div>
      </form>
    </AuthSplitLayout>
  )
}
