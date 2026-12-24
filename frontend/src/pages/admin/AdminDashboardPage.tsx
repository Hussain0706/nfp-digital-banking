import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  IconAlertTriangle,
  IconCheck,
  IconDownload,
  IconRefresh,
  IconScale,
  IconSettings,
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
import {
  downloadFinancialSummaryCsv,
  fetchAdminDashboard,
  fetchFinancialSummary,
  fetchFraudAlerts,
  fetchReconciliation,
  fetchSystemSettings,
  reviewFraudAlert,
  updateSystemSettings,
  type FraudAlertItem,
  type FraudAlertStatus,
  type TypeBreakdownItem,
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
  Skeleton,
  StatTile,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { formatINR, formatIST } from '../../utils/formatters'

function formatCompactINR(value: number): string {
  if (value >= 100000) return `₹${(value / 100000).toFixed(1).replace(/\.0$/, '')}L`
  if (value >= 1000) return `₹${(value / 1000).toFixed(0)}K`
  return `₹${value}`
}

function alertBadgeTone(status: FraudAlertStatus): 'warning' | 'info' | 'danger' | 'success' {
  switch (status) {
    case 'OPEN':
      return 'warning'
    case 'UNDER_REVIEW':
      return 'info'
    case 'CONFIRMED_FRAUD':
      return 'danger'
    case 'DISMISSED':
      return 'success'
  }
}

export function AdminDashboardPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [alertFilter, setAlertFilter] = useState<string>('OPEN')
  const [alertPage, setAlertPage] = useState(0)
  const [reviewingAlert, setReviewingAlert] = useState<FraudAlertItem | null>(null)
  const [reviewStatus, setReviewStatus] = useState<'UNDER_REVIEW' | 'CONFIRMED_FRAUD' | 'DISMISSED'>('DISMISSED')
  const [reviewNote, setReviewNote] = useState('')
  const [reviewError, setReviewError] = useState<string | null>(null)

  const [reportFrom, setReportFrom] = useState('')
  const [reportTo, setReportTo] = useState('')

  const [draftSettings, setDraftSettings] = useState<Record<string, string>>({})
  const [settingsReason, setSettingsReason] = useState('')
  const [settingsError, setSettingsError] = useState<string | null>(null)

  const dashboardQuery = useQuery({
    queryKey: ['admin-dashboard'],
    queryFn: fetchAdminDashboard,
  })

  const reconciliationQuery = useQuery({
    queryKey: ['admin-reconciliation'],
    queryFn: fetchReconciliation,
  })

  const fraudAlertsQuery = useQuery({
    queryKey: ['admin-fraud-alerts', alertFilter, alertPage],
    queryFn: () =>
      fetchFraudAlerts({
        status: alertFilter === 'ALL' ? undefined : alertFilter,
        page: alertPage,
        size: 8,
      }),
  })

  const settingsQuery = useQuery({
    queryKey: ['admin-settings'],
    queryFn: fetchSystemSettings,
  })

  const reportQuery = useQuery({
    queryKey: ['admin-financial-summary', reportFrom, reportTo],
    queryFn: () =>
      fetchFinancialSummary({
        fromDate: reportFrom || undefined,
        toDate: reportTo || undefined,
      }),
  })

  const reviewMutation = useMutation({
    mutationFn: async () => {
      if (!reviewingAlert) throw new Error('No alert selected.')
      return reviewFraudAlert(reviewingAlert.publicId, {
        status: reviewStatus,
        reviewNote: reviewNote.trim(),
      })
    },
    onSuccess: (updated) => {
      setReviewingAlert(null)
      setReviewNote('')
      setReviewError(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-fraud-alerts'] })
      void queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] })
      pushToast({
        tone: 'success',
        title: 'Fraud alert updated',
        description: `Alert ${updated.ruleTriggered} marked ${updated.status}.`,
      })
    },
    onError: (err) => {
      setReviewError(extractApiError(err).message)
    },
  })

  const settingsMutation = useMutation({
    mutationFn: async () => {
      const current = settingsQuery.data ?? []
      const changed = current
        .filter((s) => {
          const draft = draftSettings[s.settingKey]
          return draft !== undefined && draft.trim() !== s.settingValue
        })
        .map((s) => ({
          settingKey: s.settingKey,
          settingValue: draftSettings[s.settingKey].trim(),
        }))
      if (changed.length === 0) {
        throw new Error('Modify at least one setting value before saving.')
      }
      return updateSystemSettings({
        settings: changed,
        reason: settingsReason.trim() || undefined,
      })
    },
    onSuccess: () => {
      setDraftSettings({})
      setSettingsReason('')
      setSettingsError(null)
      void queryClient.invalidateQueries({ queryKey: ['admin-settings'] })
      void queryClient.invalidateQueries({ queryKey: ['admin-audit-logs'] })
      pushToast({
        tone: 'success',
        title: 'System settings saved',
        description: 'Changes have been committed and recorded in the security audit trail.',
      })
    },
    onError: (err) => {
      setSettingsError(
        err instanceof Error && !('response' in err) ? err.message : extractApiError(err).message,
      )
    },
  })

  async function handleDownloadCsv() {
    try {
      const blob = await downloadFinancialSummaryCsv({
        fromDate: reportFrom || undefined,
        toDate: reportTo || undefined,
      })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `nfp-financial-summary-${reportQuery.data?.fromDate ?? 'latest'}.csv`
      document.body.appendChild(a)
      a.click()
      a.remove()
      URL.revokeObjectURL(url)
    } catch (err) {
      pushToast({
        tone: 'danger',
        title: 'CSV export failed',
        description: extractApiError(err).message,
      })
    }
  }

  function handleReviewSubmit(e: FormEvent) {
    e.preventDefault()
    if (reviewNote.trim().length < 3) {
      setReviewError('Enter a clear review note of at least 3 characters.')
      return
    }
    reviewMutation.mutate()
  }

  const dash = dashboardQuery.data
  const recon = reconciliationQuery.data
  const summary = reportQuery.data

  const pendingApprovals = (dash?.pendingKycCount ?? 0) + (dash?.pendingUnfreezeCount ?? 0)

  const fraudColumns: DataColumn<FraudAlertItem>[] = [
    {
      key: 'rule',
      header: 'Rule / Risk',
      render: (row) => (
        <div>
          <p className="text-[11px] uppercase tracking-wider text-ink-600">Simulated risk indicator</p>
          <p className="text-sm font-medium text-ink-900">{row.ruleTriggered}</p>
          <p className="text-xs text-ink-600">Score: {row.riskScore} / 100</p>
        </div>
      ),
    },
    {
      key: 'account',
      header: 'Account',
      render: (row) => (
        <div>
          <p className="font-mono text-xs text-ink-900">{row.accountNumberMasked}</p>
          <p className="text-xs text-ink-600">{row.customerEmailMasked}</p>
        </div>
      ),
    },
    {
      key: 'tx',
      header: 'Reference / Amount',
      render: (row) => (
        <div>
          <p className="font-mono text-xs text-ink-900">{row.transactionReference ?? 'Account signal'}</p>
          {row.transactionAmount && (
            <p className="text-xs text-ink-600 tabular-nums">{formatINR(row.transactionAmount)}</p>
          )}
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) => <Badge tone={alertBadgeTone(row.status)}>{row.status.replace('_', ' ')}</Badge>,
    },
    {
      key: 'created',
      header: 'Flagged (IST)',
      render: (row) => <span className="text-xs text-ink-600">{formatIST(row.createdAt)}</span>,
    },
    {
      key: 'action',
      header: 'Action',
      align: 'right',
      render: (row) => (
        <Button
          size="sm"
          variant="secondary"
          onClick={() => {
            setReviewingAlert(row)
            setReviewStatus(row.status === 'OPEN' ? 'DISMISSED' : row.status)
            setReviewNote(row.reviewNote ?? '')
            setReviewError(null)
          }}
        >
          Review
        </Button>
      ),
    },
  ]

  const breakdownColumns: DataColumn<TypeBreakdownItem>[] = [
    {
      key: 'type',
      header: 'Transaction Type',
      render: (row) => <span className="text-sm font-medium text-ink-900">{row.transactionType}</span>,
    },
    {
      key: 'count',
      header: 'Completed Count',
      align: 'right',
      render: (row) => <span className="text-sm tabular-nums text-ink-900">{row.completedCount}</span>,
    },
    {
      key: 'amount',
      header: 'Total Volume',
      align: 'right',
      render: (row) => <MoneyText amount={row.completedAmount} className="text-sm font-medium text-ink-900" />,
    },
  ]

  const hasUnsavedSettingChanges = (settingsQuery.data ?? []).some((s) => {
    const draft = draftSettings[s.settingKey]
    return draft !== undefined && draft.trim() !== s.settingValue
  })

  return (
    <AppShell breadcrumb="Admin Console">
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-serif text-xl font-semibold text-navy-900">Bank Operations Overview</h2>
            <p className="text-sm text-ink-600">
              Platform-wide liquidity, double-entry reconciliation, fraud alerts, and policy parameters.
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Link to="/admin/users?tab=audit-logs">
              <Button variant="secondary" size="sm">
                View Audit Trail
              </Button>
            </Link>
            <Button
              variant="secondary"
              size="sm"
              onClick={() => {
                void dashboardQuery.refetch()
                void reconciliationQuery.refetch()
              }}
            >
              <IconRefresh size={16} stroke={1.6} />
              Refresh Console
            </Button>
          </div>
        </div>

        {dashboardQuery.isError && (
          <Card className="border-status-danger bg-red-50">
            <CardContent className="py-4 text-sm text-status-danger">
              Unable to load admin dashboard metrics: {extractApiError(dashboardQuery.error).message}
            </CardContent>
          </Card>
        )}

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
          <StatTile
            label="Customer Deposits"
            value={dash ? formatINR(dash.totalCustomerDeposits) : '—'}
            note={dash ? `${dash.activeSavingsAccounts} active / ${dash.frozenSavingsAccounts} frozen` : undefined}
            loading={dashboardQuery.isLoading}
          />
          <StatTile
            label="24h Completed Volume"
            value={dash ? formatINR(dash.completedVolumeLast24h) : '—'}
            note={dash ? `${dash.completedCountLast24h} transactions in 24h` : undefined}
            loading={dashboardQuery.isLoading}
          />
          <StatTile
            label="Registered Users"
            value={dash ? String(dash.totalUsers) : '—'}
            note={dash ? `${dash.activeUsers} active · ${dash.disabledUsers} disabled` : undefined}
            loading={dashboardQuery.isLoading}
          />
          <StatTile
            label="Pending Staff Queues"
            value={dash ? String(pendingApprovals) : '—'}
            note={dash ? `${dash.pendingKycCount} KYC · ${dash.pendingUnfreezeCount} unfreeze` : undefined}
            loading={dashboardQuery.isLoading}
          />
          <StatTile
            label="Open Fraud Alerts"
            value={dash ? String(dash.openFraudAlertsCount) : '—'}
            note={dash ? `${dash.openTicketsCount} open support tickets` : undefined}
            loading={dashboardQuery.isLoading}
          />
        </div>

        <Card>
          <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <IconScale size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Double-Entry Ledger Reconciliation</CardTitle>
            </div>
            <div className="flex items-center gap-2">
              {recon && (
                <Badge tone={recon.balanced ? 'success' : 'danger'}>
                  {recon.balanced ? 'BALANCED' : 'IMBALANCE DETECTED'}
                </Badge>
              )}
              <Button
                size="sm"
                variant="secondary"
                loading={reconciliationQuery.isFetching}
                onClick={() => void reconciliationQuery.refetch()}
              >
                <IconCheck size={15} stroke={1.7} />
                Run Check
              </Button>
            </div>
          </CardHeader>
          <CardContent>
            {reconciliationQuery.isLoading ? (
              <Skeleton className="h-16 w-full" />
            ) : recon ? (
              <div className="grid grid-cols-1 gap-4 text-sm sm:grid-cols-2 lg:grid-cols-4">
                <div className="rounded border border-rule p-3">
                  <p className="text-xs uppercase tracking-wider text-ink-600">Completed Debits / Credits</p>
                  <p className="mt-1 font-medium text-ink-900 tabular-nums">
                    {formatINR(recon.completedDebitsTotal)} / {formatINR(recon.completedCreditsTotal)}
                  </p>
                  <p className="mt-0.5 text-xs text-ink-600 tabular-nums">
                    Diff: {formatINR(recon.debitCreditDifference)}
                  </p>
                </div>
                <div className="rounded border border-rule p-3">
                  <p className="text-xs uppercase tracking-wider text-ink-600">Global Net Balances</p>
                  <p className="mt-1 font-medium text-ink-900 tabular-nums">
                    {formatINR(recon.totalAllAccountBalances)}
                  </p>
                  <p className="mt-0.5 text-xs text-ink-600">Customer + System sum invariant</p>
                </div>
                <div className="rounded border border-rule p-3">
                  <p className="text-xs uppercase tracking-wider text-ink-600">Account Check</p>
                  <p className="mt-1 font-medium text-ink-900 tabular-nums">
                    {recon.checkedAccountCount - recon.mismatchedAccountCount} / {recon.checkedAccountCount} matched
                  </p>
                  <p className="mt-0.5 text-xs text-ink-600">
                    Unbalanced transactions: {recon.unbalancedTransactionCount}
                  </p>
                </div>
                <div className="rounded border border-rule p-3">
                  <p className="text-xs uppercase tracking-wider text-ink-600">Last Verified (IST)</p>
                  <p className="mt-1 font-medium text-ink-900">{formatIST(recon.checkedAt)}</p>
                </div>
              </div>
            ) : null}
          </CardContent>
        </Card>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <Card className="lg:col-span-7">
            <CardHeader>
              <CardTitle>14-Day Platform Transaction Volume</CardTitle>
            </CardHeader>
            <CardContent>
              {dashboardQuery.isLoading ? (
                <Skeleton className="h-64 w-full" />
              ) : (
                <div className="h-64 w-full">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={dash?.dailyVolumeSeries ?? []} margin={{ top: 8, right: 8, left: 0, bottom: 0 }}>
                      <CartesianGrid stroke="#DDE1E6" vertical={false} />
                      <XAxis
                        dataKey="date"
                        tickFormatter={(d: string) => d.slice(5)}
                        tick={{ fill: '#4A5868', fontSize: 11 }}
                        axisLine={{ stroke: '#DDE1E6' }}
                        tickLine={false}
                      />
                      <YAxis
                        tickFormatter={formatCompactINR}
                        tick={{ fill: '#4A5868', fontSize: 11 }}
                        axisLine={false}
                        tickLine={false}
                        width={56}
                      />
                      <Tooltip
                        formatter={(value) => formatINR(Number(value ?? 0))}
                        contentStyle={{
                          border: '1px solid #DDE1E6',
                          borderRadius: '4px',
                          backgroundColor: '#FFFFFF',
                          fontSize: '12px',
                        }}
                      />
                      <Bar dataKey="deposits" name="Deposits" fill="#1F7A4D" radius={[2, 2, 0, 0]} />
                      <Bar dataKey="transfers" name="Transfers" fill="#2F5DA8" radius={[2, 2, 0, 0]} />
                      <Bar dataKey="withdrawals" name="Withdrawals" fill="#A8895A" radius={[2, 2, 0, 0]} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>

          <Card className="lg:col-span-5">
            <CardHeader className="flex flex-row items-center justify-between gap-2">
              <CardTitle>Financial Summary Report</CardTitle>
              <Button size="sm" variant="secondary" onClick={() => void handleDownloadCsv()}>
                <IconDownload size={15} stroke={1.6} />
                Export CSV
              </Button>
            </CardHeader>
            <CardContent className="space-y-4">
              <div className="grid grid-cols-2 gap-3">
                <Input
                  label="From Date"
                  type="date"
                  value={reportFrom}
                  onChange={(e) => setReportFrom(e.target.value)}
                />
                <Input
                  label="To Date"
                  type="date"
                  value={reportTo}
                  onChange={(e) => setReportTo(e.target.value)}
                />
              </div>

              {summary && (
                <div className="grid grid-cols-2 gap-3 rounded border border-rule bg-paper p-3 text-xs">
                  <div>
                    <p className="uppercase tracking-wider text-ink-600">Net Cash Flow</p>
                    <p className="mt-0.5 text-sm font-semibold text-ink-900 tabular-nums">
                      {formatINR(summary.netCashFlow)}
                    </p>
                  </div>
                  <div>
                    <p className="uppercase tracking-wider text-ink-600">Failed Txns</p>
                    <p className="mt-0.5 text-sm font-semibold text-ink-900 tabular-nums">
                      {summary.totalFailedTransactions}
                    </p>
                  </div>
                </div>
              )}

              <DataTable
                columns={breakdownColumns}
                rows={summary?.breakdownByType ?? []}
                getRowKey={(row) => row.transactionType}
                loading={reportQuery.isLoading}
                emptyMessage="No transactions recorded in selected window."
              />
            </CardContent>
          </Card>
        </div>

        <Card>
          <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <IconAlertTriangle size={18} stroke={1.6} className="text-status-warning" />
              <CardTitle>Simulated Fraud Alerts Queue</CardTitle>
            </div>
            <div className="w-48">
              <Select
                label="Filter Status"
                value={alertFilter}
                onValueChange={(val) => {
                  setAlertFilter(val)
                  setAlertPage(0)
                }}
                options={[
                  { value: 'OPEN', label: 'Open Only' },
                  { value: 'UNDER_REVIEW', label: 'Under Review' },
                  { value: 'CONFIRMED_FRAUD', label: 'Confirmed Fraud' },
                  { value: 'DISMISSED', label: 'Dismissed' },
                  { value: 'ALL', label: 'All Alerts' },
                ]}
              />
            </div>
          </CardHeader>
          <CardContent>
            <DataTable
              columns={fraudColumns}
              rows={fraudAlertsQuery.data?.content ?? []}
              getRowKey={(row) => row.publicId}
              loading={fraudAlertsQuery.isLoading}
              emptyMessage="No fraud alerts match this filter."
            />
            {fraudAlertsQuery.data && fraudAlertsQuery.data.totalPages > 1 && (
              <div className="mt-4 flex items-center justify-between text-xs text-ink-600">
                <span>
                  Page {fraudAlertsQuery.data.number + 1} of {fraudAlertsQuery.data.totalPages}
                </span>
                <div className="flex gap-2">
                  <Button
                    size="sm"
                    variant="secondary"
                    disabled={alertPage === 0}
                    onClick={() => setAlertPage((p) => Math.max(0, p - 1))}
                  >
                    Previous
                  </Button>
                  <Button
                    size="sm"
                    variant="secondary"
                    disabled={alertPage + 1 >= fraudAlertsQuery.data.totalPages}
                    onClick={() => setAlertPage((p) => p + 1)}
                  >
                    Next
                  </Button>
                </div>
              </div>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <IconSettings size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Bank Policy & System Settings</CardTitle>
            </div>
            <span className="text-xs text-ink-600">
              Every modification is recorded with previous &amp; new values in Audit Logs.
            </span>
          </CardHeader>
          <CardContent className="space-y-4">
            {settingsError && (
              <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
                {settingsError}
              </p>
            )}

            {settingsQuery.isLoading ? (
              <Skeleton className="h-40 w-full" />
            ) : (
              <div className="divide-y divide-rule border border-rule rounded">
                {(settingsQuery.data ?? []).map((setting) => {
                  const val = draftSettings[setting.settingKey] ?? setting.settingValue
                  return (
                    <div
                      key={setting.settingKey}
                      className="grid grid-cols-1 gap-3 p-4 md:grid-cols-12 md:items-center"
                    >
                      <div className="md:col-span-6">
                        <p className="font-mono text-xs font-medium text-navy-900">{setting.settingKey}</p>
                        <p className="mt-0.5 text-xs text-ink-600">
                          {setting.description ?? 'Configurable bank policy parameter'}
                        </p>
                        <p className="mt-0.5 text-[11px] text-ink-400">
                          Last updated by {setting.updatedByEmail} · {formatIST(setting.updatedAt)}
                        </p>
                      </div>
                      <div className="md:col-span-6">
                        <Input
                          label="Value"
                          value={val}
                          onChange={(e) =>
                            setDraftSettings((prev) => ({
                              ...prev,
                              [setting.settingKey]: e.target.value,
                            }))
                          }
                        />
                      </div>
                    </div>
                  )
                })}
              </div>
            )}

            <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
              <div className="flex-1">
                <Input
                  label="Change Reason (recorded in Audit Log)"
                  placeholder="e.g., Quarterly limit review"
                  value={settingsReason}
                  onChange={(e) => setSettingsReason(e.target.value)}
                />
              </div>
              <Button
                variant="primary"
                disabled={!hasUnsavedSettingChanges}
                loading={settingsMutation.isPending}
                onClick={() => settingsMutation.mutate()}
              >
                Save Changed Settings
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>

      <Modal
        open={reviewingAlert !== null}
        onOpenChange={(open) => {
          if (!open) setReviewingAlert(null)
        }}
        title="Review Fraud Alert"
        description={reviewingAlert ? `Rule: ${reviewingAlert.ruleTriggered} (Risk ${reviewingAlert.riskScore}/100)` : ''}
      >
        <form onSubmit={handleReviewSubmit} className="space-y-4">
          {reviewError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {reviewError}
            </p>
          )}
          <Select
            label="Disposition"
            value={reviewStatus}
            onValueChange={(val) =>
              setReviewStatus(val as 'UNDER_REVIEW' | 'CONFIRMED_FRAUD' | 'DISMISSED')
            }
            options={[
              { value: 'UNDER_REVIEW', label: 'Under Review' },
              { value: 'CONFIRMED_FRAUD', label: 'Confirmed Fraud' },
              { value: 'DISMISSED', label: 'Dismissed (False Positive)' },
            ]}
          />
          <Input
            label="Review Note"
            placeholder="Document investigation findings"
            value={reviewNote}
            onChange={(e) => setReviewNote(e.target.value)}
            required
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setReviewingAlert(null)}>
              Cancel
            </Button>
            <Button type="submit" loading={reviewMutation.isPending}>
              Save Review Decision
            </Button>
          </div>
        </form>
      </Modal>
    </AppShell>
  )
}
