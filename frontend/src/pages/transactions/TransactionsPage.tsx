import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { IconFileDownload, IconFilterOff, IconSearch } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import type { TransactionSummary } from '../../api/dashboard'
import {
  downloadReceiptPdf,
  fetchTransactionDetail,
  searchTransactions,
  type TransactionStatusFilter,
  type TransactionTypeFilter,
} from '../../api/transactions'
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
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { formatINR, formatIST } from '../../utils/formatters'

const TYPE_OPTIONS = [
  { value: 'ALL', label: 'All types' },
  { value: 'INTERNAL_TRANSFER', label: 'Internal transfer' },
  { value: 'DEPOSIT', label: 'Demo deposit' },
  { value: 'WITHDRAWAL', label: 'Demo withdrawal' },
  { value: 'REVERSAL', label: 'Reversal' },
]

const STATUS_OPTIONS = [
  { value: 'ALL', label: 'All statuses' },
  { value: 'COMPLETED', label: 'Completed' },
  { value: 'FAILED', label: 'Failed' },
  { value: 'PENDING', label: 'Pending' },
  { value: 'REVERSED', label: 'Reversed' },
]

function txStatusTone(status: TransactionSummary['status']): BadgeTone {
  switch (status) {
    case 'COMPLETED':
      return 'success'
    case 'PENDING':
    case 'SCHEDULED':
      return 'warning'
    case 'FAILED':
      return 'danger'
    case 'REVERSED':
      return 'neutral'
  }
}

export function TransactionsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { pushToast } = useToast()

  const [queryText, setQueryText] = useState(() => searchParams.get('reference') ?? '')
  const [accountPublicId, setAccountPublicId] = useState('ALL')
  const [typeFilter, setTypeFilter] = useState('ALL')
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [minAmount, setMinAmount] = useState('')
  const [maxAmount, setMaxAmount] = useState('')
  const [page, setPage] = useState(0)
  const [selectedRef, setSelectedRef] = useState<string | null>(null)
  const [downloadingRef, setDownloadingRef] = useState<string | null>(null)

  useEffect(() => {
    const paramRef = searchParams.get('reference')
    if (paramRef !== null) {
      setQueryText(paramRef)
      setPage(0)
    }
  }, [searchParams])

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: fetchMyAccounts,
  })

  const searchQuery = useQuery({
    queryKey: [
      'transactions-search',
      queryText,
      accountPublicId,
      typeFilter,
      statusFilter,
      fromDate,
      toDate,
      minAmount,
      maxAmount,
      page,
    ],
    queryFn: () =>
      searchTransactions({
        query: queryText,
        accountPublicId: accountPublicId === 'ALL' ? undefined : accountPublicId,
        type: (typeFilter === 'ALL' ? '' : typeFilter) as TransactionTypeFilter,
        status: (statusFilter === 'ALL' ? '' : statusFilter) as TransactionStatusFilter,
        fromDate: fromDate || undefined,
        toDate: toDate || undefined,
        minAmount: minAmount || undefined,
        maxAmount: maxAmount || undefined,
        page,
        size: 12,
      }),
  })

  const detailQuery = useQuery({
    queryKey: ['transaction-detail', selectedRef],
    queryFn: () => fetchTransactionDetail(selectedRef!),
    enabled: Boolean(selectedRef),
  })

  function resetFilters() {
    setQueryText('')
    setAccountPublicId('ALL')
    setTypeFilter('ALL')
    setStatusFilter('ALL')
    setFromDate('')
    setToDate('')
    setMinAmount('')
    setMaxAmount('')
    setPage(0)
    setSearchParams({})
  }

  async function handleReceiptDownload(reference: string) {
    setDownloadingRef(reference)
    try {
      await downloadReceiptPdf(reference)
      pushToast({
        tone: 'success',
        title: 'Receipt downloaded',
        description: `PDF receipt for ${reference} saved.`,
      })
    } catch (err) {
      const apiErr = extractApiError(err)
      pushToast({
        tone: 'danger',
        title: 'Download failed',
        description: apiErr.message,
      })
    } finally {
      setDownloadingRef(null)
    }
  }

  const columns: DataColumn<TransactionSummary>[] = [
    {
      key: 'createdAt',
      header: 'Date (IST)',
      render: (r) => <span className="text-xs text-ink-600">{formatIST(r.createdAt)}</span>,
    },
    {
      key: 'description',
      header: 'Description & Counterparty',
      render: (r) => (
        <div>
          <p className="text-sm font-medium text-ink-900">{r.description}</p>
          <p className="text-xs text-ink-600">
            {r.transactionType.replace('_', ' ')} · {r.counterpartyMasked}
          </p>
        </div>
      ),
    },
    {
      key: 'reference',
      header: 'Reference',
      render: (r) => <span className="font-mono text-xs text-ink-900">{r.reference}</span>,
    },
    {
      key: 'status',
      header: 'Status',
      render: (r) => <Badge tone={txStatusTone(r.status)}>{r.status}</Badge>,
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      render: (r) => (
        <MoneyText amount={r.amount} kind={r.direction === 'DEBIT' ? 'debit' : 'credit'} showTag />
      ),
    },
    {
      key: 'balanceAfter',
      header: 'Balance After',
      align: 'right',
      render: (r) =>
        r.balanceAfter ? (
          <MoneyText amount={r.balanceAfter} kind="neutral" />
        ) : (
          <span className="text-xs text-ink-400">—</span>
        ),
    },
  ]

  const rows: TransactionSummary[] = searchQuery.data?.content ?? []

  return (
    <AppShell breadcrumb="Transactions">
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-label uppercase text-ink-600">Ledger Activity</p>
            <h1 className="font-serif text-3xl text-navy-900 mt-1">Transaction history</h1>
            <p className="text-sm text-ink-600 mt-1">
              Search by reference or remarks, filter across dates and amounts, and inspect official PDF receipts.
            </p>
          </div>
        </div>

        {/* Search & Filters Card */}
        <Card>
          <CardHeader className="flex flex-row items-center justify-between gap-4">
            <CardTitle>Search &amp; Filters</CardTitle>
            <Button type="button" variant="ghost" size="sm" onClick={resetFilters}>
              <IconFilterOff size={15} stroke={1.5} />
              Clear filters
            </Button>
          </CardHeader>
          <CardContent>
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4">
              <div className="lg:col-span-2">
                <Input
                  label="Search reference or description"
                  value={queryText}
                  onChange={(e) => {
                    setQueryText(e.target.value)
                    setPage(0)
                  }}
                  placeholder="TXN-20261205-... or Rent"
                />
              </div>
              <Select
                label="Account"
                value={accountPublicId}
                onValueChange={(v) => {
                  setAccountPublicId(v)
                  setPage(0)
                }}
                options={[
                  { value: 'ALL', label: 'All my accounts' },
                  ...(accountsQuery.data ?? []).map((a) => ({
                    value: a.publicId,
                    label: `${a.accountNumberMasked} (${a.status})`,
                  })),
                ]}
              />
              <Select
                label="Type"
                value={typeFilter}
                onValueChange={(v) => {
                  setTypeFilter(v)
                  setPage(0)
                }}
                options={TYPE_OPTIONS}
              />
              <Select
                label="Status"
                value={statusFilter}
                onValueChange={(v) => {
                  setStatusFilter(v)
                  setPage(0)
                }}
                options={STATUS_OPTIONS}
              />
              <Input
                label="From date (IST)"
                type="date"
                value={fromDate}
                onChange={(e) => {
                  setFromDate(e.target.value)
                  setPage(0)
                }}
              />
              <Input
                label="To date (IST)"
                type="date"
                value={toDate}
                onChange={(e) => {
                  setToDate(e.target.value)
                  setPage(0)
                }}
              />
              <div className="grid grid-cols-2 gap-2">
                <Input
                  label="Min (₹)"
                  inputMode="decimal"
                  value={minAmount}
                  onChange={(e) => {
                    setMinAmount(e.target.value)
                    setPage(0)
                  }}
                  placeholder="0"
                />
                <Input
                  label="Max (₹)"
                  inputMode="decimal"
                  value={maxAmount}
                  onChange={(e) => {
                    setMaxAmount(e.target.value)
                    setPage(0)
                  }}
                  placeholder="100000"
                />
              </div>
            </div>
          </CardContent>
        </Card>

        {searchQuery.isError && (
          <div className="p-4 bg-white border border-status-danger rounded-card text-sm text-status-danger">
            {extractApiError(searchQuery.error).message}
          </div>
        )}

        {/* Paginated Results */}
        <Card>
          <CardHeader className="flex flex-row items-center justify-between gap-4">
            <div className="flex items-center gap-2">
              <IconSearch size={16} stroke={1.5} className="text-ink-600" aria-hidden="true" />
              <CardTitle>
                Results{' '}
                {searchQuery.data ? `(${searchQuery.data.totalElements})` : ''}
              </CardTitle>
            </div>
            {searchQuery.data && searchQuery.data.totalPages > 1 && (
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <span className="text-xs text-ink-600 tabular-nums">
                  Page {page + 1} of {searchQuery.data.totalPages}
                </span>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={page + 1 >= searchQuery.data.totalPages}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            )}
          </CardHeader>
          <CardContent>
            <DataTable<TransactionSummary>
              columns={columns}
              rows={rows}
              getRowKey={(r) => r.publicId}
              loading={searchQuery.isLoading}
              selectedKey={
                rows.find((r) => r.reference === selectedRef)?.publicId
              }
              onRowClick={(r) => setSelectedRef(r.reference)}
              emptyMessage="No transactions match the selected filters."
              emptyAction={
                <Button type="button" variant="secondary" size="sm" onClick={resetFilters}>
                  Reset filters
                </Button>
              }
            />
            {rows.length > 0 && (
              <p className="text-xs text-ink-400 mt-3">
                Select any row to inspect double-entry ledger lines or download an official PDF receipt.
              </p>
            )}
          </CardContent>
        </Card>
      </div>

      {/* Transaction Detail Drawer/Modal */}
      <Modal
        open={Boolean(selectedRef)}
        onOpenChange={(open) => {
          if (!open) setSelectedRef(null)
        }}
        title={selectedRef ? `Transaction ${selectedRef}` : 'Transaction details'}
        description="Full verified ledger record and masked counterparty metadata."
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setSelectedRef(null)}>
              Close
            </Button>
            {selectedRef && (
              <Button
                type="button"
                variant="primary"
                loading={downloadingRef === selectedRef}
                onClick={() => void handleReceiptDownload(selectedRef)}
              >
                <IconFileDownload size={16} stroke={1.5} />
                Download PDF receipt
              </Button>
            )}
          </>
        }
      >
        {detailQuery.isLoading ? (
          <div className="space-y-2">
            <Skeleton className="h-6 w-2/3" />
            <Skeleton className="h-24 w-full" />
          </div>
        ) : detailQuery.data ? (
          <div className="space-y-4 text-sm">
            <div className="flex items-center justify-between p-3 bg-paper border border-rule rounded-control">
              <div>
                <p className="text-label uppercase text-ink-600">Amount ({detailQuery.data.direction})</p>
                <p className="font-serif text-2xl text-navy-900 tabular-nums mt-0.5">
                  {formatINR(detailQuery.data.amount)}
                </p>
              </div>
              <Badge tone={txStatusTone(detailQuery.data.status)}>
                {detailQuery.data.status}
              </Badge>
            </div>

            <dl className="grid grid-cols-2 gap-3 text-xs">
              <div>
                <dt className="text-ink-600">From</dt>
                <dd className="font-mono text-ink-900 mt-0.5">{detailQuery.data.fromAccountMasked}</dd>
              </div>
              <div>
                <dt className="text-ink-600">To</dt>
                <dd className="font-mono text-ink-900 mt-0.5">{detailQuery.data.toAccountMasked}</dd>
              </div>
              <div>
                <dt className="text-ink-600">Type &amp; Category</dt>
                <dd className="text-ink-900 mt-0.5">
                  {detailQuery.data.transactionType.replace('_', ' ')} · {detailQuery.data.category ?? 'General'}
                </dd>
              </div>
              <div>
                <dt className="text-ink-600">Timestamp (IST)</dt>
                <dd className="text-ink-900 mt-0.5">
                  {formatIST(detailQuery.data.completedAt ?? detailQuery.data.createdAt)}
                </dd>
              </div>
            </dl>

            {detailQuery.data.failureReason && (
              <div className="p-3 border border-status-danger rounded-control text-xs text-status-danger">
                Failure ({detailQuery.data.failureCode}): {detailQuery.data.failureReason}
              </div>
            )}

            {detailQuery.data.ledgerEntries.length > 0 && (
              <div className="border-t border-rule pt-3">
                <p className="text-label uppercase text-ink-600 mb-2">Double-Entry Ledger Lines</p>
                <div className="space-y-1.5 text-xs">
                  {detailQuery.data.ledgerEntries.map((line, idx) => (
                    <div
                      key={`${line.accountMasked}-${idx}`}
                      className="flex items-center justify-between py-1.5 px-2.5 bg-paper border border-rule rounded-control"
                    >
                      <span className="font-mono text-ink-900">
                        {line.entryType} · {line.accountMasked}
                      </span>
                      <span className="tabular-nums font-medium text-ink-900">
                        {formatINR(line.amount)}
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : (
          <p className="text-sm text-status-danger">Unable to load transaction details.</p>
        )}
      </Modal>
    </AppShell>
  )
}
