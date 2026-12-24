import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconLock, IconLockOpen, IconSearch, IconShieldCheck } from '@tabler/icons-react'
import type { AccountItem } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import {
  decideAdminUnfreezeRequest,
  fetchEmployeeCustomerDetail,
  fetchEmployeeUnfreezeRequests,
  freezeCustomerAccount,
  requestAccountUnfreeze,
  searchEmployeeCustomers,
  type EmployeeCustomerSummary,
  type UnfreezeRequestItem,
} from '../../api/employeeAndSupport'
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
  Skeleton,
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { useAuth } from '../../context/AuthContext'
import { formatINR, formatIST } from '../../utils/formatters'

function accountTone(status: AccountItem['status']): BadgeTone {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'FROZEN':
      return 'danger'
    case 'PENDING_KYC':
      return 'warning'
    case 'CLOSED':
      return 'neutral'
  }
}

export function EmployeeCustomersPage() {
  const { hasRole } = useAuth()
  const isAdmin = hasRole('ADMIN')
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [queryText, setQueryText] = useState('')
  const [page, setPage] = useState(0)
  const [selectedUserId, setSelectedUserId] = useState<string | null>(null)
  const [actionModal, setActionModal] = useState<{
    mode: 'freeze' | 'unfreeze-request'
    account: AccountItem
  } | null>(null)
  const [actionReason, setActionReason] = useState('')
  const [adminDecisionModal, setAdminDecisionModal] = useState<{
    item: UnfreezeRequestItem
    decision: 'APPROVED' | 'REJECTED'
  } | null>(null)
  const [decisionNote, setDecisionNote] = useState('')

  const customersQuery = useQuery({
    queryKey: ['employee-customers', queryText, page],
    queryFn: () => searchEmployeeCustomers(queryText, page, 12),
  })

  const detailQuery = useQuery({
    queryKey: ['employee-customer-detail', selectedUserId],
    queryFn: () => fetchEmployeeCustomerDetail(selectedUserId!),
    enabled: Boolean(selectedUserId),
  })

  const unfreezeRequestsQuery = useQuery({
    queryKey: ['employee-unfreeze-requests'],
    queryFn: () => fetchEmployeeUnfreezeRequests(),
  })

  const freezeMutation = useMutation({
    mutationFn: () => freezeCustomerAccount(actionModal!.account.publicId, actionReason.trim()),
    onSuccess: () => {
      pushToast({
        tone: 'warning',
        title: 'Account frozen',
        description: 'All debit transactions are blocked until an admin approves an unfreeze.',
      })
      setActionModal(null)
      setActionReason('')
      void queryClient.invalidateQueries({ queryKey: ['employee-customer-detail'] })
      void queryClient.invalidateQueries({ queryKey: ['employee-customers'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Freeze failed', description: extractApiError(err).message })
    },
  })

  const requestUnfreezeMutation = useMutation({
    mutationFn: () => requestAccountUnfreeze(actionModal!.account.publicId, actionReason.trim()),
    onSuccess: () => {
      pushToast({
        tone: 'success',
        title: 'Unfreeze request submitted',
        description: 'Submitted to administrators for maker-checker review.',
      })
      setActionModal(null)
      setActionReason('')
      void queryClient.invalidateQueries({ queryKey: ['employee-unfreeze-requests'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Request failed', description: extractApiError(err).message })
    },
  })

  const adminDecideMutation = useMutation({
    mutationFn: () =>
      decideAdminUnfreezeRequest(
        adminDecisionModal!.item.publicId,
        adminDecisionModal!.decision,
        decisionNote.trim(),
      ),
    onSuccess: (updated) => {
      pushToast({
        tone: updated.status === 'APPROVED' ? 'success' : 'warning',
        title: `Unfreeze request ${updated.status.toLowerCase()}`,
        description: `Account ${updated.accountNumberMasked} reviewed.`,
      })
      setAdminDecisionModal(null)
      setDecisionNote('')
      void queryClient.invalidateQueries({ queryKey: ['employee-unfreeze-requests'] })
      void queryClient.invalidateQueries({ queryKey: ['employee-customer-detail'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Decision blocked', description: extractApiError(err).message })
    },
  })

  const customerColumns: DataColumn<EmployeeCustomerSummary>[] = [
    {
      key: 'name',
      header: 'Customer',
      render: (r) => (
        <div>
          <p className="font-medium text-ink-900">
            {r.firstName} {r.lastName}
          </p>
          <p className="text-xs text-ink-600">{r.emailMasked}</p>
        </div>
      ),
    },
    {
      key: 'kycStatus',
      header: 'KYC Status',
      render: (r) => (
        <Badge tone={r.kycStatus === 'APPROVED' ? 'success' : 'warning'}>{r.kycStatus}</Badge>
      ),
    },
    {
      key: 'accounts',
      header: 'Accounts',
      align: 'right',
      render: (r) => <span className="tabular-nums text-xs text-ink-900">{r.accountCount}</span>,
    },
  ]

  const detail = detailQuery.data

  return (
    <AppShell breadcrumb="Customer Lookup & Freeze">
      <div className="space-y-6">
        <div>
          <p className="text-label uppercase text-ink-600">Employee Operations</p>
          <h1 className="font-serif text-3xl text-navy-900 mt-1">Customer directory &amp; account controls</h1>
          <p className="text-sm text-ink-600 mt-1">
            Search verified customers with masked PII, freeze suspicious accounts with mandatory justification, and submit maker-checker unfreeze requests.
          </p>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          {/* Left 6 cols: Customer Search & Directory */}
          <div className="lg:col-span-6 space-y-4">
            <Card>
              <CardHeader>
                <CardTitle>Search Customers</CardTitle>
              </CardHeader>
              <CardContent className="space-y-4">
                <div className="flex items-end gap-2">
                  <div className="flex-1">
                    <Input
                      label="Name or email prefix"
                      value={queryText}
                      onChange={(e) => {
                        setQueryText(e.target.value)
                        setPage(0)
                      }}
                      placeholder="e.g. Aarav or customer@"
                    />
                  </div>
                  <Button type="button" variant="secondary" onClick={() => void customersQuery.refetch()}>
                    <IconSearch size={16} stroke={1.5} />
                    Search
                  </Button>
                </div>

                <DataTable<EmployeeCustomerSummary>
                  columns={customerColumns}
                  rows={customersQuery.data?.content ?? []}
                  getRowKey={(r) => r.userPublicId}
                  loading={customersQuery.isLoading}
                  selectedKey={selectedUserId ?? undefined}
                  onRowClick={(r) => setSelectedUserId(r.userPublicId)}
                  emptyMessage="No customers matched your lookup query."
                />
              </CardContent>
            </Card>
          </div>

          {/* Right 6 cols: Selected Customer Accounts & Status Controls */}
          <div className="lg:col-span-6">
            <Card>
              <CardHeader>
                <CardTitle>Customer Profile &amp; Accounts</CardTitle>
              </CardHeader>
              <CardContent>
                {!selectedUserId ? (
                  <p className="text-sm text-ink-600 py-10 text-center">
                    Select a customer on the left to inspect their masked details and account status controls.
                  </p>
                ) : detailQuery.isLoading ? (
                  <Skeleton className="h-52 w-full" />
                ) : detail ? (
                  <div className="space-y-5 text-sm">
                    <div className="p-4 bg-paper border border-rule rounded-control flex items-start justify-between gap-4">
                      <div>
                        <h2 className="font-serif text-xl text-navy-900">
                          {detail.firstName} {detail.lastName}
                        </h2>
                        <p className="text-xs text-ink-600 mt-1">
                          {detail.emailMasked} · {detail.phoneMasked}
                        </p>
                        {(detail.city || detail.state) && (
                          <p className="text-xs text-ink-400 mt-0.5">
                            {[detail.city, detail.state].filter(Boolean).join(', ')}
                          </p>
                        )}
                      </div>
                      <Badge tone={detail.kycStatus === 'APPROVED' ? 'success' : 'warning'}>
                        KYC: {detail.kycStatus}
                      </Badge>
                    </div>

                    <div className="space-y-3">
                      <p className="text-label uppercase text-ink-600">Savings Accounts</p>
                      {detail.accounts.length === 0 ? (
                        <p className="text-xs text-ink-600">No savings accounts opened yet.</p>
                      ) : (
                        detail.accounts.map((acct) => (
                          <div
                            key={acct.publicId}
                            className="p-4 border border-rule rounded-control bg-white space-y-3"
                          >
                            <div className="flex flex-wrap items-center justify-between gap-2">
                              <div>
                                <p className="font-mono text-sm font-medium text-ink-900">
                                  {acct.accountNumberMasked}
                                </p>
                                <p className="text-xs text-ink-600">
                                  {acct.ifscCode} · {acct.branchName} · Balance: {formatINR(acct.balance)}
                                </p>
                              </div>
                              <div className="flex items-center gap-2">
                                <Badge tone={accountTone(acct.status)}>{acct.status}</Badge>
                                {acct.status === 'ACTIVE' && (
                                  <Button
                                    type="button"
                                    size="sm"
                                    variant="danger"
                                    onClick={() => {
                                      setActionReason('')
                                      setActionModal({ mode: 'freeze', account: acct })
                                    }}
                                  >
                                    <IconLock size={14} stroke={1.5} />
                                    Freeze
                                  </Button>
                                )}
                                {acct.status === 'FROZEN' && (
                                  <Button
                                    type="button"
                                    size="sm"
                                    variant="secondary"
                                    onClick={() => {
                                      setActionReason('')
                                      setActionModal({ mode: 'unfreeze-request', account: acct })
                                    }}
                                  >
                                    <IconLockOpen size={14} stroke={1.5} />
                                    Request unfreeze
                                  </Button>
                                )}
                              </div>
                            </div>

                            {acct.statusHistory.length > 0 && (
                              <div className="border-t border-rule pt-2 space-y-1 text-xs">
                                {acct.statusHistory.slice(0, 3).map((h, i) => (
                                  <p key={`${h.changedAt}-${i}`} className="text-ink-600">
                                    <span className="font-medium text-ink-900">
                                      {h.previousStatus ?? 'NEW'} → {h.newStatus}
                                    </span>{' '}
                                    · {h.reason} ({formatIST(h.changedAt)})
                                  </p>
                                ))}
                              </div>
                            )}
                          </div>
                        ))
                      )}
                    </div>
                  </div>
                ) : null}
              </CardContent>
            </Card>
          </div>
        </div>

        {/* Maker-Checker Unfreeze Queue */}
        <Card>
          <CardHeader>
            <CardTitle>Unfreeze Requests (Maker-Checker Queue)</CardTitle>
          </CardHeader>
          <CardContent>
            <DataTable<UnfreezeRequestItem>
              columns={[
                {
                  key: 'account',
                  header: 'Account',
                  render: (r) => (
                    <div>
                      <p className="font-mono text-xs text-ink-900">{r.accountNumberMasked}</p>
                      <p className="text-xs text-ink-600">{r.customerEmailMasked}</p>
                    </div>
                  ),
                },
                {
                  key: 'requester',
                  header: 'Requested By',
                  render: (r) => <span className="text-xs text-ink-600">{r.requestedByEmailMasked}</span>,
                },
                {
                  key: 'reason',
                  header: 'Reason',
                  render: (r) => <span className="text-xs text-ink-900">{r.reason}</span>,
                },
                {
                  key: 'status',
                  header: 'Status',
                  render: (r) => (
                    <Badge
                      tone={
                        r.status === 'APPROVED'
                          ? 'success'
                          : r.status === 'REJECTED'
                            ? 'danger'
                            : 'warning'
                      }
                    >
                      {r.status}
                    </Badge>
                  ),
                },
                {
                  key: 'actions',
                  header: 'Admin Decision',
                  align: 'right',
                  render: (r) =>
                    isAdmin && r.status === 'PENDING' ? (
                      <div className="inline-flex gap-2">
                        <Button
                          type="button"
                          size="sm"
                          variant="primary"
                          onClick={() => {
                            setDecisionNote('')
                            setAdminDecisionModal({ item: r, decision: 'APPROVED' })
                          }}
                        >
                          <IconShieldCheck size={14} stroke={1.5} />
                          Approve
                        </Button>
                        <Button
                          type="button"
                          size="sm"
                          variant="danger"
                          onClick={() => {
                            setDecisionNote('')
                            setAdminDecisionModal({ item: r, decision: 'REJECTED' })
                          }}
                        >
                          Reject
                        </Button>
                      </div>
                    ) : (
                      <span className="text-xs text-ink-400">
                        {r.decidedByEmailMasked ? `By ${r.decidedByEmailMasked}` : 'Awaiting admin'}
                      </span>
                    ),
                },
              ]}
              rows={unfreezeRequestsQuery.data?.content ?? []}
              getRowKey={(r) => r.publicId}
              loading={unfreezeRequestsQuery.isLoading}
              emptyMessage="No account unfreeze requests recorded."
            />
          </CardContent>
        </Card>
      </div>

      {/* Freeze / Request Unfreeze Modal */}
      <Modal
        open={Boolean(actionModal)}
        onOpenChange={(open) => {
          if (!open) setActionModal(null)
        }}
        title={
          actionModal?.mode === 'freeze'
            ? `Freeze account ${actionModal.account.accountNumberMasked}`
            : `Request unfreeze for ${actionModal?.account.accountNumberMasked}`
        }
        description={
          actionModal?.mode === 'freeze'
            ? 'Freezing blocks all outgoing transfers immediately. Unfreezing later requires administrator approval.'
            : 'Submit this request for review by a different administrator.'
        }
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setActionModal(null)}>
              Cancel
            </Button>
            <Button
              type="button"
              variant={actionModal?.mode === 'freeze' ? 'danger' : 'primary'}
              disabled={!actionReason.trim()}
              loading={freezeMutation.isPending || requestUnfreezeMutation.isPending}
              onClick={() => {
                if (actionModal?.mode === 'freeze') freezeMutation.mutate()
                else requestUnfreezeMutation.mutate()
              }}
            >
              {actionModal?.mode === 'freeze' ? 'Confirm freeze' : 'Submit unfreeze request'}
            </Button>
          </>
        }
      >
        <Input
          label="Mandatory justification"
          value={actionReason}
          onChange={(e) => setActionReason(e.target.value)}
          placeholder="Document the security or verification reason"
          maxLength={500}
        />
      </Modal>

      {/* Admin Unfreeze Decision Modal */}
      <Modal
        open={Boolean(adminDecisionModal)}
        onOpenChange={(open) => {
          if (!open) setAdminDecisionModal(null)
        }}
        title={
          adminDecisionModal
            ? `${adminDecisionModal.decision === 'APPROVED' ? 'Approve' : 'Reject'} unfreeze (${adminDecisionModal.item.accountNumberMasked})`
            : 'Unfreeze decision'
        }
        description="Separation of duties is enforced: the reviewing admin must differ from the requester."
        footer={
          <>
            <Button type="button" variant="secondary" onClick={() => setAdminDecisionModal(null)}>
              Cancel
            </Button>
            <Button
              type="button"
              variant={adminDecisionModal?.decision === 'APPROVED' ? 'primary' : 'danger'}
              disabled={!decisionNote.trim()}
              loading={adminDecideMutation.isPending}
              onClick={() => adminDecideMutation.mutate()}
            >
              Confirm {adminDecisionModal?.decision.toLowerCase()}
            </Button>
          </>
        }
      >
        <Input
          label="Admin review note"
          value={decisionNote}
          onChange={(e) => setDecisionNote(e.target.value)}
          placeholder="Record verification evidence"
          maxLength={500}
        />
      </Modal>
    </AppShell>
  )
}
