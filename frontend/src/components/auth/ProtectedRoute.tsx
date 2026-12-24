import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import type { RoleName } from '../../api/auth'
import { useAuth } from '../../context/AuthContext'
import { Card, CardContent, Skeleton } from '../ui'

interface ProtectedRouteProps {
  children: ReactNode
  allowedRoles?: RoleName[]
}

export function ProtectedRoute({ children, allowedRoles }: ProtectedRouteProps) {
  const { isAuthenticated, isInitializing, user } = useAuth()
  const location = useLocation()

  if (isInitializing) {
    return (
      <div className="min-h-screen bg-paper flex items-center justify-center p-6">
        <div className="w-full max-w-md space-y-3">
          <Skeleton className="h-6 w-48" />
          <Skeleton className="h-32 w-full" />
        </div>
      </div>
    )
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />
  }

  if (allowedRoles && user && !allowedRoles.some((role) => user.roles.includes(role))) {
    return (
      <div className="min-h-screen bg-paper flex items-center justify-center p-6">
        <Card className="max-w-md w-full">
          <CardContent className="space-y-2">
            <p className="text-label uppercase text-status-danger font-medium">Access restricted</p>
            <h1 className="font-serif text-xl font-semibold text-navy-900">
              You do not have permission to view this section
            </h1>
            <p className="text-sm text-ink-600">
              Return to your assigned portal using the sidebar navigation.
            </p>
          </CardContent>
        </Card>
      </div>
    )
  }

  return <>{children}</>
}
