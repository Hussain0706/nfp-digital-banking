import { useState } from 'react'
import { Link } from 'react-router-dom'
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
  StatTile,
  useToast,
  type DataColumn,
} from '../../components/ui'

interface SampleEntry {
  id: string
  date: string
  description: string
  reference: string
  type: 'debit' | 'credit'
  amount: string
  balance: string
}

const SAMPLE_ROWS: SampleEntry[] = [
  {
    id: '1',
    date: '04 Dec 2026',
    description: 'Salary credit — NFP Demo Payroll',
    reference: 'TXN-20261204-8A4K2M9P1Q',
    type: 'credit',
    amount: '125000.00',
    balance: '175000.00',
  },
  {
    id: '2',
    date: '04 Dec 2026',
    description: 'Internal transfer to Priya Nair',
    reference: 'TXN-20261204-7F3K9QX2A1',
    type: 'debit',
    amount: '5000.00',
    balance: '170000.00',
  },
]

const COLUMNS: DataColumn<SampleEntry>[] = [
  { key: 'date', header: 'Date', render: (r) => <span className="text-ink-600">{r.date}</span> },
  { key: 'description', header: 'Description', render: (r) => r.description },
  { key: 'reference', header: 'Reference', render: (r) => <span className="font-mono text-xs">{r.reference}</span> },
  {
    key: 'amount',
    header: 'Amount',
    align: 'right',
    render: (r) => <MoneyText amount={r.amount} kind={r.type} showTag />,
  },
  {
    key: 'balance',
    header: 'Balance',
    align: 'right',
    render: (r) => <MoneyText amount={r.balance} />,
  },
]

export function StyleguidePage() {
  const { pushToast } = useToast()
  const [selectValue, setSelectValue] = useState('savings')
  const [modalOpen, setModalOpen] = useState(false)
  const [revealed, setRevealed] = useState<string | null>(null)
  const [tableState, setTableState] = useState<'data' | 'loading' | 'empty'>('data')

  return (
    <div className="min-h-screen bg-paper text-ink-900">
      <header className="bg-navy-950 text-white border-b border-navy-700 px-6 py-4">
        <div className="max-w-[1280px] mx-auto flex items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <span className="inline-block w-2.5 h-2.5 border border-brass-500" aria-hidden="true" />
            <span className="font-serif text-xl font-semibold">NFP — Styleguide</span>
          </div>
          <Link to="/login" className="text-xs text-blue-100 hover:underline">
            Go to Sign In
          </Link>
        </div>
      </header>

      <main className="max-w-[1280px] mx-auto px-6 py-8 space-y-8">
        {/* Color Palette */}
        <Card>
          <CardHeader>
            <CardTitle>Color Tokens &amp; Typography</CardTitle>
          </CardHeader>
          <CardContent className="space-y-6">
            <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-6 gap-4">
              {[
                { name: 'navy-950', hex: '#0A1628', bg: 'bg-navy-950 text-white' },
                { name: 'navy-900', hex: '#0F2240', bg: 'bg-navy-900 text-white' },
                { name: 'blue-600', hex: '#2F5DA8', bg: 'bg-blue-600 text-white' },
                { name: 'blue-100', hex: '#E3EBF7', bg: 'bg-blue-100 text-navy-900' },
                { name: 'paper', hex: '#F7F6F2', bg: 'bg-paper text-ink-900 border border-rule' },
                { name: 'brass-500', hex: '#A8895A', bg: 'bg-white text-ink-900 border-t-2 border-brass-500' },
              ].map((token) => (
                <div key={token.name} className="rounded-control border border-rule overflow-hidden bg-white">
                  <div className={`h-12 px-3 flex items-center text-xs font-mono ${token.bg}`}>
                    {token.hex}
                  </div>
                  <div className="p-2 text-xs font-medium text-ink-900">{token.name}</div>
                </div>
              ))}
            </div>

            <div className="pt-4 border-t border-rule grid md:grid-cols-2 gap-6">
              <div className="space-y-2">
                <p className="text-label uppercase text-ink-600">Headings &amp; Figures (Source Serif 4)</p>
                <p className="font-serif text-4xl font-semibold text-navy-900 tabular-nums">₹1,25,000.00</p>
                <p className="font-serif text-2xl font-semibold text-navy-900">Page Title (28 px)</p>
                <p className="font-serif text-xl font-semibold text-navy-900">Section Heading (20 px)</p>
              </div>
              <div className="space-y-2">
                <p className="text-label uppercase text-ink-600">Interface &amp; Mono (IBM Plex)</p>
                <p className="text-base text-ink-900">Body lead copy in IBM Plex Sans (16 px)</p>
                <p className="text-sm text-ink-600">Secondary guidance text in IBM Plex Sans (14 px)</p>
                <p className="font-mono text-sm text-ink-900">TXN-20261204-7F3K9QX2A1 · MTBK0000001</p>
              </div>
            </div>
          </CardContent>
        </Card>

        {/* Buttons, Badges, StatTiles & Account Formatting */}
        <div className="grid lg:grid-cols-2 gap-6">
          <Card>
            <CardHeader>
              <CardTitle>Buttons &amp; Badges</CardTitle>
            </CardHeader>
            <CardContent className="space-y-6">
              <div className="flex flex-wrap gap-3">
                <Button variant="primary">Primary Action</Button>
                <Button variant="secondary">Secondary</Button>
                <Button variant="ghost">Ghost</Button>
                <Button variant="danger">Freeze Account</Button>
                <Button variant="primary" loading>
                  Processing
                </Button>
                <Button variant="secondary" disabled>
                  Disabled
                </Button>
              </div>
              <div className="flex flex-wrap gap-2 pt-4 border-t border-rule">
                <Badge tone="neutral">Pending KYC</Badge>
                <Badge tone="info">Cooling Period</Badge>
                <Badge tone="success">Active</Badge>
                <Badge tone="warning">Review Required</Badge>
                <Badge tone="danger">Frozen</Badge>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle>Account &amp; Money Primitives</CardTitle>
            </CardHeader>
            <CardContent className="space-y-4">
              <div className="flex items-center justify-between border-b border-rule pb-3">
                <span className="text-xs text-ink-600">Masked Account</span>
                <MaskedAccount
                  accountNumber="000184920314"
                  revealedNumber={revealed}
                  onRevealClick={() => setRevealed('000184920314')}
                />
              </div>
              <div className="flex items-center justify-between border-b border-rule pb-3">
                <span className="text-xs text-ink-600">Credit &amp; Debit Formatting</span>
                <div className="flex gap-4">
                  <MoneyText amount="50000.00" kind="credit" showTag />
                  <MoneyText amount="5000.00" kind="debit" showTag />
                </div>
              </div>
              <div className="flex flex-wrap gap-3 pt-2">
                <Button variant="secondary" size="sm" onClick={() => setModalOpen(true)}>
                  Open Confirmation Dialog
                </Button>
                <Button
                  variant="secondary"
                  size="sm"
                  onClick={() =>
                    pushToast({
                      tone: 'success',
                      title: 'Transfer completed',
                      description: 'Reference TXN-20261204-7F3K9QX2A1 recorded in ledger.',
                    })
                  }
                >
                  Trigger Success Toast
                </Button>
              </div>
            </CardContent>
          </Card>
        </div>

        {/* Inputs, Select, Skeleton, StatTiles */}
        <div className="grid md:grid-cols-3 gap-6">
          <StatTile label="Total Deposits" value={<MoneyText amount="125000.00" />} note="Month to date" />
          <StatTile label="Total Withdrawals" value={<MoneyText amount="18450.00" />} note="Month to date" />
          <StatTile label="Loading Tile" value="—" loading />
        </div>

        <Card>
          <CardHeader>
            <CardTitle>Form Controls &amp; Skeletons</CardTitle>
          </CardHeader>
          <CardContent className="grid md:grid-cols-3 gap-6">
            <Input label="Account Holder Name" placeholder="Aarav Sharma" hint="As registered on KYC" />
            <Input
              label="Transfer Amount (INR)"
              defaultValue="-500"
              error="Amount must be greater than ₹0.00."
            />
            <Select
              label="Account Type"
              value={selectValue}
              onValueChange={setSelectValue}
              options={[
                { value: 'savings', label: 'Savings Account (MTBK)' },
                { value: 'fd', label: 'Fixed Deposit' },
              ]}
            />
            <div className="md:col-span-3 space-y-2 pt-2">
              <p className="text-label uppercase text-ink-600">Skeleton Placeholder</p>
              <Skeleton className="h-4 w-2/3" />
              <Skeleton className="h-4 w-1/2" />
            </div>
          </CardContent>
        </Card>

        {/* Statement DataTable States */}
        <div className="space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="font-serif text-xl font-semibold text-navy-900">Statement DataTable States</h2>
            <div className="flex gap-2">
              <Button
                size="sm"
                variant={tableState === 'data' ? 'primary' : 'secondary'}
                onClick={() => setTableState('data')}
              >
                Data
              </Button>
              <Button
                size="sm"
                variant={tableState === 'loading' ? 'primary' : 'secondary'}
                onClick={() => setTableState('loading')}
              >
                Loading
              </Button>
              <Button
                size="sm"
                variant={tableState === 'empty' ? 'primary' : 'secondary'}
                onClick={() => setTableState('empty')}
              >
                Empty
              </Button>
            </div>
          </div>

          <DataTable
            columns={COLUMNS}
            rows={tableState === 'empty' ? [] : SAMPLE_ROWS}
            getRowKey={(r) => r.id}
            loading={tableState === 'loading'}
            emptyMessage="No ledger entries exist for the selected statement window."
            emptyAction={
              <Button size="sm" variant="secondary" onClick={() => setTableState('data')}>
                Restore sample entries
              </Button>
            }
          />
        </div>
      </main>

      <Modal
        open={modalOpen}
        onOpenChange={setModalOpen}
        title="Confirm beneficiary removal"
        description="This action marks the payee as removed from your active list."
        footer={
          <>
            <Button variant="secondary" onClick={() => setModalOpen(false)}>
              Cancel
            </Button>
            <Button
              variant="danger"
              onClick={() => {
                setModalOpen(false)
                pushToast({ tone: 'info', title: 'Dialog confirmed' })
              }}
            >
              Confirm removal
            </Button>
          </>
        }
      >
        <p className="text-sm text-ink-600">
          Removing Priya Nair (•••• 9042) takes effect immediately. Existing transaction history remains unchanged.
        </p>
      </Modal>
    </div>
  )
}
