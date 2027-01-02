import { request } from './client'

export function listMembers({ status, page, size }) {
  const query = new URLSearchParams({ page, size })
  if (status) query.set('status', status)
  return request('GET', `/members?${query}`)
}

export function getMember(id) {
  return request('GET', `/members/${id}`)
}

export function createMember({ email, name, role, password }) {
  return request('POST', '/members', { body: { email, name, role, password } })
}

export function updateMember(id, { name, role }) {
  return request('PUT', `/members/${id}`, { body: { name, role } })
}

export function disableMember(id) {
  return request('POST', `/members/${id}/disable`)
}

export function enableMember(id) {
  return request('POST', `/members/${id}/enable`)
}

export function resetMemberPassword(id, newPassword) {
  return request('PUT', `/members/${id}/password`, { body: { newPassword } })
}
