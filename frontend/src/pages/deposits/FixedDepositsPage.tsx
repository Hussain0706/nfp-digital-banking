import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconCertificate, IconLockCheck } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import {
  closeFixedDeposit,
  fetchFixedDeposits,
  openFixedDeposit,
  type FixedDepositItem,
  type FixedDepositStatus,
} from '../../api/deposits'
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
  StatTile,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { formatINR } from '../../utils/formatters'
import { amountToIndianWords } from '../../utils/indianWords'

function rateForTenure(months: number): number {
  if (months < 6) return 6.25
  if (months < 12) return 6.75
  if (months < 24) return 7.25
  return 7.5
}

function fdStatusTone(status: FixedDepositStatus): 'success' | 'info' | 'warning' {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'MATURED':
      return 'info'
    case 'CLOSED_EARLY':
      return 'warning'
  }
}

export function FixedDepositsPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [sourceAccountId, setSourceAccountId] = useState('')
  const [principalAmount, setPrincipalAmount] = useState('25000.00')
  const [tenureMonths, setTenureMonths] = useState('12')
  const [pin, setPin] = useState('')
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())
  const [formError, setFormError] = useState<string | null>(null)
  const [page, setPage] = useState(0)

  const [closingTarget, setClosingTarget] = useState<FixedDepositItem | null>(null)

  const accountsQuery = useQuery({
    queryKey: ['my-accounts'],
    queryFn: fetchMyAccounts,
  })

  const depositsQuery = useQuery({
    queryKey: ['fixed-deposits', page],
    queryFn: () => fetchFixedDeposits(page, 12),
  })

  const activeAccounts = (accountsQuery.data ?? []).filter((a) => a.status === 'ACTIVE')
  const selectedAccountId = sourceAccountId || activeAccounts[0]?.publicId || ''

  const numericPrincipal = Number.parseFloat(principalAmount)
  const numericTenure = Number.parseInt(tenureMonths, 10) || 12
  const rate = rateForTenure(numericTenure)
  const validPreview = Number.isFinite(numericPrincipal) && numericPrincipal >= 1000
  const projectedInterest = validPreview ? (numericPrincipal * (rate / 100) * numericTenure) / 12 : 0
  const projectedMaturity = validPreview ? numericPrincipal + projectedInterest : 0

  const openMutation = useMutation({
    mutationFn: () =>
      openFixedDeposit({
        sourceAccountPublicId: selectedAccountId,
        principalAmount: principalAmount.trim(),
        tenureMonths: numericTenure,
        pin: pin.trim(),
        idempotencyKey,
      }),
    onSuccess: (created) => {
      setPin('')
      setFormError(null)
      setIdempotencyKey(crypto.randomUUID())
      void queryClient.invalidateQueries({ queryKey: ['fixed-deposits'] })
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      pushToast({
        tone: 'success',
        title: 'Fixed deposit opened',
        description: `${created.depositNumber} booked for ${formatINR(created.principalAmount)} @ ${created.interestRate}% p.a.`,
      })
    },
    onError: (err) => {
      setFormError(extractApiError(err).message)
    },
  })

  const closeMutation = useMutation({
    mutationFn: (publicId: string) => closeFixedDeposit(publicId),
    onSuccess: (settled) => {
      setClosingTarget(null)
      void queryClient.invalidateQueries({ queryKey: ['fixed-deposits'] })
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      pushToast({
        tone: 'success',
        title: settled.status === 'MATURED' ? 'Fixed deposit matured' : 'Fixed deposit closed early',
        description: `Credited ${formatINR(settled.principalAmount)} principal + ${formatINR(settled.accruedInterest)} interest.`,
      })
    },
    onError: (err) => {
      setClosingTarget(null)
      pushToast({
        tone: 'danger',
        title: 'Closure failed',
        description: extractApiError(err).message,
      })
    },
  })

  function handleSubmit(e: FormEvent) {
    e.preventDefault()
    if (!selectedAccountId) {
      setFormError('An active savings account is required.')
      return
    }
    if (!validPreview) {
      setFormError('Minimum principal for a fixed deposit is ₹1,000.00.')
      return
    }
    openMutation.mutate()
  }

  const allRows = depositsQuery.data?.content ?? []
  const activePrincipalTotal = allRows
    .filter((fd) => fd.status === 'ACTIVE')
    .reduce((acc, fd) => acc + Number.parseFloat(fd.principalAmount), 0)
  const activeAccruedTotal = allRows
    .filter((fd) => fd.status === 'ACTIVE')
    .reduce((acc, fd) => acc + Number.parseFloat(fd.accruedInterest), 0)

  const columns: DataColumn<FixedDepositItem>[] = [
    {
      key: 'number',
      header: 'Deposit / Account',
      render: (row) => (
        <div>
          <p className="font-mono text-xs font-medium text-navy-900">{row.depositNumber}</p>
          <p className="text-xs text-ink-600">Linked: {row.sourceAccountNumberMasked}</p>
        </div>
      ),
    },
    {
      key: 'terms',
      header: 'Tenure & Rate',
      render: (row) => (
        <div>
          <p className="text-sm font-medium text-ink-900">
            {row.tenureMonths} months · {row.interestRate}% p.a.
          </p>
          <p className="text-xs text-ink-600">Matures: {row.maturityDate}</p>
        </div>
      ),
    },
    {
      key: 'principal',
      header: 'Principal',
      align: 'right',
      render: (row) => <MoneyText amount={row.principalAmount} className="text-sm font-medium text-ink-900" />,
    },
    {
      key: 'accrued',
      header: 'Accrued / Maturity',
      align: 'right',
      render: (row) => (
        <div>
          <p className="text-xs text-status-success tabular-nums">+{formatINR(row.accruedInterest)}</p>
          <p className="text-xs text-ink-600 tabular-nums">Maturity: {formatINR(row.maturityAmount)}</p>
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) => <Badge tone={fdStatusTone(row.status)}>{row.status.replace('_', ' ')}</Badge>,
    },
    {
      key: 'action',
      header: 'Action',
      align: 'right',
      render: (row) =>
        row.status === 'ACTIVE' ? (
          <Button size="sm" variant="secondary" onClick={() => setClosingTarget(row)}>
            Close / Withdraw
          </Button>
        ) : (
          <span className="font-mono text-[11px] text-ink-400">
            {row.payoutTxReference ?? 'Settled'}
          </span>
        ),
    },
  ]

  return (
    <AppShell breadcrumb="Fixed Deposits">
      <div className="space-y-6">
        <div>
          <h2 className="font-serif text-xl font-semibold text-navy-900">
            Term &amp; Fixed Deposits
          </h2>
          <p className="text-sm text-ink-600">
            Book ring-fenced INR fixed deposits with automated daily interest accrual and instant liquidity on closure.
          </p>
        </div>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
          <StatTile
            label="Active FD Principal"
            value={formatINR(activePrincipalTotal)}
            note={`${allRows.filter((f) => f.status === 'ACTIVE').length} active deposit(s)`}
            loading={depositsQuery.isLoading}
          />
          <StatTile
            label="Accrued Interest (Active)"
            value={formatINR(activeAccruedTotal)}
            note="Daily accrual at 00:05 IST"
            loading={depositsQuery.isLoading}
          />
          <StatTile
            label="Rate Card Range"
            value="6.25% – 7.50%"
            note="1% annualized penalty applies on premature break"
          />
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <Card className="lg:col-span-5">
            <CardHeader className="flex flex-row items-center gap-2">
              <IconCertificate size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Book Fixed Deposit</CardTitle>
            </CardHeader>
            <CardContent>
              <form onSubmit={handleSubmit} className="space-y-4">
                {formError && (
                  <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
                    {formError}
                  </p>
                )}

                <Select
                  label="Debit From Savings Account"
                  value={selectedAccountId}
                  onValueChange={setSourceAccountId}
                  options={
                    activeAccounts.length > 0
                      ? activeAccounts.map((a) => ({
                          value: a.publicId,
                          label: `${a.accountNumberMasked} (${formatINR(a.balance)})`,
                        }))
                      : [{ value: 'NONE', label: 'No active savings account' }]
                  }
                  disabled={activeAccounts.length === 0}
                />

                <Input
                  label="Principal Amount (Min ₹1,000.00)"
                  value={principalAmount}
                  onChange={(e) => setPrincipalAmount(e.target.value)}
                  required
                />
                {principalAmount && (
                  <p className="text-xs text-ink-600">{amountToIndianWords(principalAmount)}</p>
                )}

                <Select
                  label="Deposit Tenure"
                  value={tenureMonths}
                  onValueChange={setTenureMonths}
                  options={[
                    { value: '3', label: '3 Months — 6.25% p.a.' },
                    { value: '6', label: '6 Months — 6.75% p.a.' },
                    { value: '12', label: '12 Months — 7.25% p.a.' },
                    { value: '24', label: '24 Months — 7.50% p.a.' },
                    { value: '36', label: '36 Months — 7.50% p.a.' },
                  ]}
                />

                <div className="rounded border border-rule bg-paper p-3 text-xs space-y-1">
                  <div className="flex justify-between">
                    <span className="text-ink-600">Applicable Interest Rate</span>
                    <span className="font-medium text-navy-900">{rate.toFixed(2)}% p.a.</span>
                  </div>
                  <div className="flex justify-between">
                    <span className="text-ink-600">Projected Interest</span>
                    <span className="font-medium text-status-success tabular-nums">
                      {formatINR(projectedInterest)}
                    </span>
                  </div>
                  <div className="flex justify-between border-t border-rule pt-1 font-medium text-ink-900">
                    <span>Projected Maturity Value</span>
                    <span className="tabular-nums">{formatINR(projectedMaturity)}</span>
                  </div>
                </div>

                <Input
                  label="Authorize with Transaction PIN"
                  type="password"
                  inputMode="numeric"
                  placeholder="4 or 6 digit PIN"
                  value={pin}
                  onChange={(e) => setPin(e.target.value)}
                  required
                />

                <Button
                  type="submit"
                  className="w-full"
                  loading={openMutation.isPending}
                  disabled={activeAccounts.length === 0}
                >
                  <IconLockCheck size={16} stroke={1.6} />
                  Confirm &amp; Book Fixed Deposit
                </Button>
              </form>
            </CardContent>
          </Card>

          <Card className="lg:col-span-7">
            <CardHeader>
              <CardTitle>Your Fixed Deposit Portfolio</CardTitle>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={columns}
                rows={allRows}
                getRowKey={(row) => row.publicId}
                loading={depositsQuery.isLoading}
                emptyMessage="No fixed deposits booked yet."
              />
              {depositsQuery.data && depositsQuery.data.totalPages > 1 && (
                <div className="mt-4 flex items-center justify-between text-xs text-ink-600">
                  <span>
                    Page {depositsQuery.data.number + 1} of {depositsQuery.data.totalPages}
                  </span>
                  <div className="flex gap-2">
                    <Button
                      size="sm"
                      variant="secondary"
                      disabled={page === 0}
                      onClick={() => setPage((p) => Math.max(0, p - 1))}
                    >
                      Previous
                    </Button>
                    <Button
                      size="sm"
                      variant="secondary"
                      disabled={page + 1 >= depositsQuery.data.totalPages}
                      onClick={() => setPage((p) => p + 1)}
                    >
                      Next
                    </Button>
                  </div>
                </div>
              )}
            </CardContent>
          </Card>
        </div>
      </div>

      <Modal
        open={closingTarget !== null}
        onOpenChange={(open) => {
          if (!open) setClosingTarget(null)
        }}
        title="Withdraw Fixed Deposit"
        description={closingTarget ? `${closingTarget.depositNumber} (${formatINR(closingTarget.principalAmount)})` : ''}
      >
        <div className="space-y-4">
          <p className="text-sm text-ink-600">
            Closing before {closingTarget?.maturityDate} applies a 1.00% annualized premature interest penalty on accrued interest to date. Principal and net interest will be credited immediately to {closingTarget?.sourceAccountNumberMasked}.
          </p>
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setClosingTarget(null)}>
              Keep Active
            </Button>
            <Button
              variant="danger"
              loading={closeMutation.isPending}
              onClick={() => closingTarget && closeMutation.mutate(closingTarget.publicId)}
            >
              Confirm Withdrawal
            </Button>
          </div>
        </div>
      </Modal>
    </AppShell>
  )
}
