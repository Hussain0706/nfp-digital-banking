import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { IconPigMoney, IconPlus, IconTrash } from '@tabler/icons-react'
import { fetchMyAccounts } from '../../api/accounts'
import { extractApiError } from '../../api/client'
import {
  cancelAndReleaseGoal,
  contributeToGoal,
  createSavingsGoal,
  fetchSavingsGoals,
  type SavingsGoalItem,
  type SavingsGoalStatus,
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

function goalTone(status: SavingsGoalStatus): 'info' | 'success' | 'neutral' {
  switch (status) {
    case 'ACTIVE':
      return 'info'
    case 'COMPLETED':
      return 'success'
    case 'CANCELLED':
      return 'neutral'
  }
}

export function SavingsGoalsPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [sourceAccountId, setSourceAccountId] = useState('')
  const [name, setName] = useState('')
  const [targetAmount, setTargetAmount] = useState('')
  const [targetDate, setTargetDate] = useState('')
  const [createError, setCreateError] = useState<string | null>(null)

  const [contribGoal, setContribGoal] = useState<SavingsGoalItem | null>(null)
  const [contribAmount, setContribAmount] = useState('')
  const [contribPin, setContribPin] = useState('')
  const [idempotencyKey, setIdempotencyKey] = useState(() => crypto.randomUUID())
  const [contribError, setContribError] = useState<string | null>(null)

  const accountsQuery = useQuery({
    queryKey: ['my-accounts'],
    queryFn: fetchMyAccounts,
  })

  const goalsQuery = useQuery({
    queryKey: ['savings-goals'],
    queryFn: fetchSavingsGoals,
  })

  const activeAccounts = (accountsQuery.data ?? []).filter((a) => a.status === 'ACTIVE')
  const selectedAccountId = sourceAccountId || activeAccounts[0]?.publicId || ''

  const createMutation = useMutation({
    mutationFn: () =>
      createSavingsGoal({
        sourceAccountPublicId: selectedAccountId,
        name: name.trim(),
        targetAmount: targetAmount.trim(),
        targetDate: targetDate || undefined,
      }),
    onSuccess: (created) => {
      setName('')
      setTargetAmount('')
      setTargetDate('')
      setCreateError(null)
      void queryClient.invalidateQueries({ queryKey: ['savings-goals'] })
      pushToast({
        tone: 'success',
        title: 'Savings goal created',
        description: `Target ${formatINR(created.targetAmount)} set for ${created.name}.`,
      })
    },
    onError: (err) => {
      setCreateError(extractApiError(err).message)
    },
  })

  const contributeMutation = useMutation({
    mutationFn: async () => {
      if (!contribGoal) throw new Error('No goal selected.')
      return contributeToGoal(contribGoal.publicId, {
        amount: contribAmount.trim(),
        pin: contribPin.trim(),
        idempotencyKey,
      })
    },
    onSuccess: (updated) => {
      setContribGoal(null)
      setContribAmount('')
      setContribPin('')
      setContribError(null)
      setIdempotencyKey(crypto.randomUUID())
      void queryClient.invalidateQueries({ queryKey: ['savings-goals'] })
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      pushToast({
        tone: 'success',
        title: 'Goal funded',
        description: `${updated.name} progress is now ${updated.progressPercent.toFixed(1)}%.`,
      })
    },
    onError: (err) => {
      setContribError(extractApiError(err).message)
    },
  })

  const releaseMutation = useMutation({
    mutationFn: cancelAndReleaseGoal,
    onSuccess: (released) => {
      void queryClient.invalidateQueries({ queryKey: ['savings-goals'] })
      void queryClient.invalidateQueries({ queryKey: ['my-accounts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
      pushToast({
        tone: 'info',
        title: 'Goal funds released',
        description: `${released.name} cancelled and balance returned to your savings account.`,
      })
    },
    onError: (err) => {
      pushToast({
        tone: 'danger',
        title: 'Release failed',
        description: extractApiError(err).message,
      })
    },
  })

  function handleCreateSubmit(e: FormEvent) {
    e.preventDefault()
    if (!selectedAccountId) {
      setCreateError('An active savings account is required.')
      return
    }
    createMutation.mutate()
  }

  return (
    <AppShell breadcrumb="Savings Goals">
      <div className="space-y-6">
        <div>
          <h2 className="font-serif text-xl font-semibold text-navy-900">
            Savings Goals &amp; Dedicated Pots
          </h2>
          <p className="text-sm text-ink-600">
            Ring-fence funds for specific milestones using ledger-backed transfers from your savings account.
          </p>
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <Card className="lg:col-span-4">
            <CardHeader className="flex flex-row items-center gap-2">
              <IconPigMoney size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Create Savings Goal</CardTitle>
            </CardHeader>
            <CardContent>
              <form onSubmit={handleCreateSubmit} className="space-y-4">
                {createError && (
                  <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
                    {createError}
                  </p>
                )}
                <Select
                  label="Linked Savings Account"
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
                  label="Goal Name"
                  placeholder="e.g., Emergency Fund"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  required
                />
                <Input
                  label="Target Amount (Min ₹500.00)"
                  placeholder="25000.00"
                  value={targetAmount}
                  onChange={(e) => setTargetAmount(e.target.value)}
                  required
                />
                <Input
                  label="Optional Target Date"
                  type="date"
                  value={targetDate}
                  onChange={(e) => setTargetDate(e.target.value)}
                />
                <Button
                  type="submit"
                  className="w-full"
                  loading={createMutation.isPending}
                  disabled={activeAccounts.length === 0}
                >
                  <IconPlus size={16} stroke={1.6} />
                  Create Goal
                </Button>
              </form>
            </CardContent>
          </Card>

          <div className="lg:col-span-8 space-y-4">
            {goalsQuery.isLoading ? (
              <Skeleton className="h-44 w-full" />
            ) : (goalsQuery.data ?? []).length === 0 ? (
              <Card>
                <CardContent className="py-10 text-center text-sm text-ink-600">
                  No savings goals created yet.
                </CardContent>
              </Card>
            ) : (
              (goalsQuery.data ?? []).map((goal) => (
                <Card key={goal.publicId}>
                  <CardContent className="space-y-3 pt-5">
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div>
                        <h3 className="font-serif text-lg font-semibold text-navy-900">{goal.name}</h3>
                        <p className="text-xs text-ink-600">
                          Linked {goal.sourceAccountNumberMasked}
                          {goal.targetDate ? ` · Target ${goal.targetDate}` : ''}
                        </p>
                      </div>
                      <Badge tone={goalTone(goal.status)}>{goal.status}</Badge>
                    </div>

                    <div>
                      <div className="mb-1 flex justify-between text-xs">
                        <span className="font-medium text-ink-900 tabular-nums">
                          {formatINR(goal.currentAmount)} saved of {formatINR(goal.targetAmount)}
                        </span>
                        <span className="font-medium text-blue-600 tabular-nums">
                          {goal.progressPercent.toFixed(1)}%
                        </span>
                      </div>
                      <div className="h-2 w-full rounded bg-paper border border-rule overflow-hidden">
                        <div
                          className="h-full bg-blue-600 transition-all duration-ui"
                          style={{ width: `${Math.min(100, goal.progressPercent)}%` }}
                        />
                      </div>
                    </div>

                    {goal.status !== 'CANCELLED' && (
                      <div className="flex flex-wrap gap-2 pt-1">
                        <Button
                          size="sm"
                          variant="primary"
                          onClick={() => {
                            setContribGoal(goal)
                            setContribError(null)
                            setIdempotencyKey(crypto.randomUUID())
                          }}
                        >
                          Add Funds
                        </Button>
                        <Button
                          size="sm"
                          variant="secondary"
                          loading={releaseMutation.isPending}
                          onClick={() => releaseMutation.mutate(goal.publicId)}
                        >
                          <IconTrash size={14} stroke={1.6} />
                          Release &amp; Close
                        </Button>
                      </div>
                    )}
                  </CardContent>
                </Card>
              ))
            )}
          </div>
        </div>
      </div>

      <Modal
        open={contribGoal !== null}
        onOpenChange={(open) => {
          if (!open) setContribGoal(null)
        }}
        title="Contribute to Savings Goal"
        description={contribGoal ? `${contribGoal.name} (${formatINR(contribGoal.currentAmount)} / ${formatINR(contribGoal.targetAmount)})` : ''}
      >
        <form
          onSubmit={(e) => {
            e.preventDefault()
            contributeMutation.mutate()
          }}
          className="space-y-4"
        >
          {contribError && (
            <p className="rounded border border-status-danger bg-red-50 px-3 py-2 text-xs text-status-danger">
              {contribError}
            </p>
          )}
          <Input
            label="Contribution Amount (INR)"
            placeholder="2000.00"
            value={contribAmount}
            onChange={(e) => setContribAmount(e.target.value)}
            required
          />
          <Input
            label="Transaction PIN"
            type="password"
            inputMode="numeric"
            placeholder="4 or 6 digit PIN"
            value={contribPin}
            onChange={(e) => setContribPin(e.target.value)}
            required
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="secondary" onClick={() => setContribGoal(null)}>
              Cancel
            </Button>
            <Button type="submit" loading={contributeMutation.isPending}>
              Confirm Contribution
            </Button>
          </div>
        </form>
      </Modal>
    </AppShell>
  )
}
