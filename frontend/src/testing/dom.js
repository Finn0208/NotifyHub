import { settle } from './app'

/** 對話框顯示在 body，不在 wrapper 內，因此直接操作 document。 */
export const pageText = () => document.body.textContent
export const field = (id) => document.getElementById(id)
export const fieldError = (id) => document.querySelector(`[data-error="${id}"]`)?.textContent
export const confirmDialog = () => document.querySelector('.p-confirmdialog')

export function button(label) {
  return [...document.querySelectorAll('button')].find((b) => b.textContent.trim() === label)
}

export async function click(label) {
  button(label).click()
  await settle()
}

export async function accept() {
  document.querySelector('.p-confirmdialog-accept-button').click()
  await settle()
}

export async function fill(values) {
  for (const [id, value] of Object.entries(values)) {
    field(id).value = value
    field(id).dispatchEvent(new Event('input'))
  }
  await settle()
}

export async function submitForm(selector) {
  document.querySelector(selector).dispatchEvent(new Event('submit', { cancelable: true }))
  await settle()
}
