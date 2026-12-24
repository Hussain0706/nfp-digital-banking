import { AppShell } from '../components/layout/AppShell'
import { Badge, Card, CardContent, CardHeader, CardTitle } from '../components/ui'
import { useAuth } from '../context/AuthContext'
import { formatIST } from '../utils/formatters'

function getGreeting(): string {
  const hour = new Date().getHours()
  if (hour < 12) return 'Good morning'
  if (hour < 17) return 'Good afternoon'
  return 'Good evening'
}

export function PortalHomePage({ sectionTitle = 'Overview' }: { sectionTitle?: string }) {
  const { user } = useAuth()

  return (
    <AppShell breadcrumb={sectionTitle}>
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h1 className="font-serif text-2xl font-semibold text-navy-900">
              {getGreeting()}, {user?.firstName}
            </h1>
            <p className="text-xs text-ink-600 mt-1">
              Last sign-in: {formatIST(user?.lastLoginAt)}
            </p>
          </div>
          <div className="flex items-center gap-2">
            {user?.roles.map((role) => (
              <Badge key={role} tone="info">
                {role}
              </Badge>
            ))}
          </div>
        </div>

        <Card>
          <CardHeader>
            <CardTitle>{sectionTitle}</CardTitle>
            <Badge tone="neutral">Module 3 Checkpoint</Badge>
          </CardHeader>
          <CardContent className="space-y-2 text-sm text-ink-600">
            <p>
              You are signed in as <span className="font-medium text-ink-900">{user?.emailMasked}</span>.
              Your short-lived access token is stored strictly in memory and refreshed via an HttpOnly cookie.
            </p>
            <p>
              Account onboarding, KYC document submission, and passbook balances arrive in Module 4 and Module 5.
            </p>
          </CardContent>
        </Card>
      </div>
    </AppShell>
  )
}
