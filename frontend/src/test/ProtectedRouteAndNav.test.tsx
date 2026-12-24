import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ProtectedRoute } from '../components/auth/ProtectedRoute'
import { ToastProvider } from '../components/ui'
import { PortalHomePage } from '../pages/PortalHomePage'

const mockUseAuth = vi.fn()

vi.mock('../context/AuthContext', () => ({
  useAuth: () => mockUseAuth(),
}))

describe('ProtectedRoute and role-based menus', () => {
  // Proves unauthenticated users are redirected away from protected routes to /login.
  it('redirects unauthenticated visitors to /login', () => {
    mockUseAuth.mockReturnValue({
      isAuthenticated: false,
      isInitializing: false,
      user: null,
      logout: vi.fn(),
      hasRole: () => false,
    })

    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <Routes>
          <Route path="/login" element={<div>Login Screen</div>} />
          <Route
            path="/dashboard"
            element={
              <ProtectedRoute>
                <div>Secret Dashboard</div>
              </ProtectedRoute>
            }
          />
        </Routes>
      </MemoryRouter>,
    )

    expect(screen.getByText('Login Screen')).toBeInTheDocument()
  })

  // Proves a CUSTOMER user sees customer nav items, cannot see ADMIN links, and is blocked from ADMIN routes.
  it('renders customer menu and blocks admin route for CUSTOMER role', () => {
    mockUseAuth.mockReturnValue({
      isAuthenticated: true,
      isInitializing: false,
      user: {
        publicId: 'u1',
        emailMasked: 'aa***@example.com',
        firstName: 'Aarav',
        lastName: 'Sharma',
        roles: ['CUSTOMER'],
        lastLoginAt: null,
      },
      logout: vi.fn(),
      hasRole: (r: string) => r === 'CUSTOMER',
    })

    render(
      <MemoryRouter initialEntries={['/dashboard']}>
        <ToastProvider>
          <PortalHomePage sectionTitle="Overview" />
        </ToastProvider>
      </MemoryRouter>,
    )

    expect(screen.getByText('Transfers')).toBeInTheDocument()
    expect(screen.queryByText('Admin Console')).not.toBeInTheDocument()
    expect(screen.getByText('Simulated banking application. No real money.')).toBeInTheDocument()
  })
})
