import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { ProtectedRoute } from '../components/auth/ProtectedRoute'
import { amountToIndianWords } from '../utils/indianWords'

let mockRoles: ('CUSTOMER' | 'EMPLOYEE' | 'ADMIN')[] = ['CUSTOMER']

vi.mock('../context/AuthContext', () => ({
  useAuth: () => ({
    user: {
      publicId: 'u-1',
      firstName: 'Aarav',
      lastName: 'Nair',
      emailMasked: 'a***@meridianbank.test',
      roles: mockRoles,
      lastLoginAt: null,
    },
    isAuthenticated: true,
    isLoading: false,
    hasRole: (role: 'CUSTOMER' | 'EMPLOYEE' | 'ADMIN') => mockRoles.includes(role),
    logout: vi.fn(),
  }),
}))

function renderAt(path: string) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={qc}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route
            path="/cards"
            element={
              <ProtectedRoute allowedRoles={['CUSTOMER']}>
                <div>Cards Screen</div>
              </ProtectedRoute>
            }
          />
          <Route
            path="/admin/audit-logs"
            element={
              <ProtectedRoute allowedRoles={['ADMIN']}>
                <div>Audit Logs Screen</div>
              </ProtectedRoute>
            }
          />
          <Route path="/dashboard" element={<div>Fallback Dashboard</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('Phase 2 & Admin Protected Routes + Indian Words', () => {
  it('formats rupees and paise into formal Indian wording', () => {
    expect(amountToIndianWords('125000.50')).toBe('Rupees one lakh twenty five thousand and fifty paise only')
  })

  it('allows CUSTOMER on /cards and blocks CUSTOMER on /admin/audit-logs', () => {
    mockRoles = ['CUSTOMER']
    renderAt('/cards')
    expect(screen.getByText('Cards Screen')).toBeInTheDocument()

    renderAt('/admin/audit-logs')
    expect(screen.getByText(/you do not have permission to view this section/i)).toBeInTheDocument()
  })

  it('allows ADMIN on /admin/audit-logs', () => {
    mockRoles = ['ADMIN']
    renderAt('/admin/audit-logs')
    expect(screen.getByText('Audit Logs Screen')).toBeInTheDocument()
  })
})
