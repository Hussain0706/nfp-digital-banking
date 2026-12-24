import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconFileUpload } from '@tabler/icons-react'
import {
  fetchMyAccounts,
  fetchMyKycDocuments,
  requestSavingsAccount,
  revealAccountNumber,
  uploadKycDocument,
  type AccountStatus,
  type KycDocumentType,
  type KycReviewStatus,
} from '../../api/accounts'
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
  MaskedAccount,
  Modal,
  MoneyText,
  Select,
  Skeleton,
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { formatIST } from '../../utils/formatters'

function accountTone(status: AccountStatus): BadgeTone {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'PENDING_KYC':
      return 'warning'
    case 'FROZEN':
      return 'danger'
    case 'CLOSED':
      return 'neutral'
  }
}

function kycTone(status: KycReviewStatus): BadgeTone {
  switch (status) {
    case 'APPROVED':
      return 'success'
    case 'PENDING':
      return 'warning'
    case 'REJECTED':
      return 'danger'
  }
}

export function AccountsAndKycPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [docType, setDocType] = useState<KycDocumentType>('IDENTITY_CARD')
  const [docRef, setDocRef] = useState('')
  const [selectedFile, setSelectedFile] = useState<File | null>(null)
  const [uploadError, setUploadError] = useState<string | null>(null)

  const [revealTargetId, setRevealTargetId] = useState<string | null>(null)
  const [revealPin, setRevealPin] = useState('')
  const [revealError, setRevealError] = useState<string | null>(null)
  const [revealedNumbers, setRevealedNumbers] = useState<Record<string, string>>({})

  const accountsQuery = useQuery({
    queryKey: ['my-accounts'],
    queryFn: fetchMyAccounts,
  })

  const kycQuery = useQuery({
    queryKey: ['my-kyc-documents'],
    queryFn: fetchMyKycDocuments,
  })

  const openAccountMutation = useMutation({
    mutationFn: requestSavingsAccount,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      pushToast({
        tone: 'success',
        title: 'Savings account requested',
        description: 'Account status updates to Active automatically once KYC is approved.',
      })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Unable to open account', description: extractApiError(err).message })
    },
  })

  const uploadKycMutation = useMutation({
    mutationFn: uploadKycDocument,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['my-kyc-documents'] })
      setDocRef('')
      setSelectedFile(null)
      setUploadError(null)
      pushToast({
        tone: 'success',
        title: 'KYC document submitted',
        description: 'An employee will review your placeholder document shortly.',
      })
    },
    onError: (err) => {
      setUploadError(extractApiError(err).message)
    },
  })

  const revealMutation = useMutation({
    mutationFn: ({ id, pin }: { id: string; pin: string }) => revealAccountNumber(id, pin),
    onSuccess: (res) => {
      setRevealedNumbers((prev) => ({ ...prev, [res.publicId]: res.accountNumber }))
      setRevealTargetId(null)
      setRevealPin('')
      setRevealError(null)
    },
    onError: (err) => {
      setRevealError(extractApiError(err).message)
    },
  })

  function handleKycSubmit(e: FormEvent) {
    e.preventDefault()
    setUploadError(null)
    if (!docRef.trim()) {
      setUploadError('Enter a masked placeholder document reference (for example DOC-XXXX-4821).')
      return
    }
    if (!selectedFile) {
      setUploadError('Select a JPG, PNG, or PDF file under 2 MB.')
      return
    }
    uploadKycMutation.mutate({
      documentType: docType,
      documentNumberMasked: docRef.trim(),
      file: selectedFile,
    })
  }

  function handleRevealSubmit(e: FormEvent) {
    e.preventDefault()
    if (!revealTargetId) return
    setRevealError(null)
    revealMutation.mutate({ id: revealTargetId, pin: revealPin })
  }

  const accounts = accountsQuery.data ?? []
  const kycDocs = kycQuery.data ?? []

  const kycColumns: DataColumn<(typeof kycDocs)[number]>[] = [
    { key: 'type', header: 'Document Type', render: (r) => r.documentType.replace('_', ' ') },
    { key: 'ref', header: 'Masked Ref', render: (r) => <span className="font-mono text-xs">{r.documentNumberMasked}</span> },
    { key: 'file', header: 'File', render: (r) => <span className="text-xs text-ink-600">{r.originalFilename}</span> },
    { key: 'status', header: 'Status', render: (r) => <Badge tone={kycTone(r.status)}>{r.status}</Badge> },
    { key: 'note', header: 'Review Note', render: (r) => <span className="text-xs text-ink-600">{r.rejectionReason ?? '—'}</span> },
  ]

  return (
    <AppShell breadcrumb="Accounts & KYC">
      <div className="space-y-8">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="font-serif text-2xl font-semibold text-navy-900">Accounts &amp; KYC</h1>
            <p className="text-sm text-ink-600 mt-1">
              Manage your savings account, verify your placeholder KYC document, and inspect account status history.
            </p>
          </div>
          {accounts.length === 0 && !accountsQuery.isLoading && (
            <Button
              variant="primary"
              loading={openAccountMutation.isPending}
              onClick={() => openAccountMutation.mutate()}
            >
              Request savings account
            </Button>
          )}
        </div>

        {/* Accounts Section */}
        {accountsQuery.isLoading ? (
          <Card>
            <CardContent className="space-y-3">
              <Skeleton className="h-6 w-48" />
              <Skeleton className="h-10 w-64" />
              <Skeleton className="h-4 w-full" />
            </CardContent>
          </Card>
        ) : accounts.length === 0 ? (
          <Card>
            <CardContent className="space-y-2">
              <p className="font-serif text-xl font-semibold text-navy-900">No savings account yet</p>
              <p className="text-sm text-ink-600">
                Submit a placeholder KYC document below and request a savings account. Once an employee approves your
                KYC, your account activates automatically.
              </p>
            </CardContent>
          </Card>
        ) : (
          accounts.map((account) => (
            <Card key={account.publicId}>
              <CardHeader>
                <div>
                  <p className="text-label uppercase text-ink-600">Savings Account</p>
                  <CardTitle className="mt-1">
                    <MaskedAccount
                      accountNumber={account.accountNumberMasked}
                      revealedNumber={revealedNumbers[account.publicId] ?? null}
                      onRevealClick={() => {
                        setRevealTargetId(account.publicId)
                        setRevealPin('')
                        setRevealError(null)
                      }}
                    />
                  </CardTitle>
                </div>
                <Badge tone={accountTone(account.status)}>{account.status}</Badge>
              </CardHeader>

              <CardContent className="space-y-6">
                <div className="grid sm:grid-cols-2 lg:grid-cols-4 gap-6">
                  <div>
                    <p className="text-label uppercase text-ink-600">Available Balance</p>
                    <p className="mt-1 font-serif text-2xl font-semibold text-navy-900 tabular-nums">
                      <MoneyText amount={account.balance} />
                    </p>
                  </div>
                  <div>
                    <p className="text-label uppercase text-ink-600">Minimum Balance</p>
                    <p className="mt-1 text-base font-medium text-ink-900 tabular-nums">
                      <MoneyText amount={account.minimumBalance} />
                    </p>
                  </div>
                  <div>
                    <p className="text-label uppercase text-ink-600">IFSC &amp; Branch</p>
                    <p className="mt-1 font-mono text-sm text-ink-900">{account.ifscCode}</p>
                    <p className="text-xs text-ink-600">{account.branchName}</p>
                  </div>
                  <div>
                    <p className="text-label uppercase text-ink-600">Opened</p>
                    <p className="mt-1 text-sm text-ink-900">
                      {account.openedAt ? formatIST(account.openedAt) : 'Awaiting KYC approval'}
                    </p>
                  </div>
                </div>

                {/* Status History Timeline */}
                <div className="pt-6 border-t border-rule">
                  <p className="text-label uppercase text-ink-600 mb-3">Status History</p>
                  <ol className="space-y-2">
                    {account.statusHistory.map((item, idx) => (
                      <li
                        key={`${item.changedAt}-${idx}`}
                        className="flex flex-wrap items-center justify-between gap-2 text-xs py-2 border-b border-rule/60 last:border-b-0"
                      >
                        <div className="flex items-center gap-2">
                          <Badge tone={accountTone(item.newStatus)}>{item.newStatus}</Badge>
                          <span className="text-ink-900">{item.reason}</span>
                        </div>
                        <span className="text-ink-600">{formatIST(item.changedAt)}</span>
                      </li>
                    ))}
                  </ol>
                </div>
              </CardContent>
            </Card>
          ))
        )}

        {/* Placeholder KYC Upload */}
        <Card>
          <CardHeader>
            <CardTitle>Submit Placeholder KYC Document</CardTitle>
            <span className="text-xs text-ink-600">JPG, PNG, or PDF · Max 2 MB</span>
          </CardHeader>
          <CardContent className="space-y-6">
            <p className="text-xs text-ink-600">
              Use fake test documents and masked placeholder identifiers only. Never upload real Aadhaar, PAN, or
              government ID documents.
            </p>

            {uploadError && (
              <div
                role="alert"
                className="rounded-control border border-status-danger/40 bg-red-50 px-3 py-2 text-xs text-status-danger"
              >
                {uploadError}
              </div>
            )}

            <form onSubmit={handleKycSubmit} className="grid md:grid-cols-3 gap-4 items-end">
              <Select
                label="Document type"
                value={docType}
                onValueChange={(val) => setDocType(val as KycDocumentType)}
                options={[
                  { value: 'IDENTITY_CARD', label: 'Placeholder Identity Card' },
                  { value: 'TAX_ID_CARD', label: 'Placeholder Tax Card' },
                  { value: 'UTILITY_BILL', label: 'Sample Utility Bill' },
                  { value: 'PASSPORT', label: 'Placeholder Passport' },
                ]}
              />

              <Input
                label="Masked placeholder reference"
                placeholder="DOC-XXXX-4821"
                value={docRef}
                onChange={(e) => setDocRef(e.target.value)}
                hint="4 to 24 alphanumeric or dash characters"
              />

              <div className="flex flex-col gap-1.5">
                <label htmlFor="kyc-file-input" className="text-xs font-medium text-ink-900">
                  Document file
                </label>
                <input
                  id="kyc-file-input"
                  type="file"
                  accept=".jpg,.jpeg,.png,.pdf,image/jpeg,image/png,application/pdf"
                  onChange={(e) => setSelectedFile(e.target.files?.[0] ?? null)}
                  className="text-xs text-ink-600 file:mr-3 file:h-10 file:px-3 file:rounded-control file:border file:border-rule file:bg-paper file:text-xs file:font-medium file:text-ink-900 hover:file:bg-blue-100"
                />
              </div>

              <div className="md:col-span-3 flex justify-end">
                <Button type="submit" variant="primary" loading={uploadKycMutation.isPending}>
                  <IconFileUpload size={16} stroke={1.5} aria-hidden="true" />
                  Upload KYC document
                </Button>
              </div>
            </form>

            <DataTable
              columns={kycColumns}
              rows={kycDocs}
              getRowKey={(r) => r.publicId}
              loading={kycQuery.isLoading}
              emptyMessage="No KYC documents uploaded yet."
            />
          </CardContent>
        </Card>
      </div>

      {/* PIN Modal for Unmasking Full Account Number */}
      <Modal
        open={Boolean(revealTargetId)}
        onOpenChange={(open) => {
          if (!open) setRevealTargetId(null)
        }}
        title="Verify transaction PIN"
        description="Viewing your full 12-digit account number is recorded in the security audit log."
        footer={
          <>
            <Button variant="secondary" onClick={() => setRevealTargetId(null)}>
              Cancel
            </Button>
            <Button
              variant="primary"
              loading={revealMutation.isPending}
              onClick={handleRevealSubmit}
            >
              Reveal account number
            </Button>
          </>
        }
      >
        <form onSubmit={handleRevealSubmit} className="space-y-3">
          {revealError && (
            <p className="text-xs text-status-danger">{revealError}</p>
          )}
          <Input
            label="Transaction PIN"
            type="password"
            inputMode="numeric"
            maxLength={6}
            value={revealPin}
            onChange={(e) => setRevealPin(e.target.value)}
            placeholder="Enter 4 or 6 digit PIN"
          />
        </form>
      </Modal>
    </AppShell>
  )
}
