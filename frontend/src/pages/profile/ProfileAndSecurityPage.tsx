import { useEffect, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  IconBell,
  IconCheck,
  IconDeviceDesktop,
  IconKey,
  IconLock,
  IconTrash,
  IconUser,
} from '@tabler/icons-react'
import {
  fetchNotificationPreferences,
  updateNotificationPreferences,
} from '../../api/phase2'
import { extractApiError } from '../../api/client'
import {
  changePassword,
  fetchActiveSessions,
  fetchNotifications,
  fetchProfile,
  markAllNotificationsRead,
  markNotificationRead,
  requestPinResetOtp,
  resetPinWithOtp,
  revokeSession,
  setOrChangePin,
  updateProfile,
} from '../../api/profileAndNotifications'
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
  Skeleton,
  useToast,
} from '../../components/ui'
import { useAuth } from '../../context/AuthContext'
import { formatIST } from '../../utils/formatters'

type TabId = 'personal' | 'password' | 'pin' | 'sessions' | 'notifications'

export function ProfileAndSecurityPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { hasRole } = useAuth()
  const queryClient = useQueryClient()
  const { pushToast } = useToast()

  const isCustomer = hasRole('CUSTOMER')
  const initialTab = (searchParams.get('tab') as TabId | null) ?? 'personal'
  const [activeTab, setActiveTab] = useState<TabId>(initialTab)

  useEffect(() => {
    const t = searchParams.get('tab') as TabId | null
    if (t && ['personal', 'password', 'pin', 'sessions', 'notifications'].includes(t)) {
      setActiveTab(t)
    }
  }, [searchParams])

  function selectTab(tab: TabId) {
    setActiveTab(tab)
    setSearchParams(tab === 'personal' ? {} : { tab })
  }

  const profileQuery = useQuery({
    queryKey: ['user-profile'],
    queryFn: fetchProfile,
  })
  const sessionsQuery = useQuery({
    queryKey: ['active-sessions'],
    queryFn: fetchActiveSessions,
    enabled: activeTab === 'sessions',
  })

  const [notifPage, setNotifPage] = useState(0)
  const notificationsQuery = useQuery({
    queryKey: ['notifications-inbox', notifPage],
    queryFn: () => fetchNotifications(notifPage, 15, false),
    enabled: activeTab === 'notifications',
  })

  const prefsQuery = useQuery({
    queryKey: ['notification-preferences'],
    queryFn: fetchNotificationPreferences,
    enabled: activeTab === 'notifications',
  })

  const updatePrefMutation = useMutation({
    mutationFn: updateNotificationPreferences,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notification-preferences'] })
      pushToast({ tone: 'success', title: 'Notification preferences saved' })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Update failed', description: extractApiError(err).message })
    },
  })

  // Personal details form state
  const [firstName, setFirstName] = useState('')
  const [lastName, setLastName] = useState('')
  const [phone, setPhone] = useState('')
  const [dateOfBirth, setDateOfBirth] = useState('')
  const [addressLine, setAddressLine] = useState('')
  const [city, setCity] = useState('')
  const [stateVal, setStateVal] = useState('')
  const [postalCode, setPostalCode] = useState('')
  const [profileError, setProfileError] = useState<string | null>(null)

  useEffect(() => {
    const p = profileQuery.data
    if (!p) return
    setFirstName(p.firstName)
    setLastName(p.lastName)
    setPhone(p.phone || '')
    setDateOfBirth(p.dateOfBirth || '')
    setAddressLine(p.addressLine || '')
    setCity(p.city || '')
    setStateVal(p.state || '')
    setPostalCode(p.postalCode || '')
  }, [profileQuery.data])

  const updateProfileMutation = useMutation({
    mutationFn: () =>
      updateProfile({
        firstName: firstName.trim(),
        lastName: lastName.trim(),
        phone: phone.trim(),
        dateOfBirth: dateOfBirth || null,
        addressLine,
        city,
        state: stateVal,
        postalCode,
      }),
    onSuccess: () => {
      setProfileError(null)
      pushToast({
        tone: 'success',
        title: 'Personal details saved',
        description: 'Your profile information has been updated.',
      })
      void queryClient.invalidateQueries({ queryKey: ['user-profile'] })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setProfileError(apiErr.message)
      pushToast({ tone: 'danger', title: 'Update failed', description: apiErr.message })
    },
  })

  // Change password form state
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [passwordError, setPasswordError] = useState<string | null>(null)

  const changePasswordMutation = useMutation({
    mutationFn: () => changePassword({ currentPassword, newPassword }),
    onSuccess: (res) => {
      setPasswordError(null)
      setCurrentPassword('')
      setNewPassword('')
      setConfirmPassword('')
      pushToast({ tone: 'success', title: 'Password updated', description: res.message })
      void queryClient.invalidateQueries({ queryKey: ['user-profile'] })
      void queryClient.invalidateQueries({ queryKey: ['active-sessions'] })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setPasswordError(apiErr.message)
      pushToast({ tone: 'danger', title: 'Password change failed', description: apiErr.message })
    },
  })

  function handlePasswordSubmit(e: FormEvent) {
    e.preventDefault()
    setPasswordError(null)
    if (newPassword.length < 12) {
      setPasswordError('New password must be at least 12 characters.')
      return
    }
    if (newPassword !== confirmPassword) {
      setPasswordError('New password and confirmation do not match.')
      return
    }
    changePasswordMutation.mutate()
  }

  // Transaction PIN form + OTP Reset state
  const [currentPin, setCurrentPin] = useState('')
  const [newPin, setNewPin] = useState('')
  const [pinError, setPinError] = useState<string | null>(null)
  const [pinOtpSent, setPinOtpSent] = useState(false)
  const [pinResetOtp, setPinResetOtp] = useState('')
  const [pinResetValue, setPinResetValue] = useState('')

  const setPinMutation = useMutation({
    mutationFn: () =>
      setOrChangePin({
        pin: newPin.trim(),
        currentPin: profileQuery.data?.pinSet ? currentPin.trim() : undefined,
      }),
    onSuccess: (res) => {
      setPinError(null)
      setCurrentPin('')
      setNewPin('')
      pushToast({ tone: 'success', title: 'Transaction PIN saved', description: res.message })
      void queryClient.invalidateQueries({ queryKey: ['user-profile'] })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setPinError(apiErr.message)
      pushToast({ tone: 'danger', title: 'PIN update failed', description: apiErr.message })
    },
  })

  const sendPinOtpMutation = useMutation({
    mutationFn: requestPinResetOtp,
    onSuccess: (res) => {
      setPinError(null)
      setPinOtpSent(true)
      pushToast({ tone: 'success', title: 'Reset code sent', description: res.message })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setPinError(apiErr.message)
      pushToast({ tone: 'danger', title: 'Request failed', description: apiErr.message })
    },
  })

  const resetPinMutation = useMutation({
    mutationFn: () =>
      resetPinWithOtp({
        otp: pinResetOtp.trim(),
        newPin: pinResetValue.trim(),
      }),
    onSuccess: (res) => {
      setPinError(null)
      setPinOtpSent(false)
      setPinResetOtp('')
      setPinResetValue('')
      pushToast({ tone: 'success', title: 'Transaction PIN reset', description: res.message })
      void queryClient.invalidateQueries({ queryKey: ['user-profile'] })
    },
    onError: (err) => {
      const apiErr = extractApiError(err)
      setPinError(apiErr.message)
      pushToast({ tone: 'danger', title: 'PIN reset failed', description: apiErr.message })
    },
  })

  const revokeSessionMutation = useMutation({
    mutationFn: revokeSession,
    onSuccess: () => {
      pushToast({
        tone: 'success',
        title: 'Session revoked',
        description: 'Selected refresh session has been signed out.',
      })
      void queryClient.invalidateQueries({ queryKey: ['active-sessions'] })
      void queryClient.invalidateQueries({ queryKey: ['user-profile'] })
    },
    onError: (err) => {
      pushToast({ tone: 'danger', title: 'Revoke failed', description: extractApiError(err).message })
    },
  })

  const markReadMutation = useMutation({
    mutationFn: markNotificationRead,
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications-inbox'] })
      void queryClient.invalidateQueries({ queryKey: ['unread-notifications-count'] })
      void queryClient.invalidateQueries({ queryKey: ['header-notifications'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
    },
  })

  const markAllMutation = useMutation({
    mutationFn: markAllNotificationsRead,
    onSuccess: (res) => {
      pushToast({ tone: 'success', title: 'Inbox cleared', description: res.message })
      void queryClient.invalidateQueries({ queryKey: ['notifications-inbox'] })
      void queryClient.invalidateQueries({ queryKey: ['unread-notifications-count'] })
      void queryClient.invalidateQueries({ queryKey: ['header-notifications'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-dashboard'] })
    },
  })

  const tabs: Array<{ id: TabId; label: string; icon: typeof IconUser; show: boolean }> = [
    { id: 'personal', label: 'Personal details', icon: IconUser, show: true },
    { id: 'password', label: 'Password', icon: IconKey, show: true },
    { id: 'pin', label: 'Transaction PIN', icon: IconLock, show: isCustomer },
    { id: 'sessions', label: 'Active sessions', icon: IconDeviceDesktop, show: true },
    { id: 'notifications', label: 'Notifications', icon: IconBell, show: true },
  ]

  const profile = profileQuery.data

  return (
    <AppShell breadcrumb="Profile & Security">
      <div className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-label uppercase text-ink-600">Account Security Center</p>
            <h1 className="font-serif text-3xl text-navy-900 mt-1">Profile &amp; security settings</h1>
            <p className="text-sm text-ink-600 mt-1">
              Manage your contact details, password, transaction PIN, active sessions, and alert inbox.
            </p>
          </div>
          {profile && (
            <div className="text-right text-xs text-ink-600">
              <p>Last login (IST): {formatIST(profile.lastLoginAt)}</p>
              <p className="mt-0.5 font-mono text-ink-400">{profile.emailMasked}</p>
            </div>
          )}
        </div>

        {/* Horizontal Tab Bar */}
        <div role="tablist" aria-label="Profile & Security sections" className="flex flex-wrap gap-2 border-b border-rule pb-3">
          {tabs
            .filter((t) => t.show)
            .map((tab) => {
              const Icon = tab.icon
              const selected = activeTab === tab.id
              return (
                <button
                  key={tab.id}
                  role="tab"
                  type="button"
                  aria-selected={selected}
                  onClick={() => selectTab(tab.id)}
                  className={[
                    'inline-flex items-center gap-2 px-3.5 py-2 rounded-control text-xs font-medium border transition-colors duration-ui ease-out',
                    selected
                      ? 'bg-navy-900 text-white border-navy-900'
                      : 'bg-white text-ink-900 border-rule hover:bg-paper',
                  ].join(' ')}
                >
                  <Icon size={15} stroke={1.5} aria-hidden="true" />
                  {tab.label}
                </button>
              )
            })}
        </div>

        {profileQuery.isLoading ? (
          <Skeleton className="h-72 w-full" />
        ) : (
          <>
            {/* Tab 1: Personal Details */}
            {activeTab === 'personal' && profile && (
              <Card>
                <CardHeader className="flex flex-row items-center justify-between gap-4">
                  <CardTitle>Personal Details</CardTitle>
                  <Badge tone={profile.kycStatus === 'APPROVED' ? 'success' : 'warning'}>
                    KYC: {profile.kycStatus}
                  </Badge>
                </CardHeader>
                <CardContent>
                  <form
                    onSubmit={(e) => {
                      e.preventDefault()
                      updateProfileMutation.mutate()
                    }}
                    className="space-y-4"
                  >
                    {profileError && (
                      <div className="p-3 border border-status-danger rounded-control text-sm text-status-danger">
                        {profileError}
                      </div>
                    )}
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                      <Input
                        label="First name"
                        value={firstName}
                        onChange={(e) => setFirstName(e.target.value)}
                      />
                      <Input
                        label="Last name"
                        value={lastName}
                        onChange={(e) => setLastName(e.target.value)}
                      />
                      <Input
                        label="Mobile number"
                        value={phone}
                        onChange={(e) => setPhone(e.target.value)}
                        placeholder="+919876543210"
                      />
                      <Input
                        label="Date of birth"
                        type="date"
                        value={dateOfBirth}
                        onChange={(e) => setDateOfBirth(e.target.value)}
                      />
                      <div className="md:col-span-2">
                        <Input
                          label="Address line"
                          value={addressLine}
                          onChange={(e) => setAddressLine(e.target.value)}
                          placeholder="Street address"
                        />
                      </div>
                      <Input
                        label="City"
                        value={city}
                        onChange={(e) => setCity(e.target.value)}
                      />
                      <div className="grid grid-cols-2 gap-3">
                        <Input
                          label="State"
                          value={stateVal}
                          onChange={(e) => setStateVal(e.target.value)}
                        />
                        <Input
                          label="Postal code"
                          maxLength={6}
                          value={postalCode}
                          onChange={(e) => setPostalCode(e.target.value)}
                          placeholder="560001"
                        />
                      </div>
                    </div>
                    <div className="flex justify-end pt-2">
                      <Button type="submit" variant="primary" loading={updateProfileMutation.isPending}>
                        Save personal details
                      </Button>
                    </div>
                  </form>
                </CardContent>
              </Card>
            )}

            {/* Tab 2: Change Password */}
            {activeTab === 'password' && (
              <Card>
                <CardHeader>
                  <CardTitle>Change Login Password</CardTitle>
                </CardHeader>
                <CardContent>
                  <form onSubmit={handlePasswordSubmit} className="max-w-md space-y-4">
                    {passwordError && (
                      <div className="p-3 border border-status-danger rounded-control text-sm text-status-danger">
                        {passwordError}
                      </div>
                    )}
                    <Input
                      label="Current password"
                      type="password"
                      value={currentPassword}
                      onChange={(e) => setCurrentPassword(e.target.value)}
                    />
                    <Input
                      label="New password"
                      type="password"
                      value={newPassword}
                      onChange={(e) => setNewPassword(e.target.value)}
                      hint="Minimum 12 characters with mixed case, digit, and special symbol."
                    />
                    <Input
                      label="Confirm new password"
                      type="password"
                      value={confirmPassword}
                      onChange={(e) => setConfirmPassword(e.target.value)}
                    />
                    <Button type="submit" variant="primary" loading={changePasswordMutation.isPending}>
                      Update password
                    </Button>
                  </form>
                </CardContent>
              </Card>
            )}

            {/* Tab 3: Transaction PIN & OTP Unlock */}
            {activeTab === 'pin' && isCustomer && profile && (
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                <Card>
                  <CardHeader className="flex flex-row items-center justify-between gap-4">
                    <CardTitle>{profile.pinSet ? 'Change Transaction PIN' : 'Set Transaction PIN'}</CardTitle>
                    <Badge tone={profile.pinLocked ? 'danger' : profile.pinSet ? 'success' : 'warning'}>
                      {profile.pinLocked ? 'LOCKED' : profile.pinSet ? 'ACTIVE' : 'NOT SET'}
                    </Badge>
                  </CardHeader>
                  <CardContent>
                    <form
                      onSubmit={(e) => {
                        e.preventDefault()
                        setPinMutation.mutate()
                      }}
                      className="space-y-4"
                    >
                      {pinError && (
                        <div className="p-3 border border-status-danger rounded-control text-sm text-status-danger">
                          {pinError}
                        </div>
                      )}
                      {profile.pinSet && (
                        <Input
                          label="Current PIN"
                          type="password"
                          inputMode="numeric"
                          maxLength={6}
                          disabled={profile.pinLocked}
                          value={currentPin}
                          onChange={(e) => setCurrentPin(e.target.value)}
                          placeholder="••••"
                        />
                      )}
                      <Input
                        label="New transaction PIN (4 or 6 digits)"
                        type="password"
                        inputMode="numeric"
                        maxLength={6}
                        disabled={profile.pinLocked}
                        value={newPin}
                        onChange={(e) => setNewPin(e.target.value)}
                        placeholder="••••"
                      />
                      <Button
                        type="submit"
                        variant="primary"
                        disabled={profile.pinLocked}
                        loading={setPinMutation.isPending}
                      >
                        Save transaction PIN
                      </Button>
                    </form>
                  </CardContent>
                </Card>

                <Card>
                  <CardHeader>
                    <CardTitle>Forgot or Unlock Transaction PIN (Email OTP)</CardTitle>
                  </CardHeader>
                  <CardContent className="space-y-4 text-sm">
                    <p className="text-ink-600 text-xs">
                      If your transaction PIN is locked after three wrong entries (or forgotten), request a single-use 6-digit verification code sent to {profile.emailMasked}.
                    </p>
                    <Button
                      type="button"
                      variant="secondary"
                      loading={sendPinOtpMutation.isPending}
                      onClick={() => sendPinOtpMutation.mutate()}
                    >
                      Send PIN reset code to email
                    </Button>

                    {pinOtpSent && (
                      <form
                        onSubmit={(e) => {
                          e.preventDefault()
                          resetPinMutation.mutate()
                        }}
                        className="space-y-3 pt-2 border-t border-rule"
                      >
                        <Input
                          label="6-digit email OTP"
                          inputMode="numeric"
                          maxLength={6}
                          value={pinResetOtp}
                          onChange={(e) => setPinResetOtp(e.target.value)}
                          placeholder="123456"
                        />
                        <Input
                          label="New PIN (4 or 6 digits)"
                          type="password"
                          inputMode="numeric"
                          maxLength={6}
                          value={pinResetValue}
                          onChange={(e) => setPinResetValue(e.target.value)}
                          placeholder="••••"
                        />
                        <Button type="submit" variant="primary" loading={resetPinMutation.isPending}>
                          Verify OTP &amp; unlock PIN
                        </Button>
                      </form>
                    )}
                  </CardContent>
                </Card>
              </div>
            )}

            {/* Tab 4: Active Sessions & Recent Security Events */}
            {activeTab === 'sessions' && profile && (
              <div className="space-y-6">
                <Card>
                  <CardHeader>
                    <CardTitle>Active Refresh Sessions</CardTitle>
                  </CardHeader>
                  <CardContent>
                    <DataTable
                      columns={[
                        {
                          key: 'device',
                          header: 'Device / User Agent',
                          render: (s) => <span className="text-xs text-ink-900">{s.deviceInfo}</span>,
                        },
                        {
                          key: 'createdAt',
                          header: 'Started (IST)',
                          render: (s) => <span className="text-xs text-ink-600">{formatIST(s.createdAt)}</span>,
                        },
                        {
                          key: 'expiresAt',
                          header: 'Expires (IST)',
                          render: (s) => <span className="text-xs text-ink-600">{formatIST(s.expiresAt)}</span>,
                        },
                        {
                          key: 'action',
                          header: 'Action',
                          align: 'right',
                          render: (s) => (
                            <Button
                              type="button"
                              size="sm"
                              variant="secondary"
                              loading={revokeSessionMutation.isPending}
                              onClick={() => revokeSessionMutation.mutate(s.id)}
                            >
                              <IconTrash size={14} stroke={1.5} />
                              Revoke
                            </Button>
                          ),
                        },
                      ]}
                      rows={sessionsQuery.data ?? []}
                      getRowKey={(s) => String(s.id)}
                      loading={sessionsQuery.isLoading}
                      emptyMessage="No active persistent sessions found."
                    />
                  </CardContent>
                </Card>

                <Card>
                  <CardHeader>
                    <CardTitle>Recent Security Events</CardTitle>
                  </CardHeader>
                  <CardContent>
                    <DataTable
                      columns={[
                        {
                          key: 'createdAt',
                          header: 'Time (IST)',
                          render: (ev) => <span className="text-xs text-ink-600">{formatIST(ev.createdAt)}</span>,
                        },
                        {
                          key: 'action',
                          header: 'Event',
                          render: (ev) => <span className="font-mono text-xs text-ink-900">{ev.action}</span>,
                        },
                        {
                          key: 'outcome',
                          header: 'Outcome',
                          render: (ev) => (
                            <Badge tone={ev.outcome === 'SUCCESS' ? 'success' : 'danger'}>
                              {ev.outcome}
                            </Badge>
                          ),
                        },
                        {
                          key: 'reason',
                          header: 'Details',
                          render: (ev) => <span className="text-xs text-ink-600">{ev.reason ?? '—'}</span>,
                        },
                      ]}
                      rows={profile.recentSecurityEvents}
                      getRowKey={(ev, ) => `${ev.createdAt}-${ev.action}`}
                      emptyMessage="No security events logged yet."
                    />
                  </CardContent>
                </Card>
              </div>
            )}

            {/* Tab 5: Notifications & Preferences */}
            {activeTab === 'notifications' && (
              <div className="space-y-6">
                <Card>
                  <CardHeader className="flex flex-row items-center justify-between gap-4">
                    <div>
                      <CardTitle>Notification Inbox</CardTitle>
                      <p className="text-xs text-ink-600 mt-1">
                        Transaction alerts, KYC decisions, and security confirmations.
                      </p>
                    </div>
                    <Button
                      type="button"
                      size="sm"
                      variant="secondary"
                      loading={markAllMutation.isPending}
                      onClick={() => markAllMutation.mutate()}
                    >
                      <IconCheck size={15} stroke={1.5} />
                      Mark all read
                    </Button>
                  </CardHeader>
                  <CardContent className="space-y-3">
                    {notificationsQuery.isLoading ? (
                      <Skeleton className="h-36 w-full" />
                    ) : (notificationsQuery.data?.content ?? []).length === 0 ? (
                      <p className="text-sm text-ink-600 py-6 text-center">No notifications yet.</p>
                    ) : (
                      (notificationsQuery.data?.content ?? []).map((n) => (
                        <div
                          key={n.publicId}
                          className={[
                            'p-4 rounded-control border flex items-start justify-between gap-4',
                            n.read ? 'bg-white border-rule' : 'bg-paper border-blue-600/40',
                          ].join(' ')}
                        >
                          <div>
                            <div className="flex items-center gap-2">
                              <span className="font-medium text-sm text-ink-900">{n.title}</span>
                              {!n.read && <Badge tone="info">Unread</Badge>}
                            </div>
                            <p className="text-xs text-ink-600 mt-1">{n.message}</p>
                            <p className="text-[11px] text-ink-400 mt-1">{formatIST(n.createdAt)}</p>
                          </div>
                          {!n.read && (
                            <Button
                              type="button"
                              size="sm"
                              variant="ghost"
                              onClick={() => markReadMutation.mutate(n.publicId)}
                            >
                              Mark read
                            </Button>
                          )}
                        </div>
                      ))
                    )}

                    {notificationsQuery.data && notificationsQuery.data.totalPages > 1 && (
                      <div className="flex items-center justify-end gap-2 pt-2">
                        <Button
                          type="button"
                          size="sm"
                          variant="secondary"
                          disabled={notifPage === 0}
                          onClick={() => setNotifPage((p) => Math.max(0, p - 1))}
                        >
                          Previous
                        </Button>
                        <Button
                          type="button"
                          size="sm"
                          variant="secondary"
                          disabled={notifPage + 1 >= notificationsQuery.data.totalPages}
                          onClick={() => setNotifPage((p) => p + 1)}
                        >
                          Next
                        </Button>
                      </div>
                    )}
                  </CardContent>
                </Card>

                <Card>
                  <CardHeader>
                    <CardTitle>Alert Delivery Preferences</CardTitle>
                  </CardHeader>
                  <CardContent className="space-y-3">
                    <p className="text-xs text-ink-600">
                      Configure in-app and email delivery for each banking event category. OTP and password reset security emails always deliver when requested.
                    </p>
                    {prefsQuery.isLoading ? (
                      <Skeleton className="h-32 w-full" />
                    ) : (
                      <div className="divide-y divide-rule rounded border border-rule">
                        {(prefsQuery.data ?? []).map((pref) => (
                          <div
                            key={pref.eventType}
                            className="flex flex-wrap items-center justify-between gap-3 p-3 text-xs"
                          >
                            <div>
                              <p className="font-medium text-ink-900">{pref.label}</p>
                              <p className="font-mono text-[11px] text-ink-400">{pref.eventType}</p>
                            </div>
                            <div className="flex items-center gap-2">
                              <Button
                                type="button"
                                size="sm"
                                variant={pref.inAppEnabled ? 'primary' : 'secondary'}
                                loading={updatePrefMutation.isPending}
                                onClick={() =>
                                  updatePrefMutation.mutate([
                                    {
                                      eventType: pref.eventType,
                                      inAppEnabled: !pref.inAppEnabled,
                                      emailEnabled: pref.emailEnabled,
                                    },
                                  ])
                                }
                              >
                                In-App: {pref.inAppEnabled ? 'On' : 'Off'}
                              </Button>
                              <Button
                                type="button"
                                size="sm"
                                variant={pref.emailEnabled ? 'primary' : 'secondary'}
                                loading={updatePrefMutation.isPending}
                                onClick={() =>
                                  updatePrefMutation.mutate([
                                    {
                                      eventType: pref.eventType,
                                      inAppEnabled: pref.inAppEnabled,
                                      emailEnabled: !pref.emailEnabled,
                                    },
                                  ])
                                }
                              >
                                Email: {pref.emailEnabled ? 'On' : 'Off'}
                              </Button>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </CardContent>
                </Card>
              </div>
            )}
          </>
        )}
      </div>
    </AppShell>
  )
}
