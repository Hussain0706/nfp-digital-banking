import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { IconFileDownload } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import {
  downloadStatementPdf,
  fetchStatementSummary,
  type StatementLineItem,
} from '../../api/transactions'
import { AppShell } from '../../components/layout/AppShell'
import {
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  DataTable,
  Input,
  MoneyText,
  Select,
  Skeleton,
  StatTile,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { formatINR, formatIST } from '../../utils/formatters'

function toIsoDate(date: Date): string {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

export function StatementsPage() {
  const { pushToast } = useToast()

  const today = new Date()
  const firstOfMonth = new Date(today.getFullYear(), today.getMonth(), 1)

  const [accountPublicId, setAccountPublicId] = useState('')
  const [fromDate, setFromDate] = useState(() => toIsoDate(firstOfMonth))
  const [toDate, setToDate] = useState(() => toIsoDate(today))
  const [downloading, setDownloading] = useState(false)

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: fetchMyAccounts,
  })

  useEffect(() => {
    const accounts = accountsQuery.data ?? []
    if (!accountPublicId && accounts.length > 0) {
      setAccountPublicId(accounts[0].publicId)
    }
  }, [accountPublicId, accountsQuery.data])

  const summaryQuery = useQuery({
    queryKey: ['statement-summary', accountPublicId, fromDate, toDate],
    queryFn: () =>
      fetchStatementSummary({
        accountPublicId: accountPublicId || undefined,
        fromDate,
        toDate,
      }),
    enabled: Boolean(accountPublicId) && Boolean(fromDate) && Boolean(toDate),
  })

  function applyPreset(kind: 'thisMonth' | 'lastMonth' | 'last90') {
    const now = new Date()
    if (kind === 'thisMonth') {
      setFromDate(toIsoDate(new Date(now.getFullYear(), now.getMonth(), 1)))
      setToDate(toIsoDate(now))
    } else if (kind === 'lastMonth') {
      const start = new Date(now.getFullYear(), now.getMonth() - 1, 1)
      const end = new Date(now.getFullYear(), now.getMonth(), 0)
      setFromDate(toIsoDate(start))
      setToDate(toIsoDate(end))
    } else {
      const start = new Date(now.getTime() - 89 * 24 * 60 * 60 * 1000)
      setFromDate(toIsoDate(start))
      setToDate(toIsoDate(now))
    }
  }

  async function handleDownloadPdf() {
    setDownloading(true)
    try {
      await downloadStatementPdf({
        accountPublicId: accountPublicId || undefined,
        fromDate,
        toDate,
      })
      pushToast({
        tone: 'success',
        title: 'Statement downloaded',
        description: `PDF statement (${fromDate} to ${toDate}) saved.`,
      })
    } catch (err) {
      const apiErr = extractApiError(err)
      pushToast({
        tone: 'danger',
        title: 'Statement failed',
        description: apiErr.message,
      })
    } finally {
      setDownloading(false)
    }
  }

  const columns: DataColumn<StatementLineItem>[] = [
    {
      key: 'createdAt',
      header: 'Date (IST)',
      render: (r) => <span className="text-xs text-ink-600">{formatIST(r.createdAt)}</span>,
    },
    {
      key: 'reference',
      header: 'Reference',
      render: (r) => <span className="font-mono text-xs text-ink-900">{r.reference}</span>,
    },
    {
      key: 'description',
      header: 'Particulars',
      render: (r) => (
        <div>
          <p className="text-sm text-ink-900">{r.description}</p>
          <p className="text-xs text-ink-600">{r.counterpartyMasked}</p>
        </div>
      ),
    },
    {
      key: 'debit',
      header: 'Debit',
      align: 'right',
      render: (r) =>
        r.debitAmount ? (
          <MoneyText amount={r.debitAmount} kind="debit" />
        ) : (
          <span className="text-xs text-ink-400">—</span>
        ),
    },
    {
      key: 'credit',
      header: 'Credit',
      align: 'right',
      render: (r) =>
        r.creditAmount ? (
          <MoneyText amount={r.creditAmount} kind="credit" />
        ) : (
          <span className="text-xs text-ink-400">—</span>
        ),
    },
    {
      key: 'balanceAfter',
      header: 'Running Balance',
      align: 'right',
      render: (r) => <MoneyText amount={r.balanceAfter} kind="neutral" />,
    },
  ]

  const summary = summaryQuery.data

  return (
    <AppShell breadcrumb="Statements">
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-label uppercase text-ink-600">Account Statements</p>
            <h1 className="font-serif text-3xl text-navy-900 mt-1">Statements &amp; PDF exports</h1>
            <p className="text-sm text-ink-600 mt-1">
              Preview opening and closing balances alongside chronological running-balance entries before downloading your official PDF statement.
            </p>
          </div>
          <Button
            type="button"
            variant="primary"
            disabled={!summary || downloading}
            loading={downloading}
            onClick={() => void handleDownloadPdf()}
          >
            <IconFileDownload size={16} stroke={1.5} />
            Download PDF statement
          </Button>
        </div>

        {/* Period & Account Selector */}
        <Card>
          <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-3">
            <CardTitle>Statement Period</CardTitle>
            <div className="flex flex-wrap items-center gap-2">
              <Button type="button" size="sm" variant="secondary" onClick={() => applyPreset('thisMonth')}>
                This month
              </Button>
              <Button type="button" size="sm" variant="secondary" onClick={() => applyPreset('lastMonth')}>
                Last month
              </Button>
              <Button type="button" size="sm" variant="secondary" onClick={() => applyPreset('last90')}>
                Last 90 days
              </Button>
            </div>
          </CardHeader>
          <CardContent>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
              {accountsQuery.isLoading ? (
                <Skeleton className="h-10 w-full" />
              ) : (
                <Select
                  label="Account"
                  value={accountPublicId}
                  onValueChange={setAccountPublicId}
                  options={(accountsQuery.data ?? []).map((a) => ({
                    value: a.publicId,
                    label: `${a.accountNumberMasked} — ${a.branchName}`,
                  }))}
                />
              )}
              <Input
                label="From date (IST)"
                type="date"
                value={fromDate}
                onChange={(e) => setFromDate(e.target.value)}
              />
              <Input
                label="To date (IST)"
                type="date"
                value={toDate}
                onChange={(e) => setToDate(e.target.value)}
              />
            </div>
          </CardContent>
        </Card>

        {summaryQuery.isError && (
          <div className="p-4 bg-white border border-status-danger rounded-card text-sm text-status-danger">
            {extractApiError(summaryQuery.error).message}
          </div>
        )}

        {/* Balance Summary Strip */}
        {summaryQuery.isLoading ? (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-24 w-full" />
            <Skeleton className="h-24 w-full" />
          </div>
        ) : summary ? (
          <>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <StatTile
                label="Opening Balance"
                value={formatINR(summary.openingBalance)}
                note={`As of ${summary.fromDate}`}
              />
              <StatTile
                label="Total Credits"
                value={formatINR(summary.totalCredits)}
                note="Deposits & incoming transfers"
              />
              <StatTile
                label="Total Debits"
                value={formatINR(summary.totalDebits)}
                note="Withdrawals & outgoing transfers"
              />
              <StatTile
                label="Closing Balance"
                value={formatINR(summary.closingBalance)}
                note={`As of ${summary.toDate}`}
              />
            </div>

            <Card>
              <CardHeader className="flex flex-row items-center justify-between gap-4">
                <div>
                  <CardTitle>Statement Preview ({summary.entryCount} entries)</CardTitle>
                  <p className="text-xs text-ink-600 mt-1">
                    {summary.accountHolderName} · {summary.accountNumberMasked} · {summary.ifscCode}
                  </p>
                </div>
              </CardHeader>
              <CardContent>
                <DataTable<StatementLineItem>
                  columns={columns}
                  rows={summary.lines}
                  getRowKey={(r) => `${r.reference}-${r.direction}-${r.createdAt}`}
                  emptyMessage="No ledger entries posted during this period."
                />
              </CardContent>
            </Card>
          </>
        ) : null}
      </div>
    </AppShell>
  )
}
