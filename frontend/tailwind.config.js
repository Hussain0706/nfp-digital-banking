/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        navy: {
          950: 'var(--color-navy-950)',
          900: 'var(--color-navy-900)',
          700: 'var(--color-navy-700)',
        },
        blue: {
          600: 'var(--color-blue-600)',
          100: 'var(--color-blue-100)',
        },
        paper: 'var(--color-paper)',
        white: 'var(--color-white)',
        ink: {
          900: 'var(--color-ink-900)',
          600: 'var(--color-ink-600)',
          400: 'var(--color-ink-400)',
        },
        rule: 'var(--color-rule)',
        brass: {
          500: 'var(--color-brass-500)',
        },
        status: {
          success: 'var(--color-success)',
          warning: 'var(--color-warning)',
          danger: 'var(--color-danger)',
        },
      },
      fontFamily: {
        serif: ['var(--font-serif)'],
        sans: ['var(--font-sans)'],
        mono: ['var(--font-mono)'],
      },
      fontSize: {
        label: ['11px', { lineHeight: '16px', letterSpacing: '0.06em' }],
        xs: ['12px', { lineHeight: '18px' }],
        sm: ['14px', { lineHeight: '20px' }],
        base: ['16px', { lineHeight: '24px' }],
        xl: ['20px', { lineHeight: '28px' }],
        '2xl': ['28px', { lineHeight: '36px' }],
        '4xl': ['40px', { lineHeight: '48px' }],
      },
      borderRadius: {
        control: 'var(--radius-control)',
        card: 'var(--radius-card)',
      },
      boxShadow: {
        overlay: '0 8px 24px -4px rgba(10, 22, 40, 0.12)',
      },
      transitionDuration: {
        ui: 'var(--motion-duration)',
      },
    },
  },
  plugins: [],
}
