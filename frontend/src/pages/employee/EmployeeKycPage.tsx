import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  decideKyc,
  fetchKycDocumentBlob,
  fetchPendingKycQueue,
  type KycDocumentItem,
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
  Modal,
  Skeleton,
  useToast,
  type DataColumn,
} from '../../components/ui'
import { useAuth } from '../../context/AuthContext'
import { formatIST } from '../../utils/formatters'

export function EmployeeKycPage() {
  const { hasRole } = useAuth()
  const isEmployee = hasRole('EMPLOYEE')
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [selectedDoc, setSelectedDoc] = useState<KycDocumentItem | null>(null)
  const [previewUrl, setPreviewUrl] = useState<string | null>(null)
  const [previewLoading, setPreviewLoading] = useState(false)
  const [reason, setReason] = useState('')
  const [pendingAction, setPendingAction] = useState<'APPROVED' | 'REJECTED' | null>(null)

  const queueQuery = useQuery({
    queryKey: ['employee-kyc-pending'],
    queryFn: () => fetchPendingKycQueue(0, 20),
  })

  const items = queueQuery.data?.content ?? []

  useEffect(() => {
    if (!selectedDoc && items.length > 0) {
      setSelectedDoc(items[0])
    } else if (selectedDoc && !items.some((i) => i.publicId === selectedDoc.publicId)) {
      setSelectedDoc(items[0] ?? null)
    }
  }, [items, selectedDoc])

  useEffect(() => {
    if (!selectedDoc) {
      setPreviewUrl(null)
      return
    }
    let objectUrl: string | null = null
    setPreviewLoading(true)
    fetchKycDocumentBlob(selectedDoc.publicId)
      .then((blob) => {
        objectUrl = URL.createObjectURL(blob)
        setPreviewUrl(objectUrl)
      })
      .catch(() => setPreviewUrl(null))
      .finally(() => setPreviewLoading(false))

    return () => {
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [selectedDoc])

  const decisionMutation = useMutation({
    mutationFn: decideKyc,
    onSuccess: (updated) => {
      void queryClient.invalidateQueries({ queryKey: ['employee-kyc-pending'] })
      setReason('')
      setPendingAction(null)
      pushToast({
        tone: updated.status === 'APPROVED' ? 'success' : 'warning',
        title: `KYC ${updated.status.toLowerCase()}`,
        description: `Customer ${updated.customerName} notified.`,
      })
    },
    onError: (err) => {
      setPendingAction(null)
      pushToast({
        tone: 'danger',
        title: 'Unable to submit KYC decision',
        description: extractApiError(err).message,
      })
    },
  })

  const columns: DataColumn<KycDocumentItem>[] = [
    { key: 'customer', header: 'Customer', render: (r) => r.customerName },
    { key: 'email', header: 'Email', render: (r) => <span className="text-xs text-ink-600">{r.customerEmailMasked}</span> },
    { key: 'docType', header: 'Document', render: (r) => r.documentType.replace('_', ' ') },
    { key: 'ref', header: 'Masked Ref', render: (r) => <span className="font-mono text-xs">{r.documentNumberMasked}</span> },
    { key: 'submitted', header: 'Submitted', render: (r) => <span className="text-xs text-ink-600">{formatIST(r.createdAt)}</span> },
  ]

  return (
    <AppShell breadcrumb="KYC Review Queue">
      <div className="space-y-6">
        <div className="flex items-center justify-between gap-4">
          <div>
            <h1 className="font-serif text-2xl font-semibold text-navy-900">KYC Review Queue</h1>
            <p className="text-sm text-ink-600 mt-1">
              Inspect submitted placeholder documents and record an audited approval or rejection reason.
            </p>
          </div>
          <Badge tone="info">{items.length} pending</Badge>
        </div>

        <DataTable
          columns={columns}
          rows={items}
          getRowKey={(r) => r.publicId}
          loading={queueQuery.isLoading}
          selectedKey={selectedDoc?.publicId}
          onRowClick={(row) => setSelectedDoc(row)}
          emptyMessage="No pending KYC submissions in the queue."
        />

        {selectedDoc && (
          <div className="grid lg:grid-cols-12 gap-6">
            {/* Left: Document Preview */}
            <Card className="lg:col-span-7">
              <CardHeader>
                <CardTitle>Document Preview</CardTitle>
                <span className="text-xs font-mono text-ink-600">{selectedDoc.originalFilename}</span>
              </CardHeader>
              <CardContent>
                {previewLoading ? (
                  <Skeleton className="h-[360px] w-full" />
                ) : !previewUrl ? (
                  <p className="text-sm text-ink-600">Unable to load document preview.</p>
                ) : selectedDoc.contentType === 'application/pdf' ? (
                  <iframe
                    src={previewUrl}
                    title="KYC PDF Preview"
                    className="w-full h-[420px] border border-rule rounded-control"
                  />
                ) : (
                  <img
                    src={previewUrl}
                    alt={`Uploaded KYC document for ${selectedDoc.customerName}`}
                    className="max-h-[420px] w-full object-contain border border-rule rounded-control bg-paper"
                  />
                )}
              </CardContent>
            </Card>

            {/* Right: Customer Details & Decision */}
            <Card className="lg:col-span-5">
              <CardHeader>
                <CardTitle>Customer Verification</CardTitle>
                <Badge tone="warning">{selectedDoc.status}</Badge>
              </CardHeader>
              <CardContent className="space-y-4">
                <dl className="space-y-3 text-sm">
                  <div className="flex justify-between gap-2 border-b border-rule pb-2">
                    <dt className="text-ink-600">Customer</dt>
                    <dd className="font-medium text-ink-900">{selectedDoc.customerName}</dd>
                  </div>
                  <div className="flex justify-between gap-2 border-b border-rule pb-2">
                    <dt className="text-ink-600">Email</dt>
                    <dd className="text-ink-900">{selectedDoc.customerEmailMasked}</dd>
                  </div>
                  <div className="flex justify-between gap-2 border-b border-rule pb-2">
                    <dt className="text-ink-600">Document Type</dt>
                    <dd className="text-ink-900">{selectedDoc.documentType.replace('_', ' ')}</dd>
                  </div>
                  <div className="flex justify-between gap-2 border-b border-rule pb-2">
                    <dt className="text-ink-600">Masked Reference</dt>
                    <dd className="font-mono text-ink-900">{selectedDoc.documentNumberMasked}</dd>
                  </div>
                </dl>

                {isEmployee ? (
                  <div className="pt-2 space-y-4">
                    <Input
                      label="Review reason (mandatory)"
                      placeholder="Verified placeholder identity document"
                      value={reason}
                      onChange={(e) => setReason(e.target.value)}
                    />
                    <div className="flex gap-3">
                      <Button
                        variant="primary"
                        className="flex-1"
                        disabled={!reason.trim()}
                        onClick={() => setPendingAction('APPROVED')}
                      >
                        Approve KYC
                      </Button>
                      <Button
                        variant="danger"
                        className="flex-1"
                        disabled={!reason.trim()}
                        onClick={() => setPendingAction('REJECTED')}
                      >
                        Reject KYC
                      </Button>
                    </div>
                  </div>
                ) : (
                  <p className="text-xs text-ink-600 pt-2">
                    View-only mode. Only an Employee may approve or reject KYC applications.
                  </p>
                )}
              </CardContent>
            </Card>
          </div>
        )}
      </div>

      <Modal
        open={Boolean(pendingAction)}
        onOpenChange={(open) => {
          if (!open) setPendingAction(null)
        }}
        title={pendingAction === 'APPROVED' ? 'Confirm KYC approval' : 'Confirm KYC rejection'}
        description={`Customer: ${selectedDoc?.customerName ?? ''}`}
        footer={
          <>
            <Button variant="secondary" onClick={() => setPendingAction(null)}>
              Cancel
            </Button>
            <Button
              variant={pendingAction === 'APPROVED' ? 'primary' : 'danger'}
              loading={decisionMutation.isPending}
              onClick={() => {
                if (!selectedDoc || !pendingAction) return
                decisionMutation.mutate({
                  publicId: selectedDoc.publicId,
                  decision: pendingAction,
                  reason: reason.trim(),
                })
              }}
            >
              Confirm {pendingAction === 'APPROVED' ? 'approval' : 'rejection'}
            </Button>
          </>
        }
      >
        <p className="text-sm text-ink-600">
          {pendingAction === 'APPROVED'
            ? 'Approving this KYC submission activates the customer savings account immediately and records an audit entry.'
            : 'Rejecting this submission notifies the customer with your reason so they can upload a corrected document.'}
        </p>
      </Modal>
    </AppShell>
  )
}
