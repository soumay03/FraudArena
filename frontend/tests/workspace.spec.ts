import { test, expect, type Page } from '@playwright/test'
import { readFile } from 'node:fs/promises'

const password = process.env.ARENA_E2E_ADMIN_PASSWORD
if (!password) throw new Error('Set ARENA_E2E_ADMIN_PASSWORD for the disposable test backend.')

test.beforeAll(async ({ request }) => {
  await expect.poll(async () => {
    try { return (await request.get('/api/health', { timeout: 2000 })).status() }
    catch { return 0 }
  }, { timeout: 55000, message: 'Waiting for the test backend to accept HTTP requests' }).toBe(200)
})

async function signIn(page: Page) {
  await page.getByLabel('Username', { exact: true }).fill('admin')
  await page.getByLabel('Password', { exact: true }).fill(password!)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
}

test('reads the authenticated dashboard @read-only', async ({ page, request }) => {
  const headers = { Authorization: 'Basic ' + Buffer.from('admin:' + password).toString('base64') }
  const history = await request.get('/api/simulations?size=1', { headers })
  expect(history.ok()).toBeTruthy()
  const latest = (await history.json()).simulations[0]
  await page.goto('/')
  await signIn(page)
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible()
  if (!latest) {
    await expect(page.getByRole('heading', { name: 'Create a simulation' })).toBeVisible()
    return
  }
  await expect(page.getByRole('heading', { name: 'Performance evaluation' })).toBeVisible()
  await expect(page).toHaveURL(new RegExp('session=' + latest.id))
})

test('sign-in errors show the server response without opening the workspace', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Username', { exact: true }).fill('operator')
  await page.getByLabel('Password', { exact: true }).fill('incorrect-test-password')
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('alert')).toContainText(/sign-in failed|unauthorized/i)
  await expect(page.getByRole('heading', { name: 'Sign in to the arena' })).toBeVisible()
})

test('creates and configures a real run, investigates, settles, exports, and reloads history', async ({ page, request, baseURL }) => {
  const errors: string[] = []
  page.on('pageerror', e => errors.push(e.message))
  const headers = { Authorization: 'Basic ' + Buffer.from('admin:' + password).toString('base64') }
  const name = 'Browser integration ' + Date.now()
  await page.goto('/')
  await signIn(page)
  await page.getByRole('link', { name: 'Simulation history' }).click()
  await page.getByLabel('Session name').fill(name)
  await page.getByRole('button', { name: 'Create session' }).click()
  await expect(page.getByRole('heading', { name: 'Live fraud arena' })).toBeVisible()
  const id = new URLSearchParams(new URL(page.url()).hash.split('?')[1]).get('session')
  const path = baseURL + '/api/simulations/' + id
  const get = async (suffix: string) => {
    const response = await request.get(path + suffix, { headers })
    expect(response.ok()).toBeTruthy()
    return response.json()
  }

  await page.getByRole('link', { name: 'Bot management' }).click()
  const highValue = page.locator('.bot-card').filter({ has: page.getByRole('heading', { name: 'High value', exact: true }) })
  await highValue.getByLabel('Chance per tick').fill('100')
  await highValue.getByRole('button', { name: 'Save High value' }).click()
  await expect.poll(async () => (await get('/settings')).bots.find((b: { profile: string }) => b.profile === 'HIGH_VALUE').frequency).toBe(100)

  await page.getByRole('link', { name: 'Detection engine' }).click()
  await page.getByLabel('Block threshold').fill('99')
  await page.getByRole('button', { name: 'Save changes' }).click()
  await expect.poll(async () => (await get('/settings')).policy.blockThreshold).toBe(99)

  await page.getByRole('link', { name: 'Live fraud arena' }).click()
  await page.getByRole('button', { name: 'Advance one tick' }).click()
  await expect.poll(async () => (await get('')).currentTick).toBe(1)
  const pending = (await get('/transfers?status=PENDING&size=100')).transactions
  expect(pending.length).toBeGreaterThan(0)
  const tx = pending[0]

  await page.getByRole('link', { name: /Review centre/ }).click()
  await page.getByRole('button', { name: String(tx.id), exact: true }).click()
  await page.getByRole('button', { name: 'Pass verification' }).click()
  await expect(page.getByText('Verification passed', { exact: true })).toBeVisible()
  await page.getByLabel('Review reason').fill('Browser integration approval')
  await page.getByRole('button', { name: 'Approve', exact: true }).click()
  await expect.poll(async () => (await get('/transfers/' + tx.id)).status).toBe('COMPLETED')
  await page.getByRole('button', { name: 'Investigate transaction' }).click()
  await expect(page.getByRole('heading', { name: 'Risk score breakdown' })).toBeVisible()
  await expect(page.getByText('Browser integration approval')).toBeVisible()

  await page.getByRole('link', { name: 'Overview' }).click()
  await expect(page.getByRole('heading', { name: 'Performance evaluation' })).toBeVisible()
  const report = await get('/report')
  await expect(page.locator('dt').filter({ hasText: /^Pending challenges$/ }).locator('..').locator('dd')).toHaveText(String(report.overall.pendingChallenges))
  const downloading = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Export transfers' }).click()
  const download = await downloading
  const file = await download.path()
  const csv = await readFile(file!, 'utf8')
  expect(csv.trimEnd().split('\n')).toHaveLength(report.overall.attempts + 1)

  await page.getByRole('link', { name: 'Live fraud arena' }).click()
  await page.getByRole('button', { name: 'End session' }).click()
  await expect.poll(async () => (await get('')).status).toBe('STOPPED')
  await page.reload()
  await signIn(page)
  await expect(page.getByRole('button', { name: 'Reset as new session' })).toBeVisible()
  await page.getByRole('link', { name: 'Simulation history' }).click()
  await expect(page.getByRole('button', { name, exact: true })).toBeVisible()
  expect(errors).toEqual([])
})
