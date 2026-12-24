import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { ProtectedRoute } from './components/auth/ProtectedRoute'
import { ToastProvider } from './components/ui'
import { AuthProvider, useAuth } from './context/AuthContext'
import { PortalHomePage } from './pages/PortalHomePage'
import { AccountsAndKycPage } from './pages/accounts/AccountsAndKycPage'
import { AdminDashboardPage } from './pages/admin/AdminDashboardPage'
import { AdminUsersAndAuditPage } from './pages/admin/AdminUsersAndAuditPage'
import { LoginPage } from './pages/auth/LoginPage'
import { ForgotPasswordPage } from './pages/auth/ForgotPasswordPage'
import { RegisterPage } from './pages/auth/RegisterPage'
import { BeneficiariesPage } from './pages/beneficiaries/BeneficiariesPage'
import { CustomerDashboardPage } from './pages/dashboard/CustomerDashboardPage'
import { FixedDepositsPage } from './pages/deposits/FixedDepositsPage'
import { CardsPage } from './pages/cards/CardsPage'
import { SavingsGoalsPage } from './pages/goals/SavingsGoalsPage'
import { SpendingAnalyticsPage } from './pages/analytics/SpendingAnalyticsPage'
import { StyleguidePage } from './pages/dev/StyleguidePage'
import { EmployeeCustomersPage } from './pages/employee/EmployeeCustomersPage'
import { EmployeeKycPage } from './pages/employee/EmployeeKycPage'
import { EmployeeTicketsPage } from './pages/employee/EmployeeTicketsPage'
import { ProfileAndSecurityPage } from './pages/profile/ProfileAndSecurityPage'
import { StatementsPage } from './pages/statements/StatementsPage'
import { CustomerSupportPage } from './pages/support/CustomerSupportPage'
import { TransactionsPage } from './pages/transactions/TransactionsPage'
import { ScheduledTransfersPage } from './pages/transfers/ScheduledTransfersPage'
import { TransfersPage } from './pages/transfers/TransfersPage'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

function DashboardRouter() {
  const { hasRole } = useAuth()
  if (hasRole('ADMIN')) {
    return <AdminDashboardPage />
  }
  if (hasRole('CUSTOMER')) {
    return <CustomerDashboardPage />
  }
  return <PortalHomePage sectionTitle="Overview" />
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <AuthProvider>
          <BrowserRouter>
            <Routes>
              <Route path="/login" element={<LoginPage />} />
              <Route path="/forgot-password" element={<ForgotPasswordPage />} />
              <Route path="/register" element={<RegisterPage />} />
              <Route path="/dev/styleguide" element={<StyleguidePage />} />

              <Route
                path="/dashboard"
                element={
                  <ProtectedRoute>
                    <DashboardRouter />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/accounts"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <AccountsAndKycPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/beneficiaries"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <BeneficiariesPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/transfers"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <TransfersPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/scheduled-transfers"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <ScheduledTransfersPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/transactions"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <TransactionsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/statements"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <StatementsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/deposits"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <FixedDepositsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/cards"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <CardsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/goals"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <SavingsGoalsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/analytics"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <SpendingAnalyticsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/support"
                element={
                  <ProtectedRoute allowedRoles={['CUSTOMER']}>
                    <CustomerSupportPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/employee/kyc"
                element={
                  <ProtectedRoute allowedRoles={['EMPLOYEE', 'ADMIN']}>
                    <EmployeeKycPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/employee/customers"
                element={
                  <ProtectedRoute allowedRoles={['EMPLOYEE', 'ADMIN']}>
                    <EmployeeCustomersPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/employee/tickets"
                element={
                  <ProtectedRoute allowedRoles={['EMPLOYEE', 'ADMIN']}>
                    <EmployeeTicketsPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/dashboard"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminDashboardPage />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/users"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminUsersAndAuditPage defaultTab="users" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/admin/audit-logs"
                element={
                  <ProtectedRoute allowedRoles={['ADMIN']}>
                    <AdminUsersAndAuditPage defaultTab="audit-logs" />
                  </ProtectedRoute>
                }
              />
              <Route
                path="/profile"
                element={
                  <ProtectedRoute>
                    <ProfileAndSecurityPage />
                  </ProtectedRoute>
                }
              />

              <Route path="*" element={<Navigate to="/dashboard" replace />} />
            </Routes>
          </BrowserRouter>
        </AuthProvider>
      </ToastProvider>
    </QueryClientProvider>
  )
}
