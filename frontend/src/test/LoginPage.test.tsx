import { describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { ToastProvider } from '../components/ui'
import { LoginPage } from '../pages/auth/LoginPage'

const mockLogin = vi.fn()

vi.mock('../context/AuthContext', () => ({
  useAuth: () => ({
    login: mockLogin,
    user: null,
    isAuthenticated: false,
    isInitializing: false,
    logout: vi.fn(),
    hasRole: () => false,
  }),
}))

describe('LoginPage', () => {
  // Proves inline Zod validation blocks empty/malformed login submissions before calling the API.
  it('shows inline validation errors for invalid email and missing password', async () => {
    const user = userEvent.setup()
    render(
      <MemoryRouter>
        <ToastProvider>
          <LoginPage />
        </ToastProvider>
      </MemoryRouter>,
    )

    await user.type(screen.getByLabelText('Email address'), 'not-an-email')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByText('Enter a valid email address.')).toBeInTheDocument()
    expect(screen.getByText('Enter your password.')).toBeInTheDocument()
    expect(mockLogin).not.toHaveBeenCalled()
  })

  // Proves valid credentials invoke AuthContext.login with email and password.
  it('submits valid credentials', async () => {
    mockLogin.mockResolvedValueOnce({
      accessToken: 'jwt-token',
      tokenType: 'Bearer',
      expiresInSeconds: 900,
      user: {
        publicId: 'u1',
        emailMasked: 'aa***@example.com',
        firstName: 'Aarav',
        lastName: 'Sharma',
        roles: ['CUSTOMER'],
        lastLoginAt: null,
      },
    })
    const user = userEvent.setup()

    render(
      <MemoryRouter>
        <ToastProvider>
          <LoginPage />
        </ToastProvider>
      </MemoryRouter>,
    )

    await user.type(screen.getByLabelText('Email address'), 'aarav@example.com')
    await user.type(screen.getByLabelText('Password'), 'Meridian!2026Bank')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))

    await waitFor(() => {
      expect(mockLogin).toHaveBeenCalledWith('aarav@example.com', 'Meridian!2026Bank')
    })
  })
})
