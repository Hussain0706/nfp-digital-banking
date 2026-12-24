const inrFormatter = new Intl.NumberFormat('en-IN', {
  style: 'currency',
  currency: 'INR',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
})

const istFormatter = new Intl.DateTimeFormat('en-IN', {
  timeZone: 'Asia/Kolkata',
  day: '2-digit',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
})

export function formatINR(amount: string | number): string {
  const numeric = typeof amount === 'string' ? Number(amount) : amount
  if (!Number.isFinite(numeric)) {
    return '₹0.00'
  }
  return inrFormatter.format(numeric)
}

export function formatIST(isoUtc?: string | null): string {
  if (!isoUtc) {
    return 'First sign-in'
  }
  const date = new Date(isoUtc)
  if (Number.isNaN(date.getTime())) {
    return 'Unavailable'
  }
  return `${istFormatter.format(date)} IST`
}

export function maskAccountNumber(accountNumber?: string | null): string {
  if (!accountNumber || accountNumber.length < 4) {
    return '••••'
  }
  return `•••• ${accountNumber.slice(-4)}`
}
