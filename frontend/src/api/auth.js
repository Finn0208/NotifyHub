import { request } from './client'

export function register({ organizationName, email, name, password }) {
  return request('POST', '/auth/register', {
    auth: false,
    body: { organizationName, email, name, password },
  })
}

export function login(email, password) {
  return request('POST', '/auth/login', { auth: false, body: { email, password } })
}

export function getMe() {
  return request('GET', '/me', { notifyForbidden: false })
}

export function changePassword(currentPassword, newPassword) {
  return request('PUT', '/me/password', { body: { currentPassword, newPassword } })
}
