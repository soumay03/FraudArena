import { useEffect, useState } from 'react'
import type { Account, Identity, Report, Session } from './simulation'

export class ArenaApi {
  private readonly authorization: string
  constructor(username: string, password: string, private readonly expired: () => void) {
    const bytes = new TextEncoder().encode(username + ':' + password)
    this.authorization = 'Basic ' + btoa(Array.from(bytes, value => String.fromCharCode(value)).join(''))
  }

  private async request(path: string, signal?: AbortSignal, body?: unknown) {
    const response = await fetch('/api' + path, {
      method: body === undefined ? 'GET' : 'POST', signal, credentials: 'omit', cache: 'no-store',
      headers: { Authorization: this.authorization, 'X-Requested-With': 'XMLHttpRequest',
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }) },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
    if (!response.ok) {
      if (response.status === 401) this.expired()
      const detail = await response.json().catch(() => null)
      throw new Error(detail?.errors?.map((field: { field: string; message: string }) => field.field + ' ' + field.message).join(', ')
        || detail?.detail || ({ 401: 'Sign-in failed. Check the username and password.', 403: 'Your role cannot perform this action.',
          404: 'This resource could not be found.' } as Record<number, string>)[response.status] || 'Server returned HTTP ' + response.status)
    }
    return response
  }

  async get<T>(path: string, signal?: AbortSignal): Promise<T> {
    return (await this.request(path, signal)).json()
  }

  async post<T = void>(path: string, body: unknown): Promise<T> {
    const response = await this.request(path, undefined, body)
    return response.status === 204 ? undefined as T : response.json()
  }

  async export(id: string) {
    const response = await this.request('/simulations/' + encodeURIComponent(id) + '/report.csv')
    const url = URL.createObjectURL(await response.blob())
    const link = document.createElement('a')
    link.href = url
    link.download = 'fraud-arena-' + id + '.csv'
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}

export type Connection = { api: ArenaApi; identity: Identity }
export type Action = (operation: () => Promise<unknown>, success?: string) => Promise<boolean>
export type SessionView = {
  api: ArenaApi; session: Session; accounts: Account[]; report?: Report
  revision: number; run: Action; busy: boolean; operator: boolean; reviewer: boolean
}
export type Resource<T> = { data?: T; error?: string }
export const errorMessage = (error: unknown) => error instanceof Error ? error.message : 'The request failed.'

/** Keep the last successful result for this exact URL during refresh. Abort superseded requests. */
export function useData<T>(api: ArenaApi, path: string | null, revision = 0, interval = 0): Resource<T> {
  const [state, setState] = useState<Resource<T> & { path: string | null }>({ path: null })
  useEffect(() => {
    if (!path) return
    const controller = new AbortController()
    let timer: number | undefined
    async function refresh() {
      try {
        const data = await api.get<T>(path!, controller.signal)
        if (!controller.signal.aborted) setState({ path, data })
      } catch (error) {
        if (!controller.signal.aborted) setState(previous => ({
          path, data: previous.path === path ? previous.data : undefined, error: errorMessage(error),
        }))
      } finally {
        if (interval && !controller.signal.aborted) timer = window.setTimeout(refresh, interval)
      }
    }
    void refresh()
    return () => { controller.abort(); window.clearTimeout(timer) }
  }, [api, path, revision, interval])
  return state.path === path && path ? state : {}
}
