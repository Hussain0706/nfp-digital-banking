import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconPlus, IconSearch, IconShieldLock, IconUsers } from '@tabler/icons-react'
import {
  createEmployeeAccount,
  fetchAdminCustomers,
  fetchAdminTransactions,
  fetchAdminUsers,
  fetchAuditLogs,
  fetchCustomerLimits,
  resetCustomerLimits,
  updateCustomerLimits,
  updateUserStatus,
  type AdminCustomerItem,
  type AdminTransactionItem,
  type AdminUserItem,
  type AuditLogItem,
} from '../../api/admin'
import { extractApiError } from '../../api/client'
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
  Modal,
  MoneyText,
  Select,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { useAuth } from '../../context/AuthContext'
import { formatIST } from '../../utils/formatters'

type AdminTab = 'users' | 'customers' | 'transactions' | 'audit-logs'

const TAB_LABELS: { id: AdminTab; label: string }[] = [
  { id: 'users', label: 'Staff & User Accounts' },
  { id: 'customers', label: 'Customer Directory' },
  { id: 'transactions', label: 'Platform Transactions' },
  { id: 'audit-logs', label: 'Security Audit Trail' },
]

function parseTab(raw: string | null, fallback: AdminTab): AdminTab {
  if (raw === 'users' || raw === 'customers' || raw === 'transactions' || raw === 'audit-logs') {
    return raw
  }
  return fallback
}

export function AdminUsersAndAuditPage({ defaultTab = 'users' }: { defaultTab?: AdminTab }) {
  const { user: currentUser } = useAuth()
  const queryClient = useQueryClient()
  const { pushToast } = useToast()
  const [searchParams, setSearchParams] = useSearchParams()

  const [activeTab, setActiveTab] = useState<AdminTab>(() =>
    parseTab(searchParams.get('tab'), defaultTab),
  )

  useEffect(() => {
    setActiveTab(parseTab(searchParams.get('tab'), defaultTab))
  }, [searchParams, defaultTab])

  function selectTab(tab: AdminTab) {
    setActiveTab(tab)
    setSearchParams({ tab })
  }

  // Users tab state
  const [userSearch, setUserSearch] = useState('')
  const [roleFilter, setRoleFilter] = useState('ALL')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [usersPage, setUsersPage] = useState(0)

  // Provision employee modal
  const [provisionOpen, setProvisionOpen] = useState(false)
  const [newEmpEmail, setNewEmpEmail] = useState('')
  const [newEmpPassword, setNewEmpPassword] = useState('')
  const [newEmpRole, setNewEmpRole] = useState<'EMPLOYEE' | 'ADMIN'>('EMPLOYEE')
  const [provisionError, setProvisionError] = useState<string | null>(null)

  // User status modal
  const [statusTarget, setStatusTarget] = useState<AdminUserItem | null>(null)
  const [targetNextStatus, setTargetNextStatus] = useState<'ACTIVE' | 'DISABLED'>('DISABLED')
  const [statusReason, setStatusReason] = useState('')
  const [statusError, setStatusError] = useState<string | null>(null)

  // Customers tab state
  const [custSearch, setCustSearch] = useState('')
  const [custPage, setCustPage] = useState(0)

  // Per-customer transfer limits modal
  const [limitTarget, setLimitTarget] = useState<AdminCustomerItem | null>(null)
  const [perTransferInput, setPerTransferInput] = useState('')
  const [dailyInput, setDailyInput] = useState('')
  const [monthlyInput, setMonthlyInput] = useState('')
  const [limitsReason, setLimitsReason] = useState('')
  const [limitsError, setLimitsError] = useState<string | null>(null)
  const [limitsIsCustom, setLimitsIsCustom] = useState(false)
  const [limitsLoading, setLimitsLoading] = useState(false)

  async function openLimitsModal(customer: AdminCustomerItem) {
    setLimitTarget(customer)
    setLimitsError(null)
    setLimitsReason('')
    setLimitsLoading(true)
    try {
      const res = await fetchCustomerLimits(customer.userPublicId)
      setPerTransferInput(res.perTransferLimit)
      setDailyInput(res.dailyLimit)
      setMonthlyInput(res.monthlyLimit)
      setLimitsIsCustom(res.customOverride)
    } catch (err) {
      setLimitsError(extractApiError(err).message)
    } finally {
      setLimitsLoading(false)
    }
  }

  const saveLimitsMutation = useMutation({
    mutationFn: async () => {
      if (!limitTarget) throw new Error('No customer selected.')
      return updateCustomerLimits(limitTarget.userPublicId, {
        perTransferLimit: perTransferInput.trim(),
        dailyLimit: dailyInput.trim(),
        monthlyLimit: monthlyInput.trim(),
        reason: limitsReason.trim() || undefined,
      })
    },
    onSuccess: (updated) => {
      setLimitTarget(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-audit-logs'] })
      pushToast({
        tone: 'success',
        title: 'Customer limits updated',
        description: `Per-transfer ₹${updated.perTransferLimit} · Daily ₹${updated.dailyLimit}`,
      })
    },
    onError: (err) => {
      setLimitsError(extractApiError(err).message)
    },
  })

  const resetLimitsMutation = useMutation({
    mutationFn: async () => {
      if (!limitTarget) throw new Error('No customer selected.')
      return resetCustomerLimits(limitTarget.userPublicId)
    },
    onSuccess: () => {
      setLimitTarget(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-audit-logs'] })
      pushToast({
        tone: 'info',
        title: 'Limits reset to defaults',
        description: 'Customer reverted to bank-wide transfer limit policy.',
      })
    },
    onError: (err) => {
      setLimitsError(extractApiError(err).message)
    },
  })

  // Transactions tab state
  const [txSearch, setTxSearch] = useState('')
  const [txType, setTxType] = useState('ALL')
  const [txStatus, setTxStatus] = useState('ALL')
  const [txPage, setTxPage] = useState(0)

  // Audit logs tab state
  const [auditSearch, setAuditSearch] = useState('')
  const [auditOutcome, setAuditOutcome] = useState('ALL')
  const [auditEntityType, setAuditEntityType] = useState('ALL')
  const [auditPage, setAuditPage] = useState(0)

  const usersQuery = useQuery({
    queryKey: ['admin-users', userSearch, roleFilter, statusFilter, usersPage],
    queryFn: () =>
      fetchAdminUsers({
        q: userSearch.trim() || undefined,
        role: roleFilter === 'ALL' ? undefined : roleFilter,
        status: statusFilter === 'ALL' ? undefined : statusFilter,
        page: usersPage,
        size: 12,
      }),
    enabled: activeTab === 'users',
  })

  const customersQuery = useQuery({
    queryKey: ['admin-customers', custSearch, custPage],
    queryFn: () =>
      fetchAdminCustomers({
        q: custSearch.trim() || undefined,
        page: custPage,
        size: 12,
      }),
    enabled: activeTab === 'customers',
  })

  const transactionsQuery = useQuery({
    queryKey: ['admin-transactions', txSearch, txType, txStatus, txPage],
    queryFn: () =>
      fetchAdminTransactions({
        q: txSearch.trim() || undefined,
        type: txType === 'ALL' ? undefined : txType,
        status: txStatus === 'ALL' ? undefined : txStatus,
        page: txPage,
        size: 12,
      }),
    enabled: activeTab === 'transactions',
  })

  const auditLogsQuery = useQuery({
    queryKey: ['admin-audit-logs', auditSearch, auditOutcome, auditEntityType, auditPage],
    queryFn: () =>
      fetchAuditLogs({
        q: auditSearch.trim() || undefined,
        outcome: auditOutcome === 'ALL' ? undefined : auditOutcome,
        entityType: auditEntityType === 'ALL' ? undefined : auditEntityType,
        page: auditPage,
        size: 15,
      }),
    enabled: activeTab === 'audit-logs',
  })

  const provisionMutation = useMutation({
    mutationFn: () =>
      createEmployeeAccount({
        email: newEmpEmail.trim(),
        password: newEmpPassword,
        role: newEmpRole,
      }),
    onSuccess: (created) => {
      setProvisionOpen(false)
      setNewEmpEmail('')
      setNewEmpPassword('')
      setNewEmpRole('EMPLOYEE')
      setProvisionError(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-users'] })
      void queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] })
      pushToast({
        tone: 'success',
        title: 'Staff account created',
        description: `${created.email} has been provisioned with ${created.roles.join(', ')} access.`,
      })
    },
    onError: (err) => {
      setProvisionError(extractApiError(err).message)
    },
  })

  const statusMutation = useMutation({
    mutationFn: async () => {
      if (!statusTarget) throw new Error('No user selected.')
      return updateUserStatus(statusTarget.publicId, {
        status: targetNextStatus,
        reason: statusReason.trim(),
      })
    },
    onSuccess: (updated) => {
      setStatusTarget(null)
      setStatusReason('')
      setStatusError(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-users'] })
      void queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] })
      pushToast({
        tone: 'success',
        title: 'User status updated',
        description: `${updated.email} is now ${updated.status}.`,
      })
    },
    onError: (err) => {
      setStatusError(extractApiError(err).message)
    },
  })

  function handleProvisionSubmit(e: FormEvent) {
    e.preventDefault()
    if (!newEmpEmail.trim() || newEmpPassword.length < 12) {
      setProvisionError('Provide a valid email and a password of at least 12 characters.')
      return
    }
    provisionMutation.mutate()
  }

  function handleStatusSubmit(e: FormEvent) {
    e.preventDefault()
    if (statusReason.trim().length < 3) {
      setStatusError('Provide a clear reason (at least 3 characters).')
      return
    }
    statusMutation.mutate()
  }

  const userColumns: DataColumn<AdminUserItem>[] = [
    {
      key: 'email',
      header: 'Email / Created (IST)',
      render: (row) => (
        <div>
          <p className="text-sm font-medium text-ink-900">{row.email}</p>
          <p className="text-xs text-ink-600">{formatIST(row.createdAt)}</p>
        </div>
      ),
    },
    {
      key: 'roles',
      header: 'Roles',
      render: (row) => (
        <div className="flex flex-wrap gap-1">
          {row.roles.map((r) => (
            <Badge key={r} tone={r === 'ADMIN' ? 'info' : 'neutral'}>
              {r}
            </Badge>
          ))}
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) => (
        <Badge
          tone={
            row.status === 'ACTIVE'
              ? 'success'
              : row.status === 'DISABLED'
                ? 'danger'
                : 'warning'
          }
        >
          {row.status.replace('_', ' ')}
        </Badge>
      ),
    },
    {
      key: 'lastLogin',
      header: 'Last Login (IST)',
      render: (row) => (
        <span className="text-xs text-ink-600">
          {row.lastLoginAt ? formatIST(row.lastLoginAt) : 'Never'}
        </span>
      ),
    },
    {
      key: 'action',
      header: 'Action',
      align: 'right',
      render: (row) => {
        const isSelf = currentUser?.publicId === row.publicId
        if (isSelf) {
          return <span className="text-xs text-ink-400">Current session</span>
        }
        const nextStatus: 'ACTIVE' | 'DISABLED' = row.status === 'DISABLED' ? 'ACTIVE' : 'DISABLED'
        return (
          <Button
            size="sm"
            variant={nextStatus === 'DISABLED' ? 'secondary' : 'primary'}
            onClick={() => {
              setStatusTarget(row)
              setTargetNextStatus(nextStatus)
              setStatusReason('')
              setStatusError(null)
            }}
          >
            {nextStatus === 'DISABLED' ? 'Disable' : 'Activate'}
          </Button>
        )
      },
    },
  ]

  const customerColumns: DataColumn<AdminCustomerItem>[] = [
    {
      key: 'name',
      header: 'Customer',
      render: (row) => (
        <div>
          <p className="text-sm font-medium text-ink-900">
            {row.firstName} {row.lastName}
          </p>
          <p className="text-xs text-ink-600">{row.emailMasked}</p>
        </div>
      ),
    },
    {
      key: 'phone',
      header: 'Phone',
      render: (row) => <span className="font-mono text-xs text-ink-600">{row.phoneMasked}</span>,
    },
    {
      key: 'kyc',
      header: 'KYC',
      render: (row) => (
        <Badge
          tone={
            row.kycStatus === 'APPROVED'
              ? 'success'
              : row.kycStatus === 'REJECTED'
                ? 'danger'
                : 'warning'
          }
        >
          {row.kycStatus}
        </Badge>
      ),
    },
    {
      key: 'accounts',
      header: 'Accounts',
      align: 'right',
      render: (row) => <span className="text-sm tabular-nums text-ink-900">{row.accountCount}</span>,
    },
    {
      key: 'balance',
      header: 'Total Balance',
      align: 'right',
      render: (row) => <MoneyText amount={row.totalBalance} className="text-sm font-medium text-ink-900" />,
    },
    {
      key: 'limits',
      header: 'Limits',
      align: 'right',
      render: (row) => (
        <Button size="sm" variant="secondary" onClick={() => void openLimitsModal(row)}>
          Edit Limits
        </Button>
      ),
    },
  ]

  const txColumns: DataColumn<AdminTransactionItem>[] = [
    {
      key: 'ref',
      header: 'Reference / Type',
      render: (row) => (
        <div>
          <p className="font-mono text-xs font-medium text-navy-900">{row.reference}</p>
          <p className="text-xs text-ink-600">{row.transactionType}</p>
        </div>
      ),
    },
    {
      key: 'parties',
      header: 'From / To',
      render: (row) => (
        <div className="text-xs">
          <p className="font-mono text-ink-900">
            {row.fromAccountNumberMasked} ({row.fromOwnerEmailMasked})
          </p>
          <p className="font-mono text-ink-600">
            → {row.toAccountNumberMasked} ({row.toOwnerEmailMasked})
          </p>
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) => (
        <Badge
          tone={
            row.status === 'COMPLETED'
              ? 'success'
              : row.status === 'FAILED'
                ? 'danger'
                : 'warning'
          }
        >
          {row.status}
        </Badge>
      ),
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      render: (row) => <MoneyText amount={row.amount} className="text-sm font-medium text-ink-900" />,
    },
    {
      key: 'created',
      header: 'Timestamp (IST)',
      render: (row) => <span className="text-xs text-ink-600">{formatIST(row.createdAt)}</span>,
    },
  ]

  const auditColumns: DataColumn<AuditLogItem>[] = [
    {
      key: 'time',
      header: 'Timestamp (IST)',
      render: (row) => <span className="text-xs text-ink-600 whitespace-nowrap">{formatIST(row.createdAt)}</span>,
    },
    {
      key: 'actor',
      header: 'Actor',
      render: (row) => (
        <div>
          <p className="text-xs font-medium text-ink-900">{row.actorEmail}</p>
          {row.ipAddress && <p className="font-mono text-[11px] text-ink-400">{row.ipAddress}</p>}
        </div>
      ),
    },
    {
      key: 'action',
      header: 'Action / Target',
      render: (row) => (
        <div>
          <p className="font-mono text-xs font-medium text-navy-900">{row.action}</p>
          <p className="text-xs text-ink-600">
            {row.entityType}
            {row.entityId ? ` · ${row.entityId}` : ''}
          </p>
        </div>
      ),
    },
    {
      key: 'outcome',
      header: 'Outcome',
      render: (row) => (
        <Badge tone={row.outcome === 'SUCCESS' ? 'success' : 'danger'}>{row.outcome}</Badge>
      ),
    },
    {
      key: 'details',
      header: 'Reason & Details',
      render: (row) => (
        <div className="max-w-xs text-xs text-ink-600">
          {row.reason && <p className="text-ink-900">{row.reason}</p>}
          {row.details && <p className="font-mono text-[11px] break-all text-ink-600">{row.details}</p>}
        </div>
      ),
    },
  ]

  return (
    <AppShell breadcrumb="Directory & Audit Trail">
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-serif text-xl font-semibold text-navy-900">
              Users, Platform Ledger &amp; Audit Trail
            </h2>
            <p className="text-sm text-ink-600">
              Manage staff access, inspect masked customer records, monitor platform transactions, and search audit logs.
            </p>
          </div>
          <Button
            variant="primary"
            size="sm"
            onClick={() => {
              setProvisionOpen(true)
              setProvisionError(null)
            }}
          >
            <IconPlus size={16} stroke={1.6} />
            Provision Staff Account
          </Button>
        </div>

        <div className="flex flex-wrap gap-2 border-b border-rule pb-2">
          {TAB_LABELS.map((tab) => {
            const active = activeTab === tab.id
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => selectTab(tab.id)}
                className={[
                  'px-3 py-1.5 rounded-control text-xs font-medium transition-colors duration-ui',
                  active
                    ? 'bg-navy-900 text-white'
                    : 'bg-white border border-rule text-ink-600 hover:text-ink-900',
                ].join(' ')}
              >
                {tab.label}
              </button>
            )
          })}
        </div>

        {activeTab === 'users' && (
          <Card>
            <CardHeader className="flex flex-row flex-wrap items-end justify-between gap-3">
              <div className="flex items-center gap-2">
                <IconUsers size={18} stroke={1.6} className="text-navy-900" />
                <CardTitle>Staff &amp; Customer Accounts</CardTitle>
              </div>
              <div className="flex flex-wrap items-end gap-3">
                <Input
                  label="Search Email"
                  placeholder="name@meridianbank.test"
                  value={userSearch}
                  onChange={(e) => {
                    setUserSearch(e.target.value)
                    setUsersPage(0)
                  }}
                />
                <div className="w-36">
                  <Select
                    label="Role"
                    value={roleFilter}
                    onValueChange={(v) => {
                      setRoleFilter(v)
                      setUsersPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Roles' },
                      { value: 'ADMIN', label: 'Admin' },
                      { value: 'EMPLOYEE', label: 'Employee' },
                      { value: 'CUSTOMER', label: 'Customer' },
                    ]}
                  />
                </div>
                <div className="w-40">
                  <Select
                    label="Status"
                    value={statusFilter}
                    onValueChange={(v) => {
                      setStatusFilter(v)
                      setUsersPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Statuses' },
                      { value: 'ACTIVE', label: 'Active' },
                      { value: 'DISABLED', label: 'Disabled' },
                      { value: 'PENDING_VERIFICATION', label: 'Pending OTP' },
                    ]}
                  />
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={userColumns}
                rows={usersQuery.data?.content ?? []}
                getRowKey={(row) => row.publicId}
                loading={usersQuery.isLoading}
                emptyMessage="No users match the selected filters."
              />
              {usersQuery.data && usersQuery.data.totalPages > 1 && (
                <PaginationFooter
                  page={usersQuery.data.number}
                  totalPages={usersQuery.data.totalPages}
                  onPageChange={setUsersPage}
                />
              )}
            </CardContent>
          </Card>
        )}

        {activeTab === 'customers' && (
          <Card>
            <CardHeader className="flex flex-row flex-wrap items-end justify-between gap-3">
              <CardTitle>Customer Directory</CardTitle>
              <div className="w-72">
                <Input
                  label="Search Name or Email"
                  placeholder="Rohan or email..."
                  value={custSearch}
                  onChange={(e) => {
                    setCustSearch(e.target.value)
                    setCustPage(0)
                  }}
                />
              </div>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={customerColumns}
                rows={customersQuery.data?.content ?? []}
                getRowKey={(row) => row.userPublicId}
                loading={customersQuery.isLoading}
                emptyMessage="No customer profiles found."
              />
              {customersQuery.data && customersQuery.data.totalPages > 1 && (
                <PaginationFooter
                  page={customersQuery.data.number}
                  totalPages={customersQuery.data.totalPages}
                  onPageChange={setCustPage}
                />
              )}
            </CardContent>
          </Card>
        )}

        {activeTab === 'transactions' && (
          <Card>
            <CardHeader className="flex flex-row flex-wrap items-end justify-between gap-3">
              <CardTitle>Platform Transaction Monitor</CardTitle>
              <div className="flex flex-wrap items-end gap-3">
                <Input
                  label="Search Reference / Description"
                  placeholder="TXN-..."
                  value={txSearch}
                  onChange={(e) => {
                    setTxSearch(e.target.value)
                    setTxPage(0)
                  }}
                />
                <div className="w-44">
                  <Select
                    label="Type"
                    value={txType}
                    onValueChange={(v) => {
                      setTxType(v)
                      setTxPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Types' },
                      { value: 'INTERNAL_TRANSFER', label: 'Internal Transfer' },
                      { value: 'DEPOSIT', label: 'Deposit' },
                      { value: 'WITHDRAWAL', label: 'Withdrawal' },
                      { value: 'REVERSAL', label: 'Reversal' },
                    ]}
                  />
                </div>
                <div className="w-36">
                  <Select
                    label="Status"
                    value={txStatus}
                    onValueChange={(v) => {
                      setTxStatus(v)
                      setTxPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Statuses' },
                      { value: 'COMPLETED', label: 'Completed' },
                      { value: 'FAILED', label: 'Failed' },
                      { value: 'PENDING', label: 'Pending' },
                    ]}
                  />
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={txColumns}
                rows={transactionsQuery.data?.content ?? []}
                getRowKey={(row) => row.publicId}
                loading={transactionsQuery.isLoading}
                emptyMessage="No platform transactions match the current filter."
              />
              {transactionsQuery.data && transactionsQuery.data.totalPages > 1 && (
                <PaginationFooter
                  page={transactionsQuery.data.number}
                  totalPages={transactionsQuery.data.totalPages}
                  onPageChange={setTxPage}
                />
              )}
            </CardContent>
          </Card>
        )}

        {activeTab === 'audit-logs' && (
          <Card>
            <CardHeader className="flex flex-row flex-wrap items-end justify-between gap-3">
              <div className="flex items-center gap-2">
                <IconShieldLock size={18} stroke={1.6} className="text-navy-900" />
                <CardTitle>Immutable Security Audit Logs</CardTitle>
              </div>
              <div className="flex flex-wrap items-end gap-3">
                <div className="relative">
                  <Input
                    label="Search Action, Entity, Reason, Actor"
                    placeholder="ADMIN_SETTING_UPDATED..."
                    value={auditSearch}
                    onChange={(e) => {
                      setAuditSearch(e.target.value)
                      setAuditPage(0)
                    }}
                  />
                </div>
                <div className="w-44">
                  <Select
                    label="Entity Type"
                    value={auditEntityType}
                    onValueChange={(v) => {
                      setAuditEntityType(v)
                      setAuditPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Entities' },
                      { value: 'SYSTEM_SETTING', label: 'System Setting' },
                      { value: 'USER', label: 'User' },
                      { value: 'ACCOUNT', label: 'Account' },
                      { value: 'FRAUD_ALERT', label: 'Fraud Alert' },
                      { value: 'TRANSACTION', label: 'Transaction' },
                    ]}
                  />
                </div>
                <div className="w-36">
                  <Select
                    label="Outcome"
                    value={auditOutcome}
                    onValueChange={(v) => {
                      setAuditOutcome(v)
                      setAuditPage(0)
                    }}
                    options={[
                      { value: 'ALL', label: 'All Outcomes' },
                      { value: 'SUCCESS', label: 'Success' },
                      { value: 'FAILURE', label: 'Failure' },
                    ]}
                  />
                </div>
              </div>
            </CardHeader>
            <CardContent>
              <div className="mb-3 flex items-center gap-1.5 text-xs text-ink-600">
                <IconSearch size={14} stroke={1.6} />
                <span>Append-only audit trail showing administrative, security, and settings events.</span>
              </div>
              <DataTable
                columns={auditColumns}
                rows={auditLogsQuery.data?.content ?? []}
                getRowKey={(row) => String(row.id)}
                loading={auditLogsQuery.isLoading}
                emptyMessage="No audit log entries match the current query."
              />
              {auditLogsQuery.data && auditLogsQuery.data.totalPages > 1 && (
                <PaginationFooter
                  page={auditLogsQuery.data.number}
                  totalPages={auditLogsQuery.data.totalPages}
                  onPageChange={setAuditPage}
                />
              )}
            </CardContent>
          </Card>
        )}
      </div>

      <Modal
        open={provisionOpen}
        onOpenChange={setProvisionOpen}
        title="Provision Staff Account"
        description="Create an active Employee or Administrator account with immediate portal access."
      >
        <form onSubmit={handleProvisionSubmit} className="space-y-4">
          {provisionError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {provisionError}
            </p>
          )}
          <Input
            label="Work Email"
            type="email"
            placeholder="officer@meridianbank.test"
            value={newEmpEmail}
            onChange={(e) => setNewEmpEmail(e.target.value)}
            required
          />
          <Input
            label="Initial Password (min 12 chars)"
            type="password"
            placeholder="Uppercase, lowercase, digit, special char"
            value={newEmpPassword}
            onChange={(e) => setNewEmpPassword(e.target.value)}
            required
          />
          <Select
            label="Role"
            value={newEmpRole}
            onValueChange={(v) => setNewEmpRole(v as 'EMPLOYEE' | 'ADMIN')}
            options={[
              { value: 'EMPLOYEE', label: 'Bank Employee' },
              { value: 'ADMIN', label: 'Administrator' },
            ]}
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setProvisionOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" loading={provisionMutation.isPending}>
              Create Staff Account
            </Button>
          </div>
        </form>
      </Modal>

      <Modal
        open={limitTarget !== null}
        onOpenChange={(open) => {
          if (!open) setLimitTarget(null)
        }}
        title="Per-Customer Transfer Limits"
        description={
          limitTarget
            ? `${limitTarget.firstName} ${limitTarget.lastName} (${limitsIsCustom ? 'Custom override active' : 'Using bank defaults'})`
            : ''
        }
      >
        <form
          onSubmit={(e) => {
            e.preventDefault()
            saveLimitsMutation.mutate()
          }}
          className="space-y-4"
        >
          {limitsError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {limitsError}
            </p>
          )}
          <Input
            label="Per-Transfer Limit (INR)"
            value={perTransferInput}
            onChange={(e) => setPerTransferInput(e.target.value)}
            disabled={limitsLoading}
            required
          />
          <Input
            label="Daily Limit (INR)"
            value={dailyInput}
            onChange={(e) => setDailyInput(e.target.value)}
            disabled={limitsLoading}
            required
          />
          <Input
            label="Monthly Limit (INR)"
            value={monthlyInput}
            onChange={(e) => setMonthlyInput(e.target.value)}
            disabled={limitsLoading}
            required
          />
          <Input
            label="Reason (Audit Log)"
            placeholder="e.g., High-net-worth limit increase or risk hold"
            value={limitsReason}
            onChange={(e) => setLimitsReason(e.target.value)}
            disabled={limitsLoading}
          />
          <div className="flex flex-wrap justify-between gap-2 pt-2">
            {limitsIsCustom ? (
              <Button
                type="button"
                variant="secondary"
                loading={resetLimitsMutation.isPending}
                onClick={() => resetLimitsMutation.mutate()}
              >
                Reset to Defaults
              </Button>
            ) : (
              <span />
            )}
            <div className="flex gap-2">
              <Button type="button" variant="secondary" onClick={() => setLimitTarget(null)}>
                Cancel
              </Button>
              <Button type="submit" loading={saveLimitsMutation.isPending} disabled={limitsLoading}>
                Save Limits
              </Button>
            </div>
          </div>
        </form>
      </Modal>

      <Modal
        open={statusTarget !== null}
        onOpenChange={(open) => {
          if (!open) setStatusTarget(null)
        }}
        title={targetNextStatus === 'DISABLED' ? 'Disable User Account' : 'Reactivate User Account'}
        description={statusTarget ? `Account: ${statusTarget.email}` : ''}
      >
        <form onSubmit={handleStatusSubmit} className="space-y-4">
          {statusError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {statusError}
            </p>
          )}
          <Input
            label="Audit Reason"
            placeholder="Document reason for this account status change"
            value={statusReason}
            onChange={(e) => setStatusReason(e.target.value)}
            required
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setStatusTarget(null)}>
              Cancel
            </Button>
            <Button
              type="submit"
              variant={targetNextStatus === 'DISABLED' ? 'danger' : 'primary'}
              loading={statusMutation.isPending}
            >
              Confirm {targetNextStatus === 'DISABLED' ? 'Disable' : 'Activate'}
            </Button>
          </div>
        </form>
      </Modal>
    </AppShell>
  )
}

function PaginationFooter({
  page,
  totalPages,
  onPageChange,
}: {
  page: number
  totalPages: number
  onPageChange: (next: number) => void
}) {
  return (
    <div className="mt-4 flex items-center justify-between text-xs text-ink-600">
      <span>
        Page {page + 1} of {totalPages}
      </span>
      <div className="flex gap-2">
        <Button
          size="sm"
          variant="secondary"
          disabled={page === 0}
          onClick={() => onPageChange(Math.max(0, page - 1))}
        >
          Previous
        </Button>
        <Button
          size="sm"
          variant="secondary"
          disabled={page + 1 >= totalPages}
          onClick={() => onPageChange(page + 1)}
        >
          Next
        </Button>
      </div>
    </div>
  )
}
