import { describe, expect, it } from 'vitest'
import { formatINR, formatIST, maskAccountNumber } from '../utils/formatters'
import { amountToIndianWords } from '../utils/indianWords'

describe('formatters', () => {
  // Proves amounts render using the Indian numbering system (lakhs/crores) with two decimals.
  it('formats INR amounts in en-IN lakh grouping', () => {
    expect(formatINR('125000.00')).toBe('₹1,25,000.00')
    expect(formatINR(5000)).toBe('₹5,000.00')
  })

  // Proves account numbers are masked to last 4 digits by default.
  it('masks account numbers safely', () => {
    expect(maskAccountNumber('000184924821')).toBe('•••• 4821')
    expect(maskAccountNumber('')).toBe('••••')
  })

  // Proves UTC ISO timestamps display in Asia/Kolkata IST.
  it('formats UTC timestamps in IST', () => {
    expect(formatIST('2026-12-04T12:00:00Z')).toContain('IST')
    expect(formatIST(null)).toBe('First sign-in')
  })

  // Proves cheque-style Indian number-to-words renders lakhs and paise accurately.
  it('converts INR amounts into Indian cheque words', () => {
    expect(amountToIndianWords('5000.00')).toBe('Rupees five thousand only')
    expect(amountToIndianWords('125000.50')).toBe('Rupees one lakh twenty five thousand and fifty paise only')
  })
})
