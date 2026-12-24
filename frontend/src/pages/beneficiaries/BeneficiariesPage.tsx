import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { IconTrash, IconUserPlus } from '@tabler/icons-react'
import {
  addBeneficiary,
  deleteBeneficiary,
  fetchBeneficiaries,
  type BeneficiaryItem,
  type BeneficiaryStatus,
} from '../../api/beneficiaries'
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
  useToast,
  type BadgeTone,
  type DataColumn,
} from '../../components/ui'
import { formatIST } from '../../utils/formatters'

const addBeneficiarySchema = z.object({
  beneficiaryName: z.string().trim().min(1, 'Beneficiary name is required.').max(150),
  accountNumber: z.string().trim().regex(/^\d{12}$/, 'Enter the 12-digit recipient account number.'),
  ifscCode: z.string().trim().regex(/^MTBK\d{7}$/i, 'Enter a valid NFP IFSC code (e.g. MTBK0000001).'),
  nickname: z.string().trim().max(80).optional(),
})

type AddBeneficiaryForm = z.infer<typeof addBeneficiarySchema>

function statusTone(status: BeneficiaryStatus): BadgeTone {
  switch (status) {
    case 'ACTIVE':
      return 'success'
    case 'PENDING':
      return 'warning'
    case 'BLOCKED':
      return 'danger'
  }
}

function formatCountdown(seconds: number): string {
  const mins = Math.floor(seconds / 60)
  const secs = seconds % 60
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`
}

export function BeneficiariesPage() {
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const [nowMs, setNowMs] = useState(() => Date.now())
  const [serverError, setServerError] = useState<string | null>(null)
  const [deleteTarget, setDeleteTarget] = useState<BeneficiaryItem | null>(null)

  const listQuery = useQuery({
    queryKey: ['beneficiaries'],
    queryFn: fetchBeneficiaries,
  })

  const rows = listQuery.data ?? []
  const hasPending = rows.some((r) => r.status === 'PENDING')

  useEffect(() => {
    if (!hasPending) return
    const timer = window.setInterval(() => {
      const current = Date.now()
      setNowMs(current)
      const anyExpired = rows.some(
        (r) => r.status === 'PENDING' && Date.parse(r.activeAfter) <= current,
      )
      if (anyExpired) {
        void queryClient.invalidateQueries({ queryKey: ['beneficiaries'] })
      }
    }, 1000)
    return () => window.clearInterval(timer)
  }, [hasPending, rows, queryClient])

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<AddBeneficiaryForm>({
    resolver: zodResolver(addBeneficiarySchema),
    defaultValues: {
      beneficiaryName: '',
      accountNumber: '',
      ifscCode: 'MTBK0000001',
      nickname: '',
    },
  })

  const addMutation = useMutation({
    mutationFn: addBeneficiary,
    onSuccess: (created) => {
      void queryClient.invalidateQueries({ queryKey: ['beneficiaries'] })
      reset({ beneficiaryName: '', accountNumber: '', ifscCode: 'MTBK0000001', nickname: '' })
      setServerError(null)
      pushToast({
        tone: 'info',
        title: 'Beneficiary added',
        description:
          created.status === 'PENDING'
            ? `${created.beneficiaryName} is in cooling period until ${formatIST(created.activeAfter)}.`
            : `${created.beneficiaryName} is active for transfers.`,
      })
    },
    onError: (err) => {
      setServerError(extractApiError(err).message)
    },
  })

  const deleteMutation = useMutation({
    mutationFn: deleteBeneficiary,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['beneficiaries'] })
      const name = deleteTarget?.beneficiaryName ?? 'Beneficiary'
      setDeleteTarget(null)
      pushToast({ tone: 'info', title: `${name} removed from beneficiaries` })
    },
    onError: (err) => {
      setDeleteTarget(null)
      pushToast({
        tone: 'danger',
        title: 'Unable to remove beneficiary',
        description: extractApiError(err).message,
      })
    },
  })

  const columns: DataColumn<BeneficiaryItem>[] = [
    {
      key: 'name',
      header: 'Beneficiary',
      render: (r) => (
        <div>
          <p className="font-medium text-ink-900">{r.beneficiaryName}</p>
          {r.nickname && <p className="text-xs text-ink-600">{r.nickname}</p>}
        </div>
      ),
    },
    {
      key: 'account',
      header: 'Account & IFSC',
      render: (r) => (
        <div>
          <p className="font-mono text-sm text-ink-900">{r.accountNumberMasked}</p>
          <p className="font-mono text-xs text-ink-600">{r.ifscCode}</p>
        </div>
      ),
    },
    {
      key: 'status',
      header: 'Status',
      render: (r) => <Badge tone={statusTone(r.status)}>{r.status}</Badge>,
    },
    {
      key: 'cooling',
      header: 'Cooling Period',
      render: (r) => {
        if (r.status === 'ACTIVE') {
          return <span className="text-xs text-status-success">Ready for transfers</span>
        }
        if (r.status === 'BLOCKED') {
          return <span className="text-xs text-status-danger">Blocked</span>
        }
        const remaining = Math.max(0, Math.ceil((Date.parse(r.activeAfter) - nowMs) / 1000))
        return (
          <span className="font-mono text-xs text-status-warning tabular-nums">
            {remaining > 0 ? `${formatCountdown(remaining)} remaining` : 'Activating...'}
          </span>
        )
      },
    },
    {
      key: 'actions',
      header: 'Action',
      align: 'right',
      render: (r) => (
        <Button
          size="sm"
          variant="ghost"
          onClick={(e) => {
            e.stopPropagation()
            setDeleteTarget(r)
          }}
        >
          <IconTrash size={15} stroke={1.5} aria-hidden="true" />
          Remove
        </Button>
      ),
    },
  ]

  return (
    <AppShell breadcrumb="Beneficiaries">
      <div className="space-y-8">
        <div>
          <h1 className="font-serif text-2xl font-semibold text-navy-900">Beneficiaries</h1>
          <p className="text-sm text-ink-600 mt-1">
            Add verified NFP recipients. Newly added beneficiaries remain Pending during the security
            cooling period before transfers are permitted.
          </p>
        </div>

        {/* Add Beneficiary Form */}
        <Card>
          <CardHeader>
            <CardTitle>Add New Beneficiary</CardTitle>
          </CardHeader>
          <CardContent>
            {serverError && (
              <div
                role="alert"
                className="mb-4 rounded-control border border-status-danger/40 bg-red-50 px-3 py-2 text-xs text-status-danger"
              >
                {serverError}
              </div>
            )}
            <form
              onSubmit={handleSubmit((values) => {
                setServerError(null)
                addMutation.mutate({
                  beneficiaryName: values.beneficiaryName,
                  accountNumber: values.accountNumber,
                  ifscCode: values.ifscCode.toUpperCase(),
                  nickname: values.nickname || undefined,
                })
              })}
              className="grid md:grid-cols-2 lg:grid-cols-4 gap-4 items-end"
              noValidate
            >
              <Input
                label="Recipient full name"
                placeholder="Priya Nair"
                error={errors.beneficiaryName?.message}
                {...register('beneficiaryName')}
              />
              <Input
                label="12-digit account number"
                placeholder="000184920314"
                maxLength={12}
                error={errors.accountNumber?.message}
                {...register('accountNumber')}
              />
              <Input
                label="IFSC code"
                placeholder="MTBK0000001"
                maxLength={11}
                error={errors.ifscCode?.message}
                {...register('ifscCode')}
              />
              <Input
                label="Nickname (optional)"
                placeholder="Priya"
                error={errors.nickname?.message}
                {...register('nickname')}
              />
              <div className="md:col-span-2 lg:col-span-4 flex justify-end">
                <Button type="submit" variant="primary" loading={addMutation.isPending}>
                  <IconUserPlus size={16} stroke={1.5} aria-hidden="true" />
                  Add beneficiary
                </Button>
              </div>
            </form>
          </CardContent>
        </Card>

        {/* Beneficiaries Table */}
        <DataTable
          columns={columns}
          rows={rows}
          getRowKey={(r) => r.publicId}
          loading={listQuery.isLoading}
          emptyMessage="No beneficiaries saved yet. Add a recipient above to begin."
        />
      </div>

      {/* Confirmation Dialog naming the beneficiary */}
      <Modal
        open={Boolean(deleteTarget)}
        onOpenChange={(open) => {
          if (!open) setDeleteTarget(null)
        }}
        title="Confirm beneficiary removal"
        description={
          deleteTarget
            ? `Remove ${deleteTarget.beneficiaryName} (${deleteTarget.accountNumberMasked}) from your beneficiaries?`
            : undefined
        }
        footer={
          <>
            <Button variant="secondary" onClick={() => setDeleteTarget(null)}>
              Cancel
            </Button>
            <Button
              variant="danger"
              loading={deleteMutation.isPending}
              onClick={() => {
                if (deleteTarget) deleteMutation.mutate(deleteTarget.publicId)
              }}
            >
              Remove {deleteTarget?.beneficiaryName}
            </Button>
          </>
        }
      >
        <p className="text-sm text-ink-600">
          Re-adding {deleteTarget?.beneficiaryName} later will require a new cooling period before transfers are
          allowed.
        </p>
      </Modal>
    </AppShell>
  )
}
