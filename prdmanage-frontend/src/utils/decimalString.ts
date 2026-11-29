export type EntityId = string
export type EntityVersion = string

const maxSignedLong = '9223372036854775807'

export function isDecimalString(value: unknown): value is string {
  return typeof value === 'string' && /^(?:0|[1-9][0-9]{0,18})$/.test(value) &&
    (value.length < maxSignedLong.length || value <= maxSignedLong)
}
