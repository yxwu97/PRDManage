import { request } from '../utils/http'
import type { EntityId } from '../utils/decimalString'

export interface Account {
  id: EntityId
  userNo: string
  displayName: string
  systemAdmin: boolean
  roleCodes: string[]
  menus: string[]
  permissions: Record<string, string[]>
}

export interface Session {
  accessToken: string
  expiresAt: string
  user: Account
}

export const authApi = {
  login: (userNo: string, password: string) =>
    request<Session>({ method: 'post', url: '/auth/login', data: { userNo, password } }),
  me: () => request<Account>({ method: 'get', url: '/auth/me' }),
  logout: () => request<null>({ method: 'post', url: '/auth/logout' }),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<null>({ method: 'put', url: '/auth/password', data: { currentPassword, newPassword } }),
}
