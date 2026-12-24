import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconMessagePlus, IconSend } from '@tabler/icons-react'
import { extractApiError } from '../../api/client'
import {
  createSupportTicket,
  fetchSupportTicketDetail,
  fetchSupportTickets,
  postTicketMessage,
  type SupportTicketSummary,
  type TicketPriority,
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
  Input,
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

export function CustomerSupportPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [subject, setSubject] = useState('')
  const [description, setDescription] = useState('')
  const [priority, setPriority] = useState<TicketPriority>('NORMAL')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [replyText, setReplyText] = useState('')

  const ticketsQuery = useQuery({
    queryKey: ['my-support-tickets'],
    queryFn: () => fetchSupportTickets(0, 20),
  })

  const detailQuery = useQuery({
    queryKey: ['support-ticket-detail', selectedId],
    queryFn: () => fetchSupportTicketDetail(selectedId!),
    enabled: Boolean(selectedId),
  })

  const createMutation = useMutation({
    mutationFn: () => createSupportTicket({ subject: subject.trim(), description: description.trim(), priority }),
    onSuccess: (created) => {
      setSubject('')
      setDescription('')
      setPriority('NORMAL')
      setSelectedId(created.publicId)
      pushToast({ tone: 'success', title: 'Support ticket created', description: created.subject })
      void queryClient.invalidateQueries({ queryKey: ['my-support-tickets'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Ticket failed', description: extractApiError(err).message })
    },
  })

  const replyMutation = useMutation({
    mutationFn: () => postTicketMessage(selectedId!, replyText.trim()),
    onSuccess: () => {
      setReplyText('')
      void queryClient.invalidateQueries({ queryKey: ['support-ticket-detail', selectedId] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Reply failed', description: extractApiError(err).message })
    },
  })

  function handleCreateSubmit(e: FormEvent) {
    e.preventDefault()
    if (!subject.trim() || !description.trim()) return
    createMutation.mutate()
  }

  const columns: DataColumn<SupportTicketSummary>[] = [
    {
      key: 'subject',
      header: 'Subject',
      render: (t) => (
        <div>
          <p className="font-medium text-ink-900">{t.subject}</p>
          <p className="text-xs text-ink-600">{formatIST(t.createdAt)}</p>
        </div>
      ),
    },
    {
      key: 'priority',
      header: 'Priority',
      render: (t) => <Badge tone={t.priority === 'HIGH' || t.priority === 'URGENT' ? 'danger' : 'neutral'}>{t.priority}</Badge>,
    },
    {
      key: 'status',
      header: 'Status',
      render: (t) => <Badge tone={statusTone(t.status)}>{t.status}</Badge>,
    },
  ]

  const detail = detailQuery.data

  return (
    <AppShell breadcrumb="Support">
      <div className="space-y-6">
        <div>
          <p className="text-label uppercase text-ink-600">Client Assistance</p>
          <h1 className="font-serif text-3xl text-navy-900 mt-1">Support tickets</h1>
          <p className="text-sm text-ink-600 mt-1">
            Raise an account or transfer inquiry and follow responses from NFP staff.
          </p>
        </div>

        <Card>
          <CardHeader>
            <CardTitle>Raise a New Support Request</CardTitle>
          </CardHeader>
          <CardContent>
            <form onSubmit={handleCreateSubmit} className="space-y-4">
              <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
                <div className="md:col-span-2">
                  <Input
                    label="Subject"
                    value={subject}
                    onChange={(e) => setSubject(e.target.value)}
                    placeholder="Brief summary of your request"
                    maxLength={200}
                  />
                </div>
                <Select
                  label="Priority"
                  value={priority}
                  onValueChange={(v) => setPriority(v as TicketPriority)}
                  options={[
                    { value: 'LOW', label: 'Low' },
                    { value: 'NORMAL', label: 'Normal' },
                    { value: 'HIGH', label: 'High' },
                    { value: 'URGENT', label: 'Urgent' },
                  ]}
                />
              </div>
              <div className="flex flex-col gap-1.5">
                <label className="text-xs font-medium text-ink-900" htmlFor="ticket-desc">
                  Details
                </label>
                <textarea
                  id="ticket-desc"
                  rows={3}
                  value={description}
                  onChange={(e) => setDescription(e.target.value)}
                  placeholder="Include transaction references or timestamps if applicable"
                  className="w-full rounded-control border border-rule bg-white px-3 py-2 text-sm text-ink-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
                />
              </div>
              <div className="flex justify-end">
                <Button
                  type="submit"
                  variant="primary"
                  disabled={!subject.trim() || !description.trim()}
                  loading={createMutation.isPending}
                >
                  <IconMessagePlus size={16} stroke={1.5} />
                  Submit support ticket
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
          <div className="lg:col-span-6">
            <DataTable<SupportTicketSummary>
              columns={columns}
              rows={ticketsQuery.data?.content ?? []}
              getRowKey={(t) => t.publicId}
              loading={ticketsQuery.isLoading}
              selectedKey={selectedId ?? undefined}
              onRowClick={(t) => setSelectedId(t.publicId)}
              emptyMessage="You have not raised any support tickets yet."
            />
          </div>

          <div className="lg:col-span-6">
            <Card>
              <CardHeader>
                <CardTitle>Ticket Thread</CardTitle>
              </CardHeader>
              <CardContent>
                {!selectedId ? (
                  <p className="text-sm text-ink-600 py-10 text-center">
                    Select one of your tickets to view replies.
                  </p>
                ) : detailQuery.isLoading ? (
                  <Skeleton className="h-44 w-full" />
                ) : detail ? (
                  <div className="space-y-4">
                    <div className="p-3 bg-paper border border-rule rounded-control">
                      <div className="flex justify-between gap-2">
                        <p className="font-medium text-ink-900">{detail.subject}</p>
                        <Badge tone={statusTone(detail.status)}>{detail.status}</Badge>
                      </div>
                      <p className="text-xs text-ink-600 mt-1">{detail.description}</p>
                    </div>

                    <div className="space-y-2 max-h-64 overflow-y-auto">
                      {detail.messages.length === 0 ? (
                        <p className="text-xs text-ink-400">No replies yet. A staff agent will review your request shortly.</p>
                      ) : (
                        detail.messages.map((m) => (
                          <div
                            key={m.publicId}
                            className={`p-3 rounded-control border text-xs ${
                              m.staffReply ? 'bg-blue-100/50 border-blue-600/30' : 'bg-white border-rule'
                            }`}
                          >
                            <div className="flex justify-between text-ink-600 mb-1">
                              <span className="font-medium text-ink-900">{m.senderName}</span>
                              <span>{formatIST(m.createdAt)}</span>
                            </div>
                            <p className="text-sm text-ink-900">{m.message}</p>
                          </div>
                        ))
                      )}
                    </div>

                    {detail.status !== 'CLOSED' && (
                      <form
                        onSubmit={(e) => {
                          e.preventDefault()
                          if (replyText.trim()) replyMutation.mutate()
                        }}
                        className="flex gap-2"
                      >
                        <input
                          value={replyText}
                          onChange={(e) => setReplyText(e.target.value)}
                          placeholder="Add a follow-up message"
                          className="flex-1 h-10 rounded-control border border-rule bg-white px-3 text-sm text-ink-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
                        />
                        <Button type="submit" variant="primary" disabled={!replyText.trim()} loading={replyMutation.isPending}>
                          <IconSend size={15} stroke={1.5} />
                          Reply
                        </Button>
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
