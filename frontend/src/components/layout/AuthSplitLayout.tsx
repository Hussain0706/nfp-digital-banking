import { useEffect, useState, type ReactNode } from 'react'

const SECURITY_TIPS = [
  'NFP will never ask for your password, OTP, or transaction PIN by phone or email.',
  'Always verify the beneficiary account number and cooling-period notice before confirming a transfer.',
  'For your protection, idle sessions automatically sign out after 10 minutes of inactivity.',
]

export function AuthSplitLayout({
  title,
  subtitle,
  children,
}: {
  title: string
  subtitle: string
  children: ReactNode
}) {
  const [tipIndex, setTipIndex] = useState(0)

  useEffect(() => {
    const timer = window.setInterval(() => {
      setTipIndex((prev) => (prev + 1) % SECURITY_TIPS.length)
    }, 8000)
    return () => window.clearInterval(timer)
  }, [])

  return (
    <div className="min-h-screen grid lg:grid-cols-12 bg-white">
      {/* Left navy branding panel with faint 4% line grid pattern */}
      <section className="lg:col-span-5 bg-navy-950 text-white relative overflow-hidden p-8 sm:p-12 flex flex-col justify-between">
        <svg
          aria-hidden="true"
          className="absolute inset-0 w-full h-full opacity-[0.04] pointer-events-none"
        >
          <defs>
            <pattern id="meridian-grid" width="32" height="32" patternUnits="userSpaceOnUse">
              <path d="M 32 0 L 0 0 0 32" fill="none" stroke="#FFFFFF" strokeWidth="1" />
            </pattern>
          </defs>
          <rect width="100%" height="100%" fill="url(#meridian-grid)" />
        </svg>

        <div className="relative z-10">
          <div className="flex items-center gap-3">
            <span className="inline-block w-3 h-3 border border-brass-500" aria-hidden="true" />
            <span className="font-serif text-xl font-semibold tracking-tight">
              NFP
            </span>
          </div>
          <p className="mt-8 text-base text-ink-400 max-w-md leading-relaxed">
            Private-banking clarity for everyday accounts, double-entry ledger accuracy, and
            disciplined security controls.
          </p>
        </div>

        <div className="relative z-10 mt-12 pt-6 border-t border-navy-700">
          <p className="text-label uppercase text-brass-500 font-medium">Security notice</p>
          <p className="mt-2 text-sm text-white/90 leading-relaxed min-h-[44px]">
            {SECURITY_TIPS[tipIndex]}
          </p>
          <p className="mt-6 text-xs text-ink-400">
            Simulated banking application. No real money.
          </p>
        </div>
      </section>

      {/* Right white form panel */}
      <section className="lg:col-span-7 flex flex-col justify-between p-6 sm:p-12 bg-white">
        <div className="w-full max-w-md mx-auto my-auto py-6">
          <p className="text-label uppercase text-ink-600 font-medium">Digital Banking Portal</p>
          <h1 className="mt-2 font-serif text-2xl font-semibold text-navy-900">{title}</h1>
          <p className="mt-2 text-sm text-ink-600">{subtitle}</p>
          <div className="mt-8">{children}</div>
        </div>

        <footer className="max-w-md w-full mx-auto pt-6 border-t border-rule text-xs text-ink-600 flex items-center justify-between">
          <span>Simulated banking application. No real money.</span>
          <span className="font-mono text-ink-400">MTBK0000001</span>
        </footer>
      </section>
    </div>
  )
}
