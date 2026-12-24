const ONES = [
  '',
  'one',
  'two',
  'three',
  'four',
  'five',
  'six',
  'seven',
  'eight',
  'nine',
  'ten',
  'eleven',
  'twelve',
  'thirteen',
  'fourteen',
  'fifteen',
  'sixteen',
  'seventeen',
  'eighteen',
  'nineteen',
]

const TENS = [
  '',
  '',
  'twenty',
  'thirty',
  'forty',
  'fifty',
  'sixty',
  'seventy',
  'eighty',
  'ninety',
]

function twoDigitsToWords(n: number): string {
  if (n < 20) return ONES[n]
  const ten = Math.floor(n / 10)
  const unit = n % 10
  return unit > 0 ? `${TENS[ten]} ${ONES[unit]}` : TENS[ten]
}

function integerToIndianWords(num: number): string {
  if (num === 0) return 'zero'

  const parts: string[] = []
  const crore = Math.floor(num / 10000000)
  let rem = num % 10000000
  const lakh = Math.floor(rem / 100000)
  rem = rem % 100000
  const thousand = Math.floor(rem / 1000)
  rem = rem % 1000
  const hundred = Math.floor(rem / 100)
  const lastTwo = rem % 100

  if (crore > 0) parts.push(`${integerToIndianWords(crore)} crore`)
  if (lakh > 0) parts.push(`${twoDigitsToWords(lakh)} lakh`)
  if (thousand > 0) parts.push(`${twoDigitsToWords(thousand)} thousand`)
  if (hundred > 0) parts.push(`${ONES[hundred]} hundred`)
  if (lastTwo > 0) parts.push(twoDigitsToWords(lastTwo))

  return parts.join(' ').trim()
}

export function amountToIndianWords(rawAmount: string): string {
  const cleaned = rawAmount.trim()
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) {
    return ''
  }

  const [rupeesStr, paiseStr = ''] = cleaned.split('.')
  const rupees = Number.parseInt(rupeesStr, 10)
  const paise = paiseStr ? Number.parseInt(paiseStr.padEnd(2, '0'), 10) : 0

  if (!Number.isSafeInteger(rupees) || (rupees === 0 && paise === 0)) {
    return ''
  }

  const chunks: string[] = []
  if (rupees > 0) {
    const rupeeWords = integerToIndianWords(rupees)
    chunks.push(`${rupees === 1 ? 'Rupee' : 'Rupees'} ${rupeeWords}`)
  }
  if (paise > 0) {
    const paiseWords = twoDigitsToWords(paise)
    const label = paise === 1 ? 'paisa' : 'paise'
    chunks.push(rupees > 0 ? `and ${paiseWords} ${label}` : `${paiseWords} ${label}`)
  }

  const result = `${chunks.join(' ')} only`
  return result.charAt(0).toUpperCase() + result.slice(1)
}
