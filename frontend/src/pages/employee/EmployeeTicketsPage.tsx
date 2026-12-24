import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconSend } from '@tabler/icons-react'
import { extractApiError } from '../../api/client'
import {
  fetchEmployeeTicketInbox,
  fetchSupportTicketDetail,
  postTicketMessage,
  updateTicketAsStaff,
  type SupportTicketSummary,
  type TicketStatus,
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
  Select,
  Skeleton,
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { formatIST } from '../../utils/formatters'

function statusTone(status: TicketStatus): BadgeTone {
  switch (status) {
    case 'OPEN':
      return 'warning'
    case 'IN_PROGRESS':
      return 'info'
    case 'RESOLVED':
      return 'success'
    case 'CLOSED':
      return 'neutral'
  }
}

export function EmployeeTicketsPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [statusFilter, setStatusFilter] = useState<'ALL' | TicketStatus>('ALL')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [replyText, setReplyText] = useState('')

  const inboxQuery = useQuery({
    queryKey: ['employee-tickets', statusFilter],
    queryFn: () => fetchEmployeeTicketInbox(statusFilter === 'ALL' ? undefined : statusFilter),
  })

  const detailQuery = useQuery({
    queryKey: ['support-ticket-detail', selectedId],
    queryFn: () => fetchSupportTicketDetail(selectedId!),
    enabled: Boolean(selectedId),
  })

  const replyMutation = useMutation({
    mutationFn: () => postTicketMessage(selectedId!, replyText.trim()),
    onSuccess: () => {
      setReplyText('')
      pushToast({ tone: 'success', title: 'Reply posted', description: 'Customer notified.' })
      void queryClient.invalidateQueries({ queryKey: ['support-ticket-detail', selectedId] })
      void queryClient.invalidateQueries({ queryKey: ['employee-tickets'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Reply failed', description: extractApiError(err).message })
    },
  })

  const updateStatusMutation = useMutation({
    mutationFn: (nextStatus: TicketStatus) =>
      updateTicketAsStaff(selectedId!, { status: nextStatus, assignToMe: true }),
    onSuccess: (updated) => {
      pushToast({
        tone: 'success',
        title: 'Ticket updated',
        description: `Status changed to ${updated.status}.`,
      })
      void queryClient.invalidateQueries({ queryKey: ['support-ticket-detail', selectedId] })
      void queryClient.invalidateQueries({ queryKey: ['employee-tickets'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Update failed', description: extractApiError(err).message })
    },
  })

  const columns: DataColumn<SupportTicketSummary>[] = [
    {
      key: 'subject',
      header: 'Ticket',
      render: (t) => (
        <div>
          <p className="font-medium text-ink-900">{t.subject}</p>
          <p className="text-xs text-ink-600">
            {t.customerName} ({t.customerEmailMasked})
          </p>
        </div>
      ),
    },
    {
      key: 'priority',
      header: 'Priority',
      render: (t) => <Badge tone={t.priority === 'URGENT' || t.priority === 'HIGH' ? 'danger' : 'neutral'}>{t.priority}</Badge>,
    },
    {
      key: 'status',
      header: 'Status',
      render: (t) => <Badge tone={statusTone(t.status)}>{t.status}</Badge>,
    },
  ]

  const detail = detailQuery.data

  return (
    <AppShell breadcrumb="Ticket Inbox">
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-label uppercase text-ink-600">Employee Support Desk</p>
            <h1 className="font-serif text-3xl text-navy-900 mt-1">Customer ticket inbox</h1>
            <p className="text-sm text-ink-600 mt-1">
              Review customer inquiries, reply in chronological threads, and track resolution status.
            </p>
          </div>
          <div className="w-52">
            <Select
              label="Filter status"
              value={statusFilter}
              onValueChange={(v) => setStatusFilter(v as 'ALL' | TicketStatus)}
              options={[
                { value: 'ALL', label: 'All statuses' },
                { value: 'OPEN', label: 'Open' },
                { value: 'IN_PROGRESS', label: 'In progress' },
                { value: 'RESOLVED', label: 'Resolved' },
                { value: 'CLOSED', label: 'Closed' },
              ]}
            />
          </div>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <div className="lg:col-span-6">
            <DataTable<SupportTicketSummary>
              columns={columns}
              rows={inboxQuery.data?.content ?? []}
              getRowKey={(t) => t.publicId}
              loading={inboxQuery.isLoading}
              selectedKey={selectedId ?? undefined}
              onRowClick={(t) => setSelectedId(t.publicId)}
              emptyMessage="No support tickets in this queue."
            />
          </div>

          <div className="lg:col-span-6">
            <Card>
              <CardHeader>
                <CardTitle>Ticket Conversation</CardTitle>
              </CardHeader>
              <CardContent>
                {!selectedId ? (
                  <p className="text-sm text-ink-600 py-10 text-center">
                    Select a ticket from the inbox to inspect details and respond.
                  </p>
                ) : detailQuery.isLoading ? (
                  <Skeleton className="h-56 w-full" />
                ) : detail ? (
                  <div className="space-y-4">
                    <div className="p-4 bg-paper border border-rule rounded-control space-y-2">
                      <div className="flex items-start justify-between gap-3">
                        <h2 className="font-serif text-lg text-navy-900">{detail.subject}</h2>
                        <Badge tone={statusTone(detail.status)}>{detail.status}</Badge>
                      </div>
                      <p className="text-sm text-ink-900">{detail.description}</p>
                      <p className="text-xs text-ink-600">
                        Raised by {detail.customerName} ({detail.customerEmailMasked}) · {formatIST(detail.createdAt)}
                      </p>
                      <div className="flex flex-wrap gap-2 pt-2">
                        {(['IN_PROGRESS', 'RESOLVED', 'CLOSED'] as TicketStatus[]).map((s) => (
                          <Button
                            key={s}
                            type="button"
                            size="sm"
                            variant={detail.status === s ? 'primary' : 'secondary'}
                            disabled={detail.status === s || updateStatusMutation.isPending}
                            onClick={() => updateStatusMutation.mutate(s)}
                          >
                            Mark {s.replace('_', ' ')}
                          </Button>
                        ))}
                      </div>
                    </div>

                    <div className="space-y-2 max-h-72 overflow-y-auto">
                      {detail.messages.map((m) => (
                        <div
                          key={m.publicId}
                          className={`p-3 rounded-control border text-xs ${
                            m.staffReply ? 'bg-blue-100/50 border-blue-600/30' : 'bg-white border-rule'
                          }`}
                        >
                          <div className="flex justify-between gap-2 text-ink-600 mb-1">
                            <span className="font-medium text-ink-900">{m.senderName}</span>
                            <span>{formatIST(m.createdAt)}</span>
                          </div>
                          <p className="text-sm text-ink-900">{m.message}</p>
                        </div>
                      ))}
                    </div>

                    {detail.status !== 'CLOSED' && (
                      <form
                        onSubmit={(e) => {
                          e.preventDefault()
                          if (replyText.trim()) replyMutation.mutate()
                        }}
                        className="space-y-3 pt-2 border-t border-rule"
                      >
                        <textarea
                          rows={3}
                          value={replyText}
                          onChange={(e) => setReplyText(e.target.value)}
                          placeholder="Write an official staff response..."
                          className="w-full rounded-control border border-rule bg-white px-3 py-2 text-sm text-ink-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
                        />
                        <div className="flex justify-end">
                          <Button
                            type="submit"
                            variant="primary"
                            disabled={!replyText.trim()}
                            loading={replyMutation.isPending}
                          >
                            <IconSend size={15} stroke={1.5} />
                            Send reply
                          </Button>
                        </div>
                      </form>
                    )}
                  </div>
                ) : null}
              </CardContent>
            </Card>
          </div>
        </div>
      </div>
    </AppShell>
  )
}
