import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconCalendarRepeat, IconPlayerPause, IconPlayerPlay, IconTrash } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { fetchBeneficiaries } from '../../api/beneficiaries'
import { extractApiError } from '../../api/client'
import {
  cancelScheduledTransfer,
  createScheduledTransfer,
  fetchScheduledTransfers,
  pauseScheduledTransfer,
  resumeScheduledTransfer,
  type ScheduledFrequency,
  type ScheduledTransferItem,
  type ScheduledTransferStatus,
} from '../../api/scheduledTransfers'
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
  MoneyText,
  Select,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { formatINR, formatIST } from '../../utils/formatters'
import { amountToIndianWords } from '../../utils/indianWords'

function defaultNextHourLocalInput(): string {
  const dt = new Date(Date.now() + 60 * 60 * 1000)
  dt.setSeconds(0, 0)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())}T${pad(dt.getHours())}:${pad(dt.getMinutes())}`
}

function statusTone(status: ScheduledTransferStatus): 'success' | 'warning' | 'info' | 'neutral' | 'danger' {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'PAUSED':
      return 'warning'
    case 'COMPLETED':
      return 'info'
    case 'CANCELLED':
      return 'neutral'
    case 'FAILED':
      return 'danger'
  }
}

export function ScheduledTransfersPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [fromAccountId, setFromAccountId] = useState('')
  const [beneficiaryId, setBeneficiaryId] = useState('')
  const [amount, setAmount] = useState('')
  const [frequency, setFrequency] = useState<ScheduledFrequency>('MONTHLY')
  const [nextRunLocal, setNextRunLocal] = useState(() => defaultNextHourLocalInput())
  const [endDate, setEndDate] = useState('')
  const [description, setDescription] = useState('')
  const [category, setCategory] = useState('Scheduled')
  const [pin, setPin] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [page, setPage] = useState(0)

  const accountsQuery = useQuery({
    queryKey: ['my-accounts'],
    queryFn: fetchMyAccounts,
  })

  const beneficiariesQuery = useQuery({
    queryKey: ['beneficiaries'],
    queryFn: fetchBeneficiaries,
  })

  const scheduledQuery = useQuery({
    queryKey: ['scheduled-transfers', page],
    queryFn: () => fetchScheduledTransfers(page, 12),
  })

  const activeAccounts = (accountsQuery.data ?? []).filter((a) => a.status === 'ACTIVE')
  const activeBeneficiaries = (beneficiariesQuery.data ?? []).filter((b) => b.status === 'ACTIVE')
  const selectedAccountId = fromAccountId || activeAccounts[0]?.publicId || ''
  const selectedBeneficiaryId = beneficiaryId || activeBeneficiaries[0]?.publicId || ''

  const createMutation = useMutation({
    mutationFn: async () => {
      const nextRunIso = new Date(nextRunLocal).toISOString()
      return createScheduledTransfer({
        fromAccountPublicId: selectedAccountId,
        beneficiaryPublicId: selectedBeneficiaryId,
        amount: amount.trim(),
        frequency,
        nextRunAt: nextRunIso,
        endDate: frequency !== 'ONE_TIME' && endDate ? endDate : undefined,
        description: description.trim() || undefined,
        category: category.trim() || undefined,
        pin: pin.trim(),
      })
    },
    onSuccess: (created) => {
      setAmount('')
      setDescription('')
      setPin('')
      setFormError(null)
      void queryClient.invalidateQueries({ queryKey: ['scheduled-transfers'] })
      pushToast({
        tone: 'success',
        title: 'Standing instruction created',
        description: `${created.frequency} transfer of ${formatINR(created.amount)} to ${created.beneficiaryName} scheduled.`,
      })
    },
    onError: (err) => {
      setFormError(extractApiError(err).message)
    },
  })

  const pauseMutation = useMutation({
    mutationFn: pauseScheduledTransfer,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['scheduled-transfers'] })
      pushToast({ tone: 'info', title: 'Standing instruction paused' })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Pause failed', description: extractApiError(err).message })
    },
  })

  const resumeMutation = useMutation({
    mutationFn: resumeScheduledTransfer,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['scheduled-transfers'] })
      pushToast({ tone: 'success', title: 'Standing instruction resumed' })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Resume failed', description: extractApiError(err).message })
    },
  })

  const cancelMutation = useMutation({
    mutationFn: cancelScheduledTransfer,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['scheduled-transfers'] })
      pushToast({ tone: 'info', title: 'Standing instruction cancelled' })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Cancel failed', description: extractApiError(err).message })
    },
  })

  function handleSubmit(e: FormEvent) {
    e.preventDefault()
    if (!selectedAccountId) {
      setFormError('An active savings account is required.')
      return
    }
    if (!selectedBeneficiaryId) {
      setFormError('Select an ACTIVE beneficiary (after cooling period completes).')
      return
    }
    if (!nextRunLocal || Number.isNaN(new Date(nextRunLocal).getTime())) {
      setFormError('Choose a valid first execution date and time.')
      return
    }
    createMutation.mutate()
  }

  const parsedWords = amount ? amountToIndianWords(amount) : ''

  const columns: DataColumn<ScheduledTransferItem>[] = [
    {
      key: 'payee',
      header: 'Beneficiary / Account',
      render: (row) => (
        <div>
          <p className="text-sm font-medium text-ink-900">{row.beneficiaryName}</p>
          <p className="font-mono text-xs text-ink-600">
            {row.fromAccountNumberMasked} → {row.beneficiaryAccountMasked}
          </p>
        </div>
      ),
    },
    {
      key: 'freq',
      header: 'Schedule',
      render: (row) => (
        <div>
          <p className="text-xs font-medium text-navy-900">{row.frequency.replace('_', ' ')}</p>
          <p className="text-xs text-ink-600">Next: {formatIST(row.nextRunAt)}</p>
          {row.endDate && <p className="text-[11px] text-ink-400">Ends: {row.endDate}</p>}
        </div>
      ),
    },
    {
      key: 'amount',
      header: 'Amount',
      align: 'right',
      render: (row) => <MoneyText amount={row.amount} className="text-sm font-medium text-ink-900" />,
    },
    {
      key: 'status',
      header: 'Status / Retries',
      render: (row) => (
        <div>
          <Badge tone={statusTone(row.status)}>{row.status}</Badge>
          {row.lastTransactionReference && (
            <p className="mt-1 font-mono text-[11px] text-ink-600">
              Last: {row.lastTransactionReference}
            </p>
          )}
          {row.retryCount > 0 && row.lastError && (
            <p className="mt-1 text-[11px] text-status-danger">
              Retries: {row.retryCount}/3 · {row.lastError}
            </p>
          )}
        </div>
      ),
    },
    {
      key: 'actions',
      header: 'Actions',
      align: 'right',
      render: (row) => (
        <div className="flex justify-end gap-2">
          {row.status === 'ACTIVE' && (
            <Button
              size="sm"
              variant="secondary"
              loading={pauseMutation.isPending}
              onClick={() => pauseMutation.mutate(row.publicId)}
            >
              <IconPlayerPause size={14} stroke={1.6} />
              Pause
            </Button>
          )}
          {row.status === 'PAUSED' && (
            <Button
              size="sm"
              variant="secondary"
              loading={resumeMutation.isPending}
              onClick={() => resumeMutation.mutate(row.publicId)}
            >
              <IconPlayerPlay size={14} stroke={1.6} />
              Resume
            </Button>
          )}
          {(row.status === 'ACTIVE' || row.status === 'PAUSED' || row.status === 'FAILED') && (
            <Button
              size="sm"
              variant="secondary"
              loading={cancelMutation.isPending}
              onClick={() => cancelMutation.mutate(row.publicId)}
            >
              <IconTrash size={14} stroke={1.6} />
              Cancel
            </Button>
          )}
        </div>
      ),
    },
  ]

  return (
    <AppShell breadcrumb="Scheduled Transfers">
      <div className="space-y-6">
        <div>
          <h2 className="font-serif text-xl font-semibold text-navy-900">
            Standing Instructions &amp; Scheduled Transfers
          </h2>
          <p className="text-sm text-ink-600">
            Automate one-time, weekly, or monthly transfers to verified beneficiaries with up to 3 automatic retries.
          </p>
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <Card className="lg:col-span-5">
            <CardHeader className="flex flex-row items-center gap-2">
              <IconCalendarRepeat size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Create Standing Instruction</CardTitle>
            </CardHeader>
            <CardContent>
              <form onSubmit={handleSubmit} className="space-y-4">
                {formError && (
                  <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
                    {formError}
                  </p>
                )}

                <Select
                  label="From Savings Account"
                  value={selectedAccountId}
                  onValueChange={setFromAccountId}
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

                <Select
                  label="Active Beneficiary"
                  value={selectedBeneficiaryId}
                  onValueChange={setBeneficiaryId}
                  options={
                    activeBeneficiaries.length > 0
                      ? activeBeneficiaries.map((b) => ({
                          value: b.publicId,
                          label: `${b.beneficiaryName} (${b.accountNumberMasked})`,
                        }))
                      : [{ value: 'NONE', label: 'No active beneficiaries' }]
                  }
                  disabled={activeBeneficiaries.length === 0}
                />

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <Input
                    label="Amount (INR)"
                    placeholder="5000.00"
                    value={amount}
                    onChange={(e) => setAmount(e.target.value)}
                    required
                  />
                  <Select
                    label="Frequency"
                    value={frequency}
                    onValueChange={(v) => setFrequency(v as ScheduledFrequency)}
                    options={[
                      { value: 'ONE_TIME', label: 'One-time future transfer' },
                      { value: 'WEEKLY', label: 'Weekly recurring' },
                      { value: 'MONTHLY', label: 'Monthly recurring' },
                    ]}
                  />
                </div>
                {parsedWords && (
                  <p className="text-xs text-ink-600">{parsedWords}</p>
                )}

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <Input
                    label="First Run Date & Time"
                    type="datetime-local"
                    value={nextRunLocal}
                    onChange={(e) => setNextRunLocal(e.target.value)}
                    required
                  />
                  {frequency !== 'ONE_TIME' && (
                    <Input
                      label="Optional End Date"
                      type="date"
                      value={endDate}
                      onChange={(e) => setEndDate(e.target.value)}
                    />
                  )}
                </div>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <Input
                    label="Description"
                    placeholder="Monthly SIP or Rent"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                  />
                  <Input
                    label="Category"
                    placeholder="Scheduled"
                    value={category}
                    onChange={(e) => setCategory(e.target.value)}
                  />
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
                  loading={createMutation.isPending}
                  disabled={activeAccounts.length === 0 || activeBeneficiaries.length === 0}
                >
                  Schedule Transfer
                </Button>
              </form>
            </CardContent>
          </Card>

          <Card className="lg:col-span-7">
            <CardHeader>
              <CardTitle>Your Standing Instructions</CardTitle>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={columns}
                rows={scheduledQuery.data?.content ?? []}
                getRowKey={(row) => row.publicId}
                loading={scheduledQuery.isLoading}
                emptyMessage="No standing instructions created yet."
              />
              {scheduledQuery.data && scheduledQuery.data.totalPages > 1 && (
                <div className="mt-4 flex items-center justify-between text-xs text-ink-600">
                  <span>
                    Page {scheduledQuery.data.number + 1} of {scheduledQuery.data.totalPages}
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
                      disabled={page + 1 >= scheduledQuery.data.totalPages}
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
    </AppShell>
  )
}
