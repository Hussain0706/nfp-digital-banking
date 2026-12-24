import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { IconChartBar } from '@tabler/icons-react'
import { extractApiError } from '../../api/client'
import {
  fetchSpendingAnalytics,
  type CategorySpendItem,
  type TopPayeeItem,
} from '../../api/phase2'
import { AppShell } from '../../components/layout/AppShell'
import {
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  DataTable,
  MoneyText,
  Select,
  Skeleton,
  StatTile,
  type DataColumn,
} from '../../components/ui'
import { formatINR } from '../../utils/formatters'

function formatCompactINR(value: number): string {
  if (value >= 100000) return `₹${(value / 100000).toFixed(1).replace(/\.0$/, '')}L`
  if (value >= 1000) return `₹${(value / 1000).toFixed(0)}K`
  return `₹${value}`
}

export function SpendingAnalyticsPage() {
  const [months, setMonths] = useState('6')

  const analyticsQuery = useQuery({
    queryKey: ['spending-analytics', months],
    queryFn: () => fetchSpendingAnalytics(Number.parseInt(months, 10)),
  })

  const data = analyticsQuery.data

  const categoryColumns: DataColumn<CategorySpendItem>[] = [
    {
      key: 'cat',
      header: 'Category',
      render: (row) => <span className="text-sm font-medium text-ink-900">{row.category}</span>,
    },
    {
      key: 'count',
      header: 'Txns',
      align: 'right',
      render: (row) => <span className="text-xs tabular-nums text-ink-600">{row.transactionCount}</span>,
    },
    {
      key: 'share',
      header: 'Share',
      align: 'right',
      render: (row) => <span className="text-xs tabular-nums text-ink-600">{row.sharePercent.toFixed(1)}%</span>,
    },
    {
      key: 'amount',
      header: 'Spent',
      align: 'right',
      render: (row) => <MoneyText amount={row.totalAmount} className="text-sm font-medium text-ink-900" />,
    },
  ]

  const payeeColumns: DataColumn<TopPayeeItem>[] = [
    {
      key: 'payee',
      header: 'Recipient',
      render: (row) => (
        <div>
          <p className="text-sm font-medium text-ink-900">{row.recipientLabel}</p>
          <p className="font-mono text-xs text-ink-600">{row.accountNumberMasked}</p>
        </div>
      ),
    },
    {
      key: 'count',
      header: 'Transfers',
      align: 'right',
      render: (row) => <span className="text-xs tabular-nums text-ink-600">{row.transferCount}</span>,
    },
    {
      key: 'total',
      header: 'Total Sent',
      align: 'right',
      render: (row) => <MoneyText amount={row.totalAmount} className="text-sm font-medium text-ink-900" />,
    },
  ]

  return (
    <AppShell breadcrumb="Spending Analytics">
      <div className="space-y-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-serif text-xl font-semibold text-navy-900">
              Income, Expense &amp; Payee Analytics
            </h2>
            <p className="text-sm text-ink-600">
              Ledger-derived cashflow trends, spending categories, and top recipients across your accounts.
            </p>
          </div>
          <div className="w-44">
            <Select
              label="Window"
              value={months}
              onValueChange={setMonths}
              options={[
                { value: '3', label: 'Last 3 Months' },
                { value: '6', label: 'Last 6 Months' },
                { value: '12', label: 'Last 12 Months' },
              ]}
            />
          </div>
        </div>

        {analyticsQuery.isError && (
          <Card className="border-status-danger bg-red-50">
            <CardContent className="py-4 text-sm text-status-danger">
              Unable to load analytics: {extractApiError(analyticsQuery.error).message}
            </CardContent>
          </Card>
        )}

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <StatTile
            label="Total Credits"
            value={data ? formatINR(data.totalIncome) : '—'}
            note={data ? `Across ${data.monthsCovered} months` : undefined}
            loading={analyticsQuery.isLoading}
          />
          <StatTile
            label="Total Outflows"
            value={data ? formatINR(data.totalExpense) : '—'}
            loading={analyticsQuery.isLoading}
          />
          <StatTile
            label="Net Savings"
            value={data ? formatINR(data.netSavings) : '—'}
            loading={analyticsQuery.isLoading}
          />
          <StatTile
            label="Savings Rate"
            value={data ? `${data.savingsRatePercent.toFixed(1)}%` : '—'}
            note="Net savings / total credits"
            loading={analyticsQuery.isLoading}
          />
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          <Card className="lg:col-span-7">
            <CardHeader className="flex flex-row items-center gap-2">
              <IconChartBar size={18} stroke={1.6} className="text-navy-900" />
              <CardTitle>Monthly Income vs Outflows</CardTitle>
            </CardHeader>
            <CardContent>
              {analyticsQuery.isLoading ? (
                <Skeleton className="h-64 w-full" />
              ) : (
                <div className="h-64 w-full">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={data?.monthlyIncomeVsExpense ?? []}>
                      <CartesianGrid stroke="#DDE1E6" vertical={false} />
                      <XAxis dataKey="month" tick={{ fill: '#4A5868', fontSize: 11 }} axisLine={{ stroke: '#DDE1E6' }} tickLine={false} />
                      <YAxis tickFormatter={formatCompactINR} tick={{ fill: '#4A5868', fontSize: 11 }} axisLine={false} tickLine={false} width={56} />
                      <Tooltip
                        formatter={(value) => formatINR(Number(value ?? 0))}
                        contentStyle={{
                          border: '1px solid #DDE1E6',
                          borderRadius: '4px',
                          backgroundColor: '#FFFFFF',
                          fontSize: '12px',
                        }}
                      />
                      <Bar dataKey="income" name="Income" fill="#1F7A4D" radius={[2, 2, 0, 0]} />
                      <Bar dataKey="expense" name="Outflow" fill="#2F5DA8" radius={[2, 2, 0, 0]} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>

          <Card className="lg:col-span-5">
            <CardHeader>
              <CardTitle>Spending by Category (Horizontal Bar)</CardTitle>
            </CardHeader>
            <CardContent>
              {analyticsQuery.isLoading ? (
                <Skeleton className="h-64 w-full" />
              ) : (data?.categories ?? []).length === 0 ? (
                <p className="py-12 text-center text-sm text-ink-600">No spending recorded in this period.</p>
              ) : (
                <div className="h-64 w-full">
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart
                      layout="vertical"
                      data={(data?.categories ?? []).slice(0, 6)}
                      margin={{ top: 4, right: 16, left: 20, bottom: 4 }}
                    >
                      <CartesianGrid stroke="#DDE1E6" horizontal={false} />
                      <XAxis type="number" tickFormatter={formatCompactINR} tick={{ fill: '#4A5868', fontSize: 11 }} axisLine={false} tickLine={false} />
                      <YAxis type="category" dataKey="category" width={95} tick={{ fill: '#14202E', fontSize: 11 }} axisLine={{ stroke: '#DDE1E6' }} tickLine={false} />
                      <Tooltip
                        formatter={(value) => formatINR(Number(value ?? 0))}
                        contentStyle={{
                          border: '1px solid #DDE1E6',
                          borderRadius: '4px',
                          backgroundColor: '#FFFFFF',
                          fontSize: '12px',
                        }}
                      />
                      <Bar dataKey="amountNumeric" name="Spent" fill="#0F2240" radius={[0, 2, 2, 0]} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </CardContent>
          </Card>
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
          <Card>
            <CardHeader>
              <CardTitle>Category Summary</CardTitle>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={categoryColumns}
                rows={data?.categories ?? []}
                getRowKey={(row) => row.category}
                loading={analyticsQuery.isLoading}
                emptyMessage="No outgoing categories yet."
              />
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Top Payees</CardTitle>
            </CardHeader>
            <CardContent>
              <DataTable
                columns={payeeColumns}
                rows={data?.topPayees ?? []}
                getRowKey={(row) => row.accountNumberMasked}
                loading={analyticsQuery.isLoading}
                emptyMessage="No beneficiary transfers recorded in this period."
              />
            </CardContent>
          </Card>
        </div>
      </div>
    </AppShell>
  )
}
