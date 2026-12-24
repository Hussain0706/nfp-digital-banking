import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  IconAlertCircle,
  IconArrowRight,
  IconCheck,
  IconCopy,
  IconFileDownload,
  IconLock,
  IconSend,
  IconShieldCheck,
} from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { fetchBeneficiaries } from '../../api/beneficiaries'
import { extractApiError } from '../../api/client'
import {
  executeTransfer,
  fetchTransferHistory,
  fetchTransferLimits,
  type TransferItem,
} from '../../api/transfers'
import { downloadReceiptPdf } from '../../api/transactions'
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
  Skeleton,
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { formatINR, formatIST } from '../../utils/formatters'
import { amountToIndianWords } from '../../utils/indianWords'

type Step = 1 | 2 | 3

const CATEGORY_OPTIONS = [
  { value: 'Transfer', label: 'General transfer' },
  { value: 'Family', label: 'Family & household' },
  { value: 'Rent', label: 'Rent & housing' },
  { value: 'Utilities', label: 'Utilities & bills' },
  { value: 'Education', label: 'Education' },
  { value: 'Services', label: 'Professional services' },
]

function txStatusTone(status: TransferItem['status']): BadgeTone {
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

export function TransfersPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [step, setStep] = useState<Step>(1)
  const [fromAccountPublicId, setFromAccountPublicId] = useState('')
  const [beneficiaryPublicId, setBeneficiaryPublicId] = useState('')
  const [amount, setAmount] = useState('')
  const [description, setDescription] = useState('')
  const [category, setCategory] = useState('Transfer')
  const [pin, setPin] = useState('')
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())
  const [stepError, setStepError] = useState<string | null>(null)
  const [receipt, setReceipt] = useState<TransferItem | null>(null)
  const [copiedRef, setCopiedRef] = useState(false)
  const [historyPage, setHistoryPage] = useState(0)

  const accountsQuery = useQuery({
    queryKey: ['accounts'],
    queryFn: fetchMyAccounts,
  })
  const beneficiariesQuery = useQuery({
    queryKey: ['beneficiaries'],
    queryFn: fetchBeneficiaries,
  })
  const limitsQuery = useQuery({
    queryKey: ['transfer-limits'],
    queryFn: fetchTransferLimits,
  })
  const historyQuery = useQuery({
    queryKey: ['transfer-history', historyPage],
    queryFn: () => fetchTransferHistory(historyPage, 10),
  })

  const activeAccounts = useMemo(
    () => (accountsQuery.data ?? []).filter((a) => a.status === 'ACTIVE'),
    [accountsQuery.data],
  )
  const allBeneficiaries = beneficiariesQuery.data ?? []
  const activeBeneficiaries = useMemo(
    () => allBeneficiaries.filter((b) => b.status === 'ACTIVE'),
    [allBeneficiaries],
  )
  const pendingBeneficiaries = useMemo(
    () => allBeneficiaries.filter((b) => b.status === 'PENDING'),
    [allBeneficiaries],
  )

  useEffect(() => {
    if (!fromAccountPublicId && activeAccounts.length > 0) {
      setFromAccountPublicId(activeAccounts[0].publicId)
    }
  }, [fromAccountPublicId, activeAccounts])

  useEffect(() => {
    if (!beneficiaryPublicId && activeBeneficiaries.length > 0) {
      setBeneficiaryPublicId(activeBeneficiaries[0].publicId)
    }
  }, [beneficiaryPublicId, activeBeneficiaries])

  const selectedAccount = activeAccounts.find((a) => a.publicId === fromAccountPublicId) ?? null
  const selectedBeneficiary = activeBeneficiaries.find((b) => b.publicId === beneficiaryPublicId) ?? null
  const limits = limitsQuery.data ?? null

  const availableSpendable = useMemo(() => {
    if (!selectedAccount) return 0
    return Math.max(0, Number(selectedAccount.balance) - Number(selectedAccount.minimumBalance))
  }, [selectedAccount])

  const amountWords = useMemo(() => amountToIndianWords(amount), [amount])

  const transferMutation = useMutation({
    mutationFn: () =>
      executeTransfer(
        {
          fromAccountPublicId,
          beneficiaryPublicId,
          amount: amount.trim(),
          description: description.trim() || undefined,
          category,
          pin: pin.trim(),
        },
        idempotencyKey,
      ),
    onSuccess: (data) => {
      setStepError(null)
      setReceipt(data)
      setPin('')
      setIdempotencyKey(crypto.randomUUID())
      pushToast({
        tone: 'success',
        title: 'Transfer completed',
        description: `Reference ${data.reference}.`,
      })
      void queryClient.invalidateQueries({ queryKey: ['accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      void queryClient.invalidateQueries({ queryKey: ['transfer-limits'] })
      void queryClient.invalidateQueries({ queryKey: ['transfer-history'] })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setStepError(apiErr.message)
      // Preserve the current idempotency key for network ambiguity, rotate for business rejections.
      if (apiErr.code && apiErr.code !== 'INTERNAL_ERROR') {
        setIdempotencyKey(crypto.randomUUID())
      }
      pushToast({
        tone: 'danger',
        title: 'Transfer declined',
        description: apiErr.message,
      })
    },
  })

  function handleStep1Continue() {
    setStepError(null)
    if (!selectedAccount) {
      setStepError('Select an active savings account before proceeding.')
      return
    }
    if (!selectedBeneficiary) {
      setStepError('Select an active beneficiary. Newly added payees must complete the cooling period first.')
      return
    }
    setStep(2)
  }

  function handleStep2Continue() {
    setStepError(null)
    const trimmed = amount.trim()
    if (!/^\d+(\.\d{1,2})?$/.test(trimmed)) {
      setStepError('Enter a valid positive amount with up to two decimal places.')
      return
    }
    const numeric = Number(trimmed)
    if (!Number.isFinite(numeric) || numeric <= 0) {
      setStepError('Transfer amount must be greater than ₹0.00.')
      return
    }
    if (selectedAccount) {
      const balance = Number(selectedAccount.balance)
      const minBal = Number(selectedAccount.minimumBalance)
      if (numeric > balance) {
        setStepError('Insufficient funds in the selected source account.')
        return
      }
      if (balance - numeric < minBal) {
        setStepError(
          `Transfer would bring your balance below the minimum required ${formatINR(minBal)}. Maximum spendable now is ${formatINR(availableSpendable)}.`,
        )
        return
      }
    }
    if (limits) {
      if (numeric > Number(limits.perTransferLimit)) {
        setStepError(`Single transfers cannot exceed ${formatINR(limits.perTransferLimit)}.`)
        return
      }
      if (numeric > Number(limits.dailyRemaining)) {
        setStepError(`Amount exceeds your remaining daily limit of ${formatINR(limits.dailyRemaining)}.`)
        return
      }
      if (numeric > Number(limits.monthlyRemaining)) {
        setStepError(`Amount exceeds your remaining monthly limit of ${formatINR(limits.monthlyRemaining)}.`)
        return
      }
    }
    setIdempotencyKey(crypto.randomUUID())
    setStep(3)
  }

  function handleStep3Submit() {
    setStepError(null)
    if (!/^(\d{4}|\d{6})$/.test(pin.trim())) {
      setStepError('Enter your 4- or 6-digit transaction PIN.')
      return
    }
    transferMutation.mutate()
  }

  function startNewTransfer() {
    setReceipt(null)
    setAmount('')
    setDescription('')
    setPin('')
    setStepError(null)
    setCopiedRef(false)
    setIdempotencyKey(crypto.randomUUID())
    setStep(1)
  }

  async function copyReference(ref: string) {
    try {
      await navigator.clipboard.writeText(ref)
      setCopiedRef(true)
      pushToast({
        tone: 'success',
        title: 'Reference copied',
        description: `${ref} copied to clipboard.`,
      })
      window.setTimeout(() => setCopiedRef(false), 2500)
    } catch {
      pushToast({
        tone: 'warning',
        title: 'Clipboard unavailable',
        description: `Reference: ${ref}`,
      })
    }
  }

  const historyColumns: DataColumn<TransferItem>[] = [
    {
      key: 'createdAt',
      header: 'Date (IST)',
      render: (r) => <span className="text-xs text-ink-600">{formatIST(r.createdAt)}</span>,
    },
    {
      key: 'counterparty',
      header: 'Counterparty',
      render: (r) => (
        <div>
          <p className="text-sm font-medium text-ink-900">
            {r.direction === 'DEBIT' ? `To ${r.recipientName}` : `From ${r.fromAccountMasked}`}
          </p>
          <p className="text-xs text-ink-600">{r.description}</p>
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

  return (
    <AppShell breadcrumb="Transfers">
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-label uppercase text-ink-600">Internal Funds Transfer</p>
            <h1 className="font-serif text-3xl text-navy-900 mt-1">Send money within NFP</h1>
            <p className="text-sm text-ink-600 mt-1">
              Double-entry settlement with idempotency protection, active-beneficiary verification, and transaction PIN authorization.
            </p>
          </div>
          <Link to="/beneficiaries">
            <Button variant="secondary" size="sm">
              Manage beneficiaries
            </Button>
          </Link>
        </div>

        {/* Receipt View on Completion */}
        {receipt ? (
          <Card>
            <CardHeader className="flex flex-row items-center justify-between gap-4">
              <div>
                <p className="text-label uppercase text-ink-600">Official Transfer Receipt</p>
                <CardTitle className="mt-1">Transfer completed</CardTitle>
              </div>
              <Badge tone="success">COMPLETED</Badge>
            </CardHeader>
            <CardContent className="space-y-6">
              <div className="grid grid-cols-1 md:grid-cols-2 gap-6 p-6 bg-paper border border-rule rounded-control">
                <div>
                  <p className="text-label uppercase text-ink-600">Transaction Reference</p>
                  <p className="font-mono text-base font-medium text-navy-900 mt-1">
                    {receipt.reference}
                  </p>
                  <p className="text-xs text-ink-600 mt-2">
                    Settled at {formatIST(receipt.completedAt ?? receipt.createdAt)}
                  </p>
                </div>
                <div className="md:text-right">
                  <p className="text-label uppercase text-ink-600">Amount Transferred</p>
                  <p className="font-serif text-3xl text-navy-900 tabular-nums mt-1">
                    {formatINR(receipt.amount)}
                  </p>
                  <p className="text-xs text-ink-600 mt-1">
                    {amountToIndianWords(receipt.amount)}
                  </p>
                </div>
              </div>

              <dl className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-sm border-t border-b border-rule py-4">
                <div>
                  <dt className="text-xs text-ink-600">From account</dt>
                  <dd className="font-mono text-ink-900 mt-0.5">{receipt.fromAccountMasked}</dd>
                </div>
                <div>
                  <dt className="text-xs text-ink-600">To beneficiary</dt>
                  <dd className="text-ink-900 mt-0.5">
                    {receipt.recipientName}{' '}
                    <span className="font-mono text-xs text-ink-600">({receipt.toAccountMasked})</span>
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-ink-600">Remarks & Category</dt>
                  <dd className="text-ink-900 mt-0.5">
                    {receipt.description} ({receipt.category ?? 'Transfer'})
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-ink-600">Updated account balance</dt>
                  <dd className="tabular-nums font-medium text-navy-900 mt-0.5">
                    {receipt.balanceAfter ? formatINR(receipt.balanceAfter) : '—'}
                  </dd>
                </div>
              </dl>

              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex flex-wrap items-center gap-3">
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => void copyReference(receipt.reference)}
                  >
                    {copiedRef ? <IconCheck size={16} stroke={1.5} /> : <IconCopy size={16} stroke={1.5} />}
                    {copiedRef ? 'Copied reference' : 'Copy reference'}
                  </Button>
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => void downloadReceiptPdf(receipt.reference)}
                  >
                    <IconFileDownload size={16} stroke={1.5} />
                    Download PDF receipt
                  </Button>
                </div>
                <Button type="button" variant="primary" onClick={startNewTransfer}>
                  <IconSend size={16} stroke={1.5} />
                  Make another transfer
                </Button>
              </div>
              <p className="text-xs text-ink-400">
                Computer-generated receipt. Simulated banking application. No real money.
              </p>
            </CardContent>
          </Card>
        ) : accountsQuery.isLoading || beneficiariesQuery.isLoading ? (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-8">
              <Skeleton className="h-80 w-full" />
            </div>
            <div className="lg:col-span-4">
              <Skeleton className="h-80 w-full" />
            </div>
          </div>
        ) : (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            {/* Left 8 columns: Three-step flow */}
            <div className="lg:col-span-8 space-y-4">
              {/* Stepper Header */}
              <div className="grid grid-cols-3 gap-2 bg-white border border-rule rounded-card p-2">
                {[
                  { id: 1 as Step, title: '1. Recipient' },
                  { id: 2 as Step, title: '2. Amount' },
                  { id: 3 as Step, title: '3. Review and PIN' },
                ].map((item) => {
                  const isCurrent = step === item.id
                  const isCompleted = step > item.id
                  return (
                    <div
                      key={item.id}
                      className={[
                        'px-3 py-2 rounded-control text-xs font-medium flex items-center gap-2 border transition-colors duration-ui ease-out',
                        isCurrent
                          ? 'bg-navy-900 text-white border-navy-900'
                          : isCompleted
                            ? 'bg-blue-100 text-navy-900 border-rule'
                            : 'bg-paper text-ink-600 border-transparent',
                      ].join(' ')}
                    >
                      {isCompleted && <IconCheck size={14} stroke={2} aria-hidden="true" />}
                      <span>{item.title}</span>
                    </div>
                  )
                })}
              </div>

              {stepError && (
                <div
                  role="alert"
                  className="flex items-start gap-2.5 p-3.5 bg-white border border-status-danger rounded-control text-sm text-status-danger"
                >
                  <IconAlertCircle size={18} stroke={1.5} className="shrink-0 mt-0.5" />
                  <span>{stepError}</span>
                </div>
              )}

              {/* Step 1: Recipient */}
              {step === 1 && (
                <Card>
                  <CardHeader>
                    <CardTitle>Step 1 — Choose source account and recipient</CardTitle>
                  </CardHeader>
                  <CardContent className="space-y-4">
                    {activeAccounts.length === 0 ? (
                      <div className="p-4 bg-paper border border-rule rounded-control text-sm text-ink-600">
                        You do not have an active savings account yet. Complete KYC verification on the{' '}
                        <Link to="/accounts" className="text-blue-600 underline">
                          Accounts &amp; KYC
                        </Link>{' '}
                        page first.
                      </div>
                    ) : (
                      <Select
                        label="From savings account"
                        value={fromAccountPublicId}
                        onValueChange={(v) => {
                          setFromAccountPublicId(v)
                          setStepError(null)
                        }}
                        options={activeAccounts.map((a) => ({
                          value: a.publicId,
                          label: `${a.accountNumberMasked} — ${formatINR(a.balance)} (${a.branchName})`,
                        }))}
                      />
                    )}

                    {activeBeneficiaries.length === 0 ? (
                      <div className="p-4 bg-paper border border-rule rounded-control space-y-2 text-sm text-ink-600">
                        <p>
                          No active beneficiaries are ready for transfer yet. Payees added recently must complete their security cooling period first.
                        </p>
                        <Link to="/beneficiaries" className="inline-block text-blue-600 font-medium underline">
                          Go to Beneficiaries
                        </Link>
                      </div>
                    ) : (
                      <Select
                        label="To verified beneficiary"
                        value={beneficiaryPublicId}
                        onValueChange={(v) => {
                          setBeneficiaryPublicId(v)
                          setStepError(null)
                        }}
                        options={activeBeneficiaries.map((b) => ({
                          value: b.publicId,
                          label: `${b.beneficiaryName}${b.nickname ? ` (${b.nickname})` : ''} — ${b.accountNumberMasked}`,
                        }))}
                      />
                    )}

                    {pendingBeneficiaries.length > 0 && (
                      <div className="p-3 bg-paper border border-rule rounded-control text-xs text-ink-600">
                        {pendingBeneficiaries.length} newly added beneficiar
                        {pendingBeneficiaries.length === 1 ? 'y is' : 'ies are'} still in the security cooling window and hidden from immediate transfers. View countdown on{' '}
                        <Link to="/beneficiaries" className="text-blue-600 underline">
                          Beneficiaries
                        </Link>
                        .
                      </div>
                    )}

                    <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                      <Input
                        label="Remarks / reference note (optional)"
                        value={description}
                        onChange={(e) => setDescription(e.target.value)}
                        placeholder="e.g. October rent payment"
                        maxLength={255}
                      />
                      <Select
                        label="Category"
                        value={category}
                        onValueChange={setCategory}
                        options={CATEGORY_OPTIONS}
                      />
                    </div>

                    <div className="flex justify-end pt-2">
                      <Button
                        type="button"
                        variant="primary"
                        onClick={handleStep1Continue}
                        disabled={activeAccounts.length === 0 || activeBeneficiaries.length === 0}
                      >
                        Continue to amount
                        <IconArrowRight size={16} stroke={1.5} />
                      </Button>
                    </div>
                  </CardContent>
                </Card>
              )}

              {/* Step 2: Amount */}
              {step === 2 && (
                <Card>
                  <CardHeader>
                    <CardTitle>Step 2 — Enter transfer amount</CardTitle>
                  </CardHeader>
                  <CardContent className="space-y-4">
                    <div className="grid grid-cols-1 md:grid-cols-12 gap-4 items-start">
                      <div className="md:col-span-7 space-y-2">
                        <Input
                          label="Amount in INR (₹)"
                          inputMode="decimal"
                          value={amount}
                          onChange={(e) => {
                            setAmount(e.target.value)
                            setStepError(null)
                          }}
                          placeholder="5000.00"
                          hint="Maximum two decimal places. Sent cleanly without rounding."
                        />
                        {amountWords && (
                          <div className="p-2.5 bg-paper border border-rule rounded-control text-xs text-navy-900">
                            <span className="text-label uppercase text-ink-600 block mb-0.5">
                              Amount in words
                            </span>
                            {amountWords}
                          </div>
                        )}
                      </div>

                      <div className="md:col-span-5 p-4 bg-paper border border-rule rounded-control space-y-3 text-xs">
                        <div>
                          <p className="text-label uppercase text-ink-600">Spendable Balance</p>
                          <p className="text-base font-medium text-navy-900 tabular-nums mt-0.5">
                            {formatINR(availableSpendable)}
                          </p>
                          <p className="text-ink-400">
                            Preserves {formatINR(selectedAccount?.minimumBalance ?? '1000.00')} minimum balance
                          </p>
                        </div>
                        {limits && (
                          <>
                            <div className="border-t border-rule pt-2">
                              <p className="text-label uppercase text-ink-600">Daily Limit Remaining</p>
                              <p className="text-sm font-medium text-ink-900 tabular-nums mt-0.5">
                                {formatINR(limits.dailyRemaining)}{' '}
                                <span className="text-ink-400 font-normal">
                                  / {formatINR(limits.dailyLimit)}
                                </span>
                              </p>
                            </div>
                            <div className="border-t border-rule pt-2">
                              <p className="text-label uppercase text-ink-600">Monthly Limit Remaining</p>
                              <p className="text-sm font-medium text-ink-900 tabular-nums mt-0.5">
                                {formatINR(limits.monthlyRemaining)}{' '}
                                <span className="text-ink-400 font-normal">
                                  / {formatINR(limits.monthlyLimit)}
                                </span>
                              </p>
                            </div>
                          </>
                        )}
                      </div>
                    </div>

                    <div className="flex items-center justify-between pt-2">
                      <Button type="button" variant="secondary" onClick={() => { setStepError(null); setStep(1) }}>
                        Back
                      </Button>
                      <Button type="button" variant="primary" onClick={handleStep2Continue}>
                        Review transfer
                        <IconArrowRight size={16} stroke={1.5} />
                      </Button>
                    </div>
                  </CardContent>
                </Card>
              )}

              {/* Step 3: Review & PIN */}
              {step === 3 && (
                <Card>
                  <CardHeader>
                    <CardTitle>Step 3 — Review details and authorize with PIN</CardTitle>
                  </CardHeader>
                  <CardContent className="space-y-5">
                    <div className="p-4 bg-paper border border-rule rounded-control space-y-2 text-sm">
                      <div className="flex justify-between gap-4">
                        <span className="text-ink-600">Debit account</span>
                        <span className="font-mono text-ink-900">{selectedAccount?.accountNumberMasked}</span>
                      </div>
                      <div className="flex justify-between gap-4">
                        <span className="text-ink-600">Recipient</span>
                        <span className="text-ink-900">
                          {selectedBeneficiary?.beneficiaryName}{' '}
                          <span className="font-mono text-xs text-ink-600">
                            ({selectedBeneficiary?.accountNumberMasked})
                          </span>
                        </span>
                      </div>
                      <div className="flex justify-between gap-4">
                        <span className="text-ink-600">Amount</span>
                        <span className="tabular-nums font-semibold text-navy-900">
                          {formatINR(amount)}
                        </span>
                      </div>
                      {amountWords && (
                        <div className="flex justify-between gap-4 text-xs">
                          <span className="text-ink-600">In words</span>
                          <span className="text-ink-900 text-right">{amountWords}</span>
                        </div>
                      )}
                      <div className="flex justify-between gap-4 text-xs pt-2 border-t border-rule">
                        <span className="text-ink-600">Idempotency key</span>
                        <span className="font-mono text-ink-600">{idempotencyKey}</span>
                      </div>
                    </div>

                    <div className="max-w-xs">
                      <Input
                        label="Transaction PIN (4 or 6 digits)"
                        type="password"
                        inputMode="numeric"
                        maxLength={6}
                        value={pin}
                        onChange={(e) => {
                          setPin(e.target.value)
                          setStepError(null)
                        }}
                        placeholder="••••"
                        hint="Three consecutive wrong PIN entries will lock your transaction PIN."
                      />
                    </div>

                    <div className="flex items-center justify-between pt-2">
                      <Button
                        type="button"
                        variant="secondary"
                        disabled={transferMutation.isPending}
                        onClick={() => {
                          setStepError(null)
                          setStep(2)
                        }}
                      >
                        Edit amount
                      </Button>
                      <Button
                        type="button"
                        variant="primary"
                        loading={transferMutation.isPending}
                        onClick={handleStep3Submit}
                      >
                        <IconLock size={16} stroke={1.5} />
                        Authorize and send {amount ? formatINR(amount) : 'money'}
                      </Button>
                    </div>
                  </CardContent>
                </Card>
              )}
            </div>

            {/* Right 4 columns: Persistent Summary Panel */}
            <div className="lg:col-span-4">
              <Card>
                <CardHeader>
                  <CardTitle>Transfer Summary</CardTitle>
                </CardHeader>
                <CardContent className="space-y-4 text-sm">
                  <div>
                    <p className="text-label uppercase text-ink-600">Source Account</p>
                    {selectedAccount ? (
                      <div className="mt-1">
                        <p className="font-mono text-ink-900">{selectedAccount.accountNumberMasked}</p>
                        <p className="text-xs text-ink-600 tabular-nums">
                          Balance: {formatINR(selectedAccount.balance)}
                        </p>
                      </div>
                    ) : (
                      <p className="text-xs text-ink-400 mt-1">Not selected</p>
                    )}
                  </div>

                  <div className="border-t border-rule pt-3">
                    <p className="text-label uppercase text-ink-600">Beneficiary</p>
                    {selectedBeneficiary ? (
                      <div className="mt-1">
                        <p className="font-medium text-ink-900">{selectedBeneficiary.beneficiaryName}</p>
                        <p className="font-mono text-xs text-ink-600">
                          {selectedBeneficiary.accountNumberMasked} · {selectedBeneficiary.ifscCode}
                        </p>
                      </div>
                    ) : (
                      <p className="text-xs text-ink-400 mt-1">Not selected</p>
                    )}
                  </div>

                  <div className="border-t border-rule pt-3">
                    <p className="text-label uppercase text-ink-600">Amount</p>
                    <p className="font-serif text-2xl text-navy-900 tabular-nums mt-1">
                      {amount && Number(amount) > 0 ? formatINR(amount) : '₹0.00'}
                    </p>
                    {amountWords && <p className="text-xs text-ink-600 mt-1">{amountWords}</p>}
                  </div>

                  <div className="border-t border-rule pt-3 flex items-start gap-2 text-xs text-ink-600">
                    <IconShieldCheck size={16} stroke={1.5} className="shrink-0 text-blue-600 mt-0.5" />
                    <span>
                      Protected by deterministic account locking, double-entry ledger validation, and single-use idempotency.
                    </span>
                  </div>
                </CardContent>
              </Card>
            </div>
          </div>
        )}

        {/* Recent Transfer History */}
        <Card>
          <CardHeader className="flex flex-row items-center justify-between gap-4">
            <CardTitle>Recent Transfer History</CardTitle>
            {historyQuery.data && historyQuery.data.totalPages > 1 && (
              <div className="flex items-center gap-2">
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={historyPage === 0}
                  onClick={() => setHistoryPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <span className="text-xs text-ink-600 tabular-nums">
                  Page {historyPage + 1} of {historyQuery.data.totalPages}
                </span>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  disabled={historyPage + 1 >= historyQuery.data.totalPages}
                  onClick={() => setHistoryPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            )}
          </CardHeader>
          <CardContent>
            {historyQuery.isLoading ? (
              <Skeleton className="h-32 w-full" />
            ) : (
              <DataTable<TransferItem>
                columns={historyColumns}
                rows={historyQuery.data?.content ?? ([] as TransferItem[])}
                getRowKey={(r) => r.publicId}
                emptyMessage="No internal transfers recorded yet."
              />
            )}
          </CardContent>
        </Card>
      </div>
    </AppShell>
  )
}
