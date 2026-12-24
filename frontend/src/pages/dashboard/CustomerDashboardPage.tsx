import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  IconArrowsLeftRight,
  IconCash,
  IconFileText,
  IconUserPlus,
} from '@tabler/icons-react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { extractApiError } from '../../api/client'
import {
  fetchDashboard,
  postCashDeskDeposit,
  postCashDeskWithdraw,
  type TransactionSummary,
} from '../../api/dashboard'
import { AppShell } from '../../components/layout/AppShell'
import {
  Badge,
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  DataTable,
  Input,
  MaskedAccount,
  Modal,
  MoneyText,
  Skeleton,
  StatTile,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { useAuth } from '../../context/AuthContext'
import { formatINR, formatIST } from '../../utils/formatters'

function getGreeting(): string {
  const hour = new Date().getHours()
  if (hour < 12) return 'Good morning'
  if (hour < 17) return 'Good afternoon'
  return 'Good evening'
}

function formatCompactINR(value: number): string {
  if (value >= 100000) return `₹${(value / 100000).toFixed(1).replace(/\.0$/, '')}L`
  if (value >= 1000) return `₹${(value / 1000).toFixed(0)}K`
  return `₹${value}`
}

export function CustomerDashboardPage() {
  const { user } = useAuth()
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [cashDeskMode, setCashDeskMode] = useState<'DEPOSIT' | 'WITHDRAWAL' | null>(null)
  const [cashAmount, setCashAmount] = useState('')
  const [cashDescription, setCashDescription] = useState('')
  const [cashCategory, setCashCategory] = useState('')
  const [cashError, setCashError] = useState<string | null>(null)
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())

  const dashboardQuery = useQuery({
    queryKey: ['customer-dashboard'],
    queryFn: fetchDashboard,
  })

  const cashMutation = useMutation({
    mutationFn: async (mode: 'DEPOSIT' | 'WITHDRAWAL') => {
      const account = dashboardQuery.data?.primaryAccount
      if (!account) throw new Error('No active savings account.')
      const payload = {
        accountPublicId: account.publicId,
        amount: cashAmount.trim(),
        description: cashDescription.trim() || undefined,
        category: cashCategory.trim() || undefined,
        idempotencyKey,
      }
      return mode === 'DEPOSIT' ? postCashDeskDeposit(payload) : postCashDeskWithdraw(payload)
    },
    onSuccess: (tx) => {
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      setCashDeskMode(null)
      setCashAmount('')
      setCashDescription('')
      setCashCategory('')
      setCashError(null)
      setIdempotencyKey(crypto.randomUUID())
      pushToast({
        tone: 'success',
        title: `${tx.transactionType === 'DEPOSIT' ? 'Deposit' : 'Withdrawal'} posted`,
        description: `Reference ${tx.reference}. Updated balance ${formatINR(tx.balanceAfter)}.`,
      })
    },
    onError: (err) => {
      setCashError(extractApiError(err).message)
    },
  })

  function openCashDesk(mode: 'DEPOSIT' | 'WITHDRAWAL') {
    setCashDeskMode(mode)
    setCashAmount('')
    setCashDescription('')
    setCashCategory(mode === 'DEPOSIT' ? 'Cash Desk' : 'ATM Cash')
    setCashError(null)
    setIdempotencyKey(crypto.randomUUID())
  }

  function handleCashSubmit(e: FormEvent) {
    e.preventDefault()
    if (!cashDeskMode) return
    setCashError(null)
    cashMutation.mutate(cashDeskMode)
  }

  const data = dashboardQuery.data
  const primary = data?.primaryAccount ?? null
  const availableNumeric = primary
    ? Math.max(0, Number(primary.balance) - Number(primary.minimumBalance))
    : 0

  const txColumns: DataColumn<TransactionSummary>[] = [
    {
      key: 'date',
      header: 'Date',
      render: (r) => <span className="text-xs text-ink-600">{formatIST(r.createdAt)}</span>,
    },
    {
      key: 'description',
      header: 'Description',
      render: (r) => (
        <div>
          <p className="text-sm text-ink-900">{r.description}</p>
          <p className="font-mono text-[11px] text-ink-400">{r.reference}</p>
        </div>
      ),
    },
    {
      key: 'debit',
      header: 'Debit',
      align: 'right',
      render: (r) => (r.direction === 'DEBIT' ? <MoneyText amount={r.amount} kind="debit" showTag /> : '—'),
    },
    {
      key: 'credit',
      header: 'Credit',
      align: 'right',
      render: (r) => (r.direction === 'CREDIT' ? <MoneyText amount={r.amount} kind="credit" showTag /> : '—'),
    },
    {
      key: 'balance',
      header: 'Balance',
      align: 'right',
      render: (r) => <MoneyText amount={r.balanceAfter} />,
    },
  ]

  return (
    <AppShell breadcrumb="Overview">
      <div className="space-y-8">
        {/* Greeting Header */}
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h1 className="font-serif text-2xl font-semibold text-navy-900">
              {getGreeting()}, {user?.firstName}
            </h1>
            <p className="text-xs text-ink-600 mt-1">
              Last sign-in: {formatIST(user?.lastLoginAt)}
            </p>
          </div>
          {primary && (
            <Badge tone={primary.status === 'ACTIVE' ? 'success' : 'warning'}>
              Account {primary.status}
            </Badge>
          )}
        </div>

        {/* Main 12-col Grid */}
        <div className="grid lg:grid-cols-12 gap-6">
          {/* Left 8 columns: Passbook Card + 3 StatTiles + Recent Transactions */}
          <div className="lg:col-span-8 space-y-6">
            {dashboardQuery.isLoading ? (
              <Card>
                <CardContent className="space-y-3">
                  <Skeleton className="h-5 w-40" />
                  <Skeleton className="h-10 w-56" />
                  <Skeleton className="h-4 w-full" />
                </CardContent>
              </Card>
            ) : !primary ? (
              <Card>
                <CardHeader>
                  <CardTitle>Complete KYC to activate your savings account</CardTitle>
                </CardHeader>
                <CardContent className="space-y-4">
                  <p className="text-sm text-ink-600">
                    Upload a placeholder KYC document and request a savings account to unlock Demo Cash Desk
                    deposits, withdrawals, and transfers.
                  </p>
                  <Link to="/accounts">
                    <Button variant="primary">Go to Accounts &amp; KYC</Button>
                  </Link>
                </CardContent>
              </Card>
            ) : (
              <Card className="border-t-2 border-t-brass-500">
                <CardContent className="space-y-5">
                  <div className="flex flex-wrap items-start justify-between gap-4 border-b border-rule pb-4">
                    <div>
                      <p className="text-label uppercase text-ink-600">Primary Savings Passbook</p>
                      <div className="mt-1 flex items-center gap-3">
                        <MaskedAccount accountNumber={primary.accountNumberMasked} />
                        <span className="text-xs text-ink-400">·</span>
                        <span className="font-mono text-xs text-ink-600">{primary.ifscCode}</span>
                      </div>
                      <p className="text-xs text-ink-600 mt-1">{primary.branchName}</p>
                    </div>
                    <div className="text-left sm:text-right">
                      <p className="text-label uppercase text-ink-600">Available Balance</p>
                      <p className="mt-1 font-serif text-4xl font-semibold text-navy-900 tabular-nums">
                        {formatINR(availableNumeric)}
                      </p>
                      <p className="text-xs text-ink-600 mt-1 tabular-nums">
                        Ledger balance: {formatINR(primary.balance)} (Min. {formatINR(primary.minimumBalance)})
                      </p>
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-3 text-xs text-ink-600">
                    <span>Every movement is recorded in an append-only double-entry ledger.</span>
                    <Link to="/accounts" className="text-blue-600 font-medium hover:underline">
                      View account details
                    </Link>
                  </div>
                </CardContent>
              </Card>
            )}

            <div className="grid sm:grid-cols-3 gap-4">
              <StatTile
                label="Total Deposits"
                value={<MoneyText amount={data?.totalDeposits ?? '0.00'} />}
                note="All-time credits"
                loading={dashboardQuery.isLoading}
              />
              <StatTile
                label="Total Withdrawals"
                value={<MoneyText amount={data?.totalWithdrawals ?? '0.00'} />}
                note="All-time debits"
                loading={dashboardQuery.isLoading}
              />
              <StatTile
                label="Net This Month"
                value={<MoneyText amount={data?.netThisMonth ?? '0.00'} />}
                note="Credits minus debits"
                loading={dashboardQuery.isLoading}
              />
            </div>

            <div className="space-y-3">
              <div className="flex items-center justify-between">
                <h2 className="font-serif text-xl font-semibold text-navy-900">Recent Transactions</h2>
                <Link to="/transactions" className="text-xs text-blue-600 font-medium hover:underline">
                  Full ledger history
                </Link>
              </div>
              <DataTable
                columns={txColumns}
                rows={data?.recentTransactions ?? []}
                getRowKey={(r) => r.reference}
                loading={dashboardQuery.isLoading}
                emptyMessage="No ledger entries yet. Use Demo Cash Desk to make your first simulated deposit."
              />
            </div>
          </div>

          {/* Right 4 columns: Quick Actions + Latest Notifications */}
          <div className="lg:col-span-4 space-y-6">
            <Card>
              <CardHeader>
                <CardTitle>Quick Actions</CardTitle>
              </CardHeader>
              <CardContent className="p-0 divide-y divide-rule">
                {data?.demoCashDeskEnabled && primary?.status === 'ACTIVE' && (
                  <>
                    <button
                      type="button"
                      onClick={() => openCashDesk('DEPOSIT')}
                      className="w-full px-6 py-3.5 flex items-center justify-between text-left hover:bg-blue-100/50 transition-colors duration-ui"
                    >
                      <span className="flex items-center gap-3 text-sm font-medium text-ink-900">
                        <IconCash size={18} stroke={1.5} className="text-blue-600" />
                        Demo Cash Desk: Deposit
                      </span>
                      <Badge tone="info">Simulated</Badge>
                    </button>
                    <button
                      type="button"
                      onClick={() => openCashDesk('WITHDRAWAL')}
                      className="w-full px-6 py-3.5 flex items-center justify-between text-left hover:bg-blue-100/50 transition-colors duration-ui"
                    >
                      <span className="flex items-center gap-3 text-sm font-medium text-ink-900">
                        <IconCash size={18} stroke={1.5} className="text-ink-600" />
                        Demo Cash Desk: Withdraw
                      </span>
                      <Badge tone="neutral">Simulated</Badge>
                    </button>
                  </>
                )}
                <Link
                  to="/transfers"
                  className="px-6 py-3.5 flex items-center gap-3 text-sm font-medium text-ink-900 hover:bg-blue-100/50 transition-colors duration-ui"
                >
                  <IconArrowsLeftRight size={18} stroke={1.5} className="text-ink-600" />
                  Transfer money
                </Link>
                <Link
                  to="/beneficiaries"
                  className="px-6 py-3.5 flex items-center gap-3 text-sm font-medium text-ink-900 hover:bg-blue-100/50 transition-colors duration-ui"
                >
                  <IconUserPlus size={18} stroke={1.5} className="text-ink-600" />
                  Add beneficiary
                </Link>
                <Link
                  to="/accounts"
                  className="px-6 py-3.5 flex items-center gap-3 text-sm font-medium text-ink-900 hover:bg-blue-100/50 transition-colors duration-ui"
                >
                  <IconUserPlus size={18} stroke={1.5} className="text-ink-600" />
                  Manage accounts &amp; KYC
                </Link>
                <Link
                  to="/statements"
                  className="px-6 py-3.5 flex items-center gap-3 text-sm font-medium text-ink-900 hover:bg-blue-100/50 transition-colors duration-ui"
                >
                  <IconFileText size={18} stroke={1.5} className="text-ink-600" />
                  Download statement
                </Link>
              </CardContent>
            </Card>

            <Card>
              <CardHeader>
                <CardTitle>Notifications</CardTitle>
                <Badge tone="neutral">{data?.unreadNotificationCount ?? 0} unread</Badge>
              </CardHeader>
              <CardContent className="space-y-3">
                {dashboardQuery.isLoading ? (
                  <Skeleton className="h-16 w-full" />
                ) : !data || data.latestNotifications.length === 0 ? (
                  <p className="text-xs text-ink-600">No notifications recorded yet.</p>
                ) : (
                  <ul className="divide-y divide-rule">
                    {data.latestNotifications.map((n) => (
                      <li key={n.publicId} className="py-2.5 first:pt-0 last:pb-0">
                        <p className="text-xs font-medium text-ink-900">{n.title}</p>
                        <p className="text-xs text-ink-600 mt-0.5">{n.message}</p>
                        <p className="text-[11px] text-ink-400 mt-1">{formatIST(n.createdAt)}</p>
                      </li>
                    ))}
                  </ul>
                )}
              </CardContent>
            </Card>
          </div>
        </div>

        {/* Charts Row: Grouped Monthly Bars + Horizontal Category Bars */}
        <div className="grid lg:grid-cols-2 gap-6">
          <Card>
            <CardHeader>
              <CardTitle>Monthly Income vs. Expense</CardTitle>
              <span className="text-xs text-ink-600">Last 6 months</span>
            </CardHeader>
            <CardContent>
              <div className="h-64 w-full">
                <ResponsiveContainer width="100%" height="100%">
                  <BarChart data={data?.monthlyIncomeVsExpense ?? []}>
                    <CartesianGrid stroke="#DDE1E6" strokeDasharray="3 3" vertical={false} />
                    <XAxis dataKey="month" tick={{ fill: '#4A5868', fontSize: 12 }} />
                    <YAxis
                      tickFormatter={formatCompactINR}
                      tick={{ fill: '#4A5868', fontSize: 12 }}
                    />
                    <Tooltip
                      formatter={(val: number) => formatINR(val)}
                      contentStyle={{
                        backgroundColor: '#FFFFFF',
                        borderColor: '#DDE1E6',
                        borderRadius: '4px',
                        fontSize: '12px',
                      }}
                    />
                    <Bar dataKey="income" name="Income" fill="#0F2240" radius={[3, 3, 0, 0]} />
                    <Bar dataKey="expense" name="Expense" fill="#2F5DA8" radius={[3, 3, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Spending by Category</CardTitle>
              <span className="text-xs text-ink-600">Debit breakdown</span>
            </CardHeader>
            <CardContent>
              {!data || data.spendingByCategory.length === 0 ? (
                <div className="h-64 flex items-center justify-center text-xs text-ink-600">
                  No debit activity recorded yet.
                </div>
              ) : (
                <div className="h-64 w-full">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart
                      layout="vertical"
                      data={data.spendingByCategory}
                      margin={{ left: 16, right: 16 }}
                    >
                      <CartesianGrid stroke="#DDE1E6" strokeDasharray="3 3" horizontal={false} />
                      <XAxis
                        type="number"
                        tickFormatter={formatCompactINR}
                        tick={{ fill: '#4A5868', fontSize: 12 }}
                      />
                      <YAxis
                        type="category"
                        dataKey="category"
                        width={96}
                        tick={{ fill: '#14202E', fontSize: 12 }}
                      />
                      <Tooltip
                        formatter={(val: number) => formatINR(val)}
                        contentStyle={{
                          backgroundColor: '#FFFFFF',
                          borderColor: '#DDE1E6',
                          borderRadius: '4px',
                          fontSize: '12px',
                        }}
                      />
                      <Bar dataKey="amount" name="Amount" fill="#2F5DA8" radius={[0, 3, 3, 0]} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>
        </div>
      </div>

      {/* Demo Cash Desk Modal */}
      <Modal
        open={Boolean(cashDeskMode)}
        onOpenChange={(open) => {
          if (!open) setCashDeskMode(null)
        }}
        title={cashDeskMode === 'DEPOSIT' ? 'Demo Cash Desk — Simulated Deposit' : 'Demo Cash Desk — Simulated Withdrawal'}
        description="Simulated cash counter entry balanced against the internal CASH_SETTLEMENT ledger account. No real money."
        footer={
          <>
            <Button variant="secondary" onClick={() => setCashDeskMode(null)}>
              Cancel
            </Button>
            <Button
              variant="primary"
              loading={cashMutation.isPending}
              onClick={handleCashSubmit}
            >
              {cashDeskMode === 'DEPOSIT' ? 'Confirm simulated deposit' : 'Confirm simulated withdrawal'}
            </Button>
          </>
        }
      >
        <form onSubmit={handleCashSubmit} className="space-y-4">
          {cashError && (
            <div className="rounded-control border border-status-danger/40 bg-red-50 px-3 py-2 text-xs text-status-danger">
              {cashError}
            </div>
          )}
          <Input
            label="Amount (INR)"
            placeholder="5000.00"
            value={cashAmount}
            onChange={(e) => setCashAmount(e.target.value)}
            hint="Up to ₹1,00,000.00 per Demo Cash Desk operation"
          />
          <Input
            label="Description"
            placeholder="Initial demo deposit"
            value={cashDescription}
            onChange={(e) => setCashDescription(e.target.value)}
          />
          <Input
            label="Category"
            placeholder="Cash Desk"
            value={cashCategory}
            onChange={(e) => setCashCategory(e.target.value)}
          />
        </form>
      </Modal>
    </AppShell>
  )
}
