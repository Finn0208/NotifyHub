import { request } from './client'

export function listTemplates({ status, keyword, page, size }) {
  const query = new URLSearchParams({ page, size })
  if (status) query.set('status', status)
  if (keyword) query.set('keyword', keyword)
  return request('GET', `/templates?${query}`)
}

export function getTemplate(id) {
  return request('GET', `/templates/${id}`)
}

export function createTemplate({ name, content }) {
  return request('POST', '/templates', { body: { name, content } })
}

export function updateTemplate(id, { name, content, version }) {
  return request('PUT', `/templates/${id}`, { body: { name, content, version } })
}

export function activateTemplate(id) {
  return request('POST', `/templates/${id}/activate`)
}

export function archiveTemplate(id) {
  return request('POST', `/templates/${id}/archive`)
}

export function previewTemplate(id, variables) {
  return request('POST', `/templates/${id}/preview`, { body: { variables } })
}
