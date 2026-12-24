import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconCreditCard, IconLock, IconPlus, IconSnowflake } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import {
  fetchMyCards,
  issueVirtualCard,
  updateCardControls,
  type CardStatus,
  type VirtualCardItem,
} from '../../api/phase2'
import { AppShell } from '../../components/layout/AppShell'
import {
  Badge,
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  Input,
  Modal,
  Select,
  Skeleton,
  useToast,
} from '../../components/ui'
import { formatINR } from '../../utils/formatters'

function cardTone(status: CardStatus): 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'FROZEN':
      return 'warning'
    case 'BLOCKED':
      return 'danger'
  }
}

export function CardsPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [issueOpen, setIssueOpen] = useState(false)
  const [accountPublicId, setAccountPublicId] = useState('')
  const [cardLabel, setCardLabel] = useState('')
  const [dailyLimit, setDailyLimit] = useState('25000.00')
  const [issueError, setIssueError] = useState<string | null>(null)

  const [editingLimitCard, setEditingLimitCard] = useState<VirtualCardItem | null>(null)
  const [nextLimitValue, setNextLimitValue] = useState('')

  const accountsQuery = useQuery({
    queryKey: ['my-accounts'],
    queryFn: fetchMyAccounts,
  })

  const cardsQuery = useQuery({
    queryKey: ['my-cards'],
    queryFn: fetchMyCards,
  })

  const activeAccounts = (accountsQuery.data ?? []).filter((a) => a.status === 'ACTIVE')
  const selectedAccount = accountPublicId || activeAccounts[0]?.publicId || ''

  const issueMutation = useMutation({
    mutationFn: () =>
      issueVirtualCard({
        accountPublicId: selectedAccount,
        cardLabel: cardLabel.trim(),
        dailyLimit: dailyLimit.trim() || undefined,
      }),
    onSuccess: (created) => {
      setIssueOpen(false)
      setCardLabel('')
      setIssueError(null)
      void queryClient.invalidateQueries({ queryKey: ['my-cards'] })
      pushToast({
        tone: 'success',
        title: 'Virtual debit card issued',
        description: `${created.cardLabel} (${created.cardNumberMasked}) is ready.`,
      })
    },
    onError: (err) => {
      setIssueError(extractApiError(err).message)
    },
  })

  const controlMutation = useMutation({
    mutationFn: ({
      publicId,
      payload,
    }: {
      publicId: string
      payload: Parameters<typeof updateCardControls>[1]
    }) => updateCardControls(publicId, payload),
    onSuccess: (updated) => {
      setEditingLimitCard(null)
      void queryClient.invalidateQueries({ queryKey: ['my-cards'] })
      pushToast({
        tone: 'success',
        title: 'Card controls updated',
        description: `${updated.cardLabel} settings saved.`,
      })
    },
    onError: (err) => {
      pushToast({
        tone: 'danger',
        title: 'Control update failed',
        description: extractApiError(err).message,
      })
    },
  })

  function handleIssueSubmit(e: FormEvent) {
    e.preventDefault()
    if (!selectedAccount) {
      setIssueError('An active savings account is required.')
      return
    }
    issueMutation.mutate()
  }

  return (
    <AppShell breadcrumb="Virtual Debit Cards">
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-serif text-xl font-semibold text-navy-900">
              Virtual Debit Cards &amp; Controls
            </h2>
            <p className="text-sm text-ink-600">
              Manage masked virtual debit cards linked to your savings accounts with instant freeze and channel controls.
            </p>
          </div>
          <Button
            size="sm"
            disabled={activeAccounts.length === 0}
            onClick={() => {
              setIssueOpen(true)
              setIssueError(null)
            }}
          >
            <IconPlus size={16} stroke={1.6} />
            Issue Virtual Card
          </Button>
        </div>

        {cardsQuery.isLoading ? (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <Skeleton className="h-56 w-full" />
            <Skeleton className="h-56 w-full" />
          </div>
        ) : (cardsQuery.data ?? []).length === 0 ? (
          <Card>
            <CardContent className="py-10 text-center text-sm text-ink-600">
              No virtual debit cards issued yet. Issue a card for online and contactless spending controls.
            </CardContent>
          </Card>
        ) : (
          <div className="grid grid-cols-1 gap-6 md:grid-cols-2">
            {(cardsQuery.data ?? []).map((card) => {
              const isBlocked = card.status === 'BLOCKED'
              return (
                <Card key={card.publicId}>
                  <CardHeader className="flex flex-row items-start justify-between gap-3 bg-navy-950 text-white rounded-t-card">
                    <div>
                      <div className="flex items-center gap-2">
                        <IconCreditCard size={18} stroke={1.6} className="text-brass-500" />
                        <CardTitle className="text-white">{card.cardLabel}</CardTitle>
                      </div>
                      <p className="mt-2 font-mono text-base tracking-wider text-white">
                        {card.cardNumberMasked}
                      </p>
                      <p className="mt-1 text-xs text-ink-400">
                        EXP {String(card.expiryMonth).padStart(2, '0')}/{card.expiryYear} · {card.network} · {card.accountNumberMasked}
                      </p>
                    </div>
                    <Badge tone={cardTone(card.status)}>{card.status}</Badge>
                  </CardHeader>
                  <CardContent className="space-y-4 pt-4">
                    <div className="flex items-center justify-between rounded border border-rule bg-paper px-3 py-2 text-sm">
                      <div>
                        <p className="text-xs uppercase tracking-wider text-ink-600">Daily Spend Limit</p>
                        <p className="font-medium text-ink-900 tabular-nums">
                          {formatINR(card.dailyLimit)}
                        </p>
                      </div>
                      {!isBlocked && (
                        <Button
                          size="sm"
                          variant="secondary"
                          onClick={() => {
                            setEditingLimitCard(card)
                            setNextLimitValue(card.dailyLimit)
                          }}
                        >
                          Adjust Limit
                        </Button>
                      )}
                    </div>

                    <div className="space-y-2 text-sm">
                      <ToggleRow
                        label="Online & E-Commerce Payments"
                        enabled={card.onlinePaymentsEnabled}
                        disabled={isBlocked || controlMutation.isPending}
                        onToggle={(val) =>
                          controlMutation.mutate({
                            publicId: card.publicId,
                            payload: { onlinePaymentsEnabled: val },
                          })
                        }
                      />
                      <ToggleRow
                        label="Contactless Tap-to-Pay"
                        enabled={card.contactlessEnabled}
                        disabled={isBlocked || controlMutation.isPending}
                        onToggle={(val) =>
                          controlMutation.mutate({
                            publicId: card.publicId,
                            payload: { contactlessEnabled: val },
                          })
                        }
                      />
                      <ToggleRow
                        label="International Transactions"
                        enabled={card.internationalEnabled}
                        disabled={isBlocked || controlMutation.isPending}
                        onToggle={(val) =>
                          controlMutation.mutate({
                            publicId: card.publicId,
                            payload: { internationalEnabled: val },
                          })
                        }
                      />
                    </div>

                    {!isBlocked && (
                      <div className="flex flex-wrap gap-2 border-t border-rule pt-3">
                        <Button
                          size="sm"
                          variant="secondary"
                          loading={controlMutation.isPending}
                          onClick={() =>
                            controlMutation.mutate({
                              publicId: card.publicId,
                              payload: {
                                status: card.status === 'ACTIVE' ? 'FROZEN' : 'ACTIVE',
                              },
                            })
                          }
                        >
                          <IconSnowflake size={15} stroke={1.6} />
                          {card.status === 'ACTIVE' ? 'Freeze Card' : 'Unfreeze Card'}
                        </Button>
                        <Button
                          size="sm"
                          variant="danger"
                          loading={controlMutation.isPending}
                          onClick={() =>
                            controlMutation.mutate({
                              publicId: card.publicId,
                              payload: { status: 'BLOCKED' },
                            })
                          }
                        >
                          <IconLock size={15} stroke={1.6} />
                          Block Permanently
                        </Button>
                      </div>
                    )}
                  </CardContent>
                </Card>
              )
            })}
          </div>
        )}
      </div>

      <Modal
        open={issueOpen}
        onOpenChange={setIssueOpen}
        title="Issue Virtual Debit Card"
        description="Masked PAN only; CVV is never stored. Limit ₹1,000.00 – ₹2,00,000.00."
      >
        <form onSubmit={handleIssueSubmit} className="space-y-4">
          {issueError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {issueError}
            </p>
          )}
          <Select
            label="Link to Savings Account"
            value={selectedAccount}
            onValueChange={setAccountPublicId}
            options={activeAccounts.map((a) => ({
              value: a.publicId,
              label: `${a.accountNumberMasked} (${formatINR(a.balance)})`,
            }))}
          />
          <Input
            label="Card Label"
            placeholder="e.g., Online Shopping Card"
            value={cardLabel}
            onChange={(e) => setCardLabel(e.target.value)}
            required
          />
          <Input
            label="Daily Limit (INR)"
            value={dailyLimit}
            onChange={(e) => setDailyLimit(e.target.value)}
            required
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setIssueOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" loading={issueMutation.isPending}>
              Issue Card
            </Button>
          </div>
        </form>
      </Modal>

      <Modal
        open={editingLimitCard !== null}
        onOpenChange={(open) => {
          if (!open) setEditingLimitCard(null)
        }}
        title="Adjust Daily Card Limit"
        description={editingLimitCard ? `${editingLimitCard.cardLabel} (${editingLimitCard.cardNumberMasked})` : ''}
      >
        <form
          onSubmit={(e) => {
            e.preventDefault()
            if (editingLimitCard) {
              controlMutation.mutate({
                publicId: editingLimitCard.publicId,
                payload: { dailyLimit: nextLimitValue.trim() },
              })
            }
          }}
          className="space-y-4"
        >
          <Input
            label="Daily Limit (INR, ₹1,000 – ₹2,00,000)"
            value={nextLimitValue}
            onChange={(e) => setNextLimitValue(e.target.value)}
            required
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setEditingLimitCard(null)}>
              Cancel
            </Button>
            <Button type="submit" loading={controlMutation.isPending}>
              Save Limit
            </Button>
          </div>
        </form>
      </Modal>
    </AppShell>
  )
}

function ToggleRow({
  label,
  enabled,
  disabled,
  onToggle,
}: {
  label: string
  enabled: boolean
  disabled: boolean
  onToggle: (next: boolean) => void
}) {
  return (
    <div className="flex items-center justify-between rounded border border-rule px-3 py-2">
      <span className="text-ink-900">{label}</span>
      <Button
        size="sm"
        variant={enabled ? 'primary' : 'secondary'}
        disabled={disabled}
        onClick={() => onToggle(!enabled)}
      >
        {enabled ? 'Enabled' : 'Disabled'}
      </Button>
    </div>
  )
}
