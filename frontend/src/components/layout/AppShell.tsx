import { useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { NavLink, useNavigate } from 'react-router-dom'
import * as DropdownMenu from '@radix-ui/react-dropdown-menu'
import {
  IconArrowsLeftRight,
  IconBell,
  IconBuildingBank,
  IconCalendarRepeat,
  IconCertificate,
  IconChartBar,
  IconCreditCard,
  IconFileText,
  IconHome,
  IconId,
  IconLayoutGrid,
  IconLogout,
  IconMessageCircle,
  IconPigMoney,
  IconReceipt,
  IconSearch,
  IconShieldCheck,
  IconUserPlus,
  IconUsers,
  IconChevronDown,
} from '@tabler/icons-react'
import type { RoleName } from '../../api/auth'
import type { NotificationItem } from '../../api/dashboard'
import {
  fetchNotifications,
  fetchUnreadNotificationCount,
  markAllNotificationsRead,
  markNotificationRead,
} from '../../api/profileAndNotifications'
import { useAuth } from '../../context/AuthContext'
import { formatIST } from '../../utils/formatters'

interface NavItem {
  to: string
  label: string
  icon: typeof IconHome
  roles: RoleName[]
}

const NAV_ITEMS: NavItem[] = [
  { to: '/dashboard', label: 'Overview', icon: IconHome, roles: ['CUSTOMER', 'EMPLOYEE', 'ADMIN'] },
  { to: '/accounts', label: 'Accounts & KYC', icon: IconBuildingBank, roles: ['CUSTOMER'] },
  { to: '/beneficiaries', label: 'Beneficiaries', icon: IconUserPlus, roles: ['CUSTOMER'] },
  { to: '/transfers', label: 'Transfers', icon: IconArrowsLeftRight, roles: ['CUSTOMER'] },
  { to: '/scheduled-transfers', label: 'Scheduled Transfers', icon: IconCalendarRepeat, roles: ['CUSTOMER'] },
  { to: '/transactions', label: 'Transactions', icon: IconReceipt, roles: ['CUSTOMER'] },
  { to: '/statements', label: 'Statements', icon: IconFileText, roles: ['CUSTOMER'] },
  { to: '/deposits', label: 'Fixed Deposits', icon: IconCertificate, roles: ['CUSTOMER'] },
  { to: '/goals', label: 'Savings Goals', icon: IconPigMoney, roles: ['CUSTOMER'] },
  { to: '/cards', label: 'Virtual Cards', icon: IconCreditCard, roles: ['CUSTOMER'] },
  { to: '/analytics', label: 'Analytics', icon: IconChartBar, roles: ['CUSTOMER'] },
  { to: '/support', label: 'Support', icon: IconMessageCircle, roles: ['CUSTOMER'] },
  { to: '/employee/kyc', label: 'KYC Queue', icon: IconId, roles: ['EMPLOYEE', 'ADMIN'] },
  { to: '/employee/customers', label: 'Customers & Freeze', icon: IconUsers, roles: ['EMPLOYEE', 'ADMIN'] },
  { to: '/employee/tickets', label: 'Ticket Inbox', icon: IconMessageCircle, roles: ['EMPLOYEE', 'ADMIN'] },
  { to: '/admin/dashboard', label: 'Admin Console', icon: IconLayoutGrid, roles: ['ADMIN'] },
  { to: '/admin/users', label: 'User Directory', icon: IconUsers, roles: ['ADMIN'] },
  { to: '/admin/audit-logs', label: 'Audit Logs', icon: IconShieldCheck, roles: ['ADMIN'] },
  { to: '/profile', label: 'Profile & Security', icon: IconShieldCheck, roles: ['CUSTOMER', 'EMPLOYEE', 'ADMIN'] },
]

export function AppShell({ breadcrumb, children }: { breadcrumb: string; children: ReactNode }) {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const [searchRef, setSearchRef] = useState('')
  const [unreadCount, setUnreadCount] = useState(0)
  const [bellOpen, setBellOpen] = useState(false)
  const [bellItems, setBellItems] = useState<NotificationItem[]>([])

  useEffect(() => {
    if (!user) return
    let active = true
    const loadCount = () => {
      void fetchUnreadNotificationCount()
        .then((count) => {
          if (active) setUnreadCount(count)
        })
        .catch(() => {})
    }
    loadCount()
    const timer = window.setInterval(loadCount, 30000)
    return () => {
      active = false
      window.clearInterval(timer)
    }
  }, [user])

  useEffect(() => {
    if (!bellOpen || !user) return
    let active = true
    void fetchNotifications(0, 6, false)
      .then((res) => {
        if (active) setBellItems(res.content)
      })
      .catch(() => {})
    return () => {
      active = false
    }
  }, [bellOpen, user])

  const visibleNav = NAV_ITEMS.filter((item) =>
    user ? item.roles.some((r) => user.roles.includes(r)) : false,
  )
  const primaryRole = user?.roles[0] ?? 'CUSTOMER'

  function handleReferenceSearch(e: FormEvent) {
    e.preventDefault()
    const trimmed = searchRef.trim()
    if (!trimmed) return
    navigate(`/transactions?reference=${encodeURIComponent(trimmed)}`)
  }

  return (
    <div className="min-h-screen flex bg-paper text-ink-900">
      {/* Desktop (1280px+: 248px) and Tablet (768-1279px: 68px icon rail) sidebar */}
      <aside className="hidden md:flex md:flex-col md:w-[68px] xl:w-[248px] shrink-0 bg-navy-950 text-white border-r border-navy-700 sticky top-0 h-screen">
        <div className="h-16 px-4 xl:px-6 flex items-center gap-3 border-b border-navy-700">
          <span
            className="inline-block w-2.5 h-2.5 shrink-0 border border-brass-500"
            aria-hidden="true"
          />
          <span className="hidden xl:inline font-serif text-base font-semibold tracking-tight">
            NFP
          </span>
        </div>

        <nav aria-label="Primary navigation" className="flex-1 py-4 space-y-1 overflow-y-auto">
          {visibleNav.map((item) => {
            const Icon = item.icon
            return (
              <NavLink
                key={item.to}
                to={item.to}
                title={item.label}
                className={({ isActive }) =>
                  [
                    'flex items-center gap-3 px-4 xl:px-6 py-2.5 text-sm transition-colors duration-ui ease-out border-l-2',
                    isActive
                      ? 'border-blue-600 bg-navy-900 text-white font-medium'
                      : 'border-transparent text-ink-400 hover:text-white hover:bg-navy-900/60',
                  ].join(' ')
                }
              >
                <Icon size={18} stroke={1.5} className="shrink-0" aria-hidden="true" />
                <span className="hidden xl:inline truncate">{item.label}</span>
              </NavLink>
            )
          })}
        </nav>

        <div className="p-4 xl:px-6 border-t border-navy-700 text-xs">
          <p className="hidden xl:block font-medium text-white truncate">
            {user ? `${user.firstName} ${user.lastName}` : 'Guest'}
          </p>
          <p className="hidden xl:block text-label uppercase text-ink-400 mt-0.5">
            {primaryRole}
          </p>
          <p className="hidden xl:block text-[11px] text-ink-400 mt-2">
            Last sign-in: {formatIST(user?.lastLoginAt)}
          </p>
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex-1 min-w-0 flex flex-col justify-between pb-16 md:pb-0">
        <div>
          <header className="h-16 bg-white border-b border-rule px-4 sm:px-8 flex items-center justify-between gap-4 sticky top-0 z-30">
            <div className="flex items-center gap-2 text-sm min-w-0">
              <span className="text-ink-400 hidden sm:inline">NFP Portal</span>
              <span className="text-ink-400 hidden sm:inline">/</span>
              <span className="font-medium text-navy-900 truncate">{breadcrumb}</span>
            </div>

            <div className="flex items-center gap-3 sm:gap-4">
              <form onSubmit={handleReferenceSearch} className="hidden sm:block relative">
                <IconSearch
                  size={16}
                  stroke={1.5}
                  className="absolute left-3 top-1/2 -translate-y-1/2 text-ink-400"
                  aria-hidden="true"
                />
                <input
                  type="search"
                  value={searchRef}
                  onChange={(e) => setSearchRef(e.target.value)}
                  placeholder="Search TXN reference"
                  aria-label="Search transaction reference"
                  className="h-9 w-52 lg:w-64 rounded-control border border-rule bg-paper pl-9 pr-3 text-xs font-mono text-ink-900 placeholder:font-sans placeholder:text-ink-400 focus:outline-none focus:ring-2 focus:ring-blue-600 focus:bg-white"
                />
              </form>

              <DropdownMenu.Root open={bellOpen} onOpenChange={setBellOpen}>
                <DropdownMenu.Trigger asChild>
                  <button
                    type="button"
                    aria-label="Notifications"
                    className="relative p-2 rounded-control text-ink-600 hover:bg-paper hover:text-navy-900 focus:outline-none focus:ring-2 focus:ring-blue-600"
                  >
                    <IconBell size={18} stroke={1.5} aria-hidden="true" />
                    {unreadCount > 0 && (
                      <span className="absolute -top-0.5 -right-0.5 min-w-[16px] h-4 px-1 rounded-full bg-blue-600 text-white text-[10px] font-medium flex items-center justify-center tabular-nums">
                        {unreadCount > 99 ? '99+' : unreadCount}
                      </span>
                    )}
                    <span className="sr-only">{unreadCount} unread notifications</span>
                  </button>
                </DropdownMenu.Trigger>
                <DropdownMenu.Portal>
                  <DropdownMenu.Content
                    align="end"
                    sideOffset={6}
                    className="z-50 w-80 rounded-control bg-white border border-rule shadow-overlay py-1 text-xs"
                  >
                    <div className="px-3 py-2 border-b border-rule flex items-center justify-between">
                      <span className="font-medium text-ink-900">Notifications</span>
                      {unreadCount > 0 && (
                        <button
                          type="button"
                          onClick={() => {
                            void markAllNotificationsRead().then(() => {
                              setUnreadCount(0)
                              setBellItems((prev) => prev.map((n) => ({ ...n, read: true })))
                            })
                          }}
                          className="text-blue-600 hover:underline"
                        >
                          Mark all read
                        </button>
                      )}
                    </div>
                    <div className="max-h-72 overflow-y-auto divide-y divide-rule">
                      {bellItems.length === 0 ? (
                        <p className="px-3 py-4 text-center text-ink-400">No notifications yet.</p>
                      ) : (
                        bellItems.map((n) => (
                          <div
                            key={n.publicId}
                            className={`px-3 py-2.5 ${n.read ? 'bg-white' : 'bg-paper'}`}
                          >
                            <div className="flex items-start justify-between gap-2">
                              <p className="font-medium text-ink-900">{n.title}</p>
                              {!n.read && (
                                <button
                                  type="button"
                                  onClick={() => {
                                    void markNotificationRead(n.publicId).then(() => {
                                      setUnreadCount((c) => Math.max(0, c - 1))
                                      setBellItems((prev) =>
                                        prev.map((item) =>
                                          item.publicId === n.publicId ? { ...item, read: true } : item,
                                        ),
                                      )
                                    })
                                  }}
                                  className="text-[11px] text-blue-600 hover:underline shrink-0"
                                >
                                  Read
                                </button>
                              )}
                            </div>
                            <p className="text-ink-600 mt-0.5">{n.message}</p>
                            <p className="text-[10px] text-ink-400 mt-1">{formatIST(n.createdAt)}</p>
                          </div>
                        ))
                      )}
                    </div>
                    <div className="px-3 py-2 border-t border-rule text-center">
                      <button
                        type="button"
                        onClick={() => {
                          setBellOpen(false)
                          navigate('/profile?tab=notifications')
                        }}
                        className="text-blue-600 font-medium hover:underline"
                      >
                        Open notification inbox
                      </button>
                    </div>
                  </DropdownMenu.Content>
                </DropdownMenu.Portal>
              </DropdownMenu.Root>

              <DropdownMenu.Root>
                <DropdownMenu.Trigger asChild>
                  <button
                    type="button"
                    className="inline-flex items-center gap-2 rounded-control border border-rule bg-white px-3 py-1.5 text-xs font-medium text-ink-900 hover:bg-paper focus:outline-none focus:ring-2 focus:ring-blue-600"
                  >
                    <span className="truncate max-w-[120px]">
                      {user ? user.firstName : 'Account'}
                    </span>
                    <IconChevronDown size={14} stroke={1.5} aria-hidden="true" />
                  </button>
                </DropdownMenu.Trigger>
                <DropdownMenu.Portal>
                  <DropdownMenu.Content
                    align="end"
                    sideOffset={6}
                    className="z-50 w-52 rounded-control bg-white border border-rule shadow-overlay py-1 text-sm"
                  >
                    <div className="px-3 py-2 border-b border-rule">
                      <p className="font-medium text-ink-900 truncate">
                        {user ? `${user.firstName} ${user.lastName}` : ''}
                      </p>
                      <p className="text-xs text-ink-600 truncate">{user?.emailMasked}</p>
                    </div>
                    <DropdownMenu.Item
                      onSelect={() => navigate('/profile')}
                      className="px-3 py-2 text-ink-900 cursor-pointer outline-none data-[highlighted]:bg-blue-100"
                    >
                      Profile &amp; security
                    </DropdownMenu.Item>
                    <DropdownMenu.Item
                      onSelect={() => navigate('/dev/styleguide')}
                      className="px-3 py-2 text-ink-900 cursor-pointer outline-none data-[highlighted]:bg-blue-100"
                    >
                      Design styleguide
                    </DropdownMenu.Item>
                    <DropdownMenu.Separator className="my-1 h-px bg-rule" />
                    <DropdownMenu.Item
                      onSelect={() => void logout()}
                      className="px-3 py-2 text-status-danger cursor-pointer outline-none data-[highlighted]:bg-red-50 flex items-center gap-2"
                    >
                      <IconLogout size={16} stroke={1.5} aria-hidden="true" />
                      Sign out
                    </DropdownMenu.Item>
                  </DropdownMenu.Content>
                </DropdownMenu.Portal>
              </DropdownMenu.Root>
            </div>
          </header>

          <main className="max-w-[1280px] mx-auto px-4 sm:px-8 py-8">{children}</main>
        </div>

        <footer className="border-t border-rule bg-white px-4 sm:px-8 py-4 text-xs text-ink-600 flex flex-wrap items-center justify-between gap-2">
          <span>Simulated banking application. No real money.</span>
          <span className="font-mono text-ink-400">IFSC MTBK0000001</span>
        </footer>
      </div>

      {/* Mobile bottom tab bar (< 768px) */}
      <nav
        aria-label="Mobile navigation"
        className="md:hidden fixed bottom-0 inset-x-0 z-40 h-16 bg-white border-t border-rule grid grid-cols-4"
      >
        <NavLink
          to="/dashboard"
          className={({ isActive }) =>
            `flex flex-col items-center justify-center gap-1 text-[11px] ${
              isActive ? 'text-blue-600 font-medium' : 'text-ink-600'
            }`
          }
        >
          <IconHome size={18} stroke={1.5} />
          Home
        </NavLink>
        <NavLink
          to="/transfers"
          className={({ isActive }) =>
            `flex flex-col items-center justify-center gap-1 text-[11px] ${
              isActive ? 'text-blue-600 font-medium' : 'text-ink-600'
            }`
          }
        >
          <IconArrowsLeftRight size={18} stroke={1.5} />
          Pay
        </NavLink>
        <NavLink
          to="/transactions"
          className={({ isActive }) =>
            `flex flex-col items-center justify-center gap-1 text-[11px] ${
              isActive ? 'text-blue-600 font-medium' : 'text-ink-600'
            }`
          }
        >
          <IconReceipt size={18} stroke={1.5} />
          Activity
        </NavLink>
        <NavLink
          to="/profile"
          className={({ isActive }) =>
            `flex flex-col items-center justify-center gap-1 text-[11px] ${
              isActive ? 'text-blue-600 font-medium' : 'text-ink-600'
            }`
          }
        >
          <IconShieldCheck size={18} stroke={1.5} />
          More
        </NavLink>
      </nav>
    </div>
  )
}
