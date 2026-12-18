import { test, expect } from '@playwright/test'
import { readFile } from 'node:fs/promises'

test.beforeAll(async ({ request }) => {
  await expect.poll(async () => {
    try { return (await request.get('/api/health', { timeout: 2000 })).status() }
    catch { return 0 }
  }, { timeout: 55000, message: 'Waiting for the test backend to accept HTTP requests' }).toBe(200)
})

test('opens the arena directly and redirects old Overview bookmarks @read-only', async ({ page, request }) => {
  const history = await request.get('/api/simulations?size=1')
  expect(history.ok()).toBeTruthy()
  const latest = (await history.json()).simulations[0]
  await page.goto('/')
  await expect(page.getByRole('link', { name: 'Live Fraud Arena', exact: true })).toHaveAttribute('aria-current', 'page')
  await expect(page.getByRole('link', { name: 'Overview', exact: true })).toHaveCount(0)
  await expect(page.getByLabel('Username', { exact: true })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0)
  const query = latest ? '?session=' + latest.id : ''
  await page.goto('/#/overview' + query)
  await expect(page).toHaveURL('/#/live-arena' + query)
  if (!latest) {
    await expect(page.getByRole('heading', { name: 'Create a simulation' })).toBeVisible()
    return
  }
  await expect(page.getByRole('heading', { name: 'Live Fraud Arena', exact: true })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Performance evaluation' })).toBeVisible()
})

test('opens a Simulation Center bookmark and lists Administration first @read-only', async ({ page }) => {
  await page.goto('/#/history')
  const navigation = page.getByRole('navigation', { name: 'Main navigation' })
  await expect(navigation.getByRole('link')).toHaveText([
    'Simulation Center', 'Bot management', 'Detection engine',
    'Live Fraud Arena', 'Fraud investigation', /^Review centre/,
  ])
  await expect(navigation.getByRole('link', { name: 'Simulation Center' })).toHaveAttribute('aria-current', 'page')
  await expect(page.getByRole('heading', { name: 'Simulation Center' })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Create session' })).toBeVisible()
})

test('configures a real run, investigates, settles, exports, and deletes it from history', async ({ page, request, baseURL }) => {
  const errors: string[] = []
  page.on('pageerror', e => errors.push(e.message))
  const name = 'Browser integration ' + Date.now()
  await page.goto('/')
  await page.getByRole('link', { name: 'Simulation Center' }).click()
  await expect(page.getByRole('heading', { name: 'Simulation Center' })).toBeVisible()
  await page.getByLabel('Session name').fill(name)
  await page.getByRole('button', { name: 'Create session' }).click()
  await expect(page.getByRole('heading', { name: 'Live Fraud Arena', exact: true })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Performance evaluation' })).toBeVisible()
  await expect(page.getByRole('table')).toHaveCount(0)
  const id = new URLSearchParams(new URL(page.url()).hash.split('?')[1]).get('session')
  const path = baseURL + '/api/simulations/' + id
  const get = async (suffix: string) => {
    const response = await request.get(path + suffix)
    expect(response.ok()).toBeTruthy()
    return response.json()
  }

  await page.getByRole('button', { name: 'Configure bots' }).click()
  const highValue = page.locator('.bot-card').filter({ has: page.getByRole('heading', { name: 'High value', exact: true }) })
  const shopper = page.locator('.bot-card').filter({ has: page.getByRole('heading', { name: 'Regular shopper', exact: true }) })
  await highValue.getByLabel('Chance per tick').fill('100')
  await page.getByRole('button', { name: 'Legitimate', exact: true }).click()
  await shopper.getByLabel('Intensity').fill('2')
  await page.getByRole('button', { name: 'Save changes' }).click()
  const botSetting = async (profile: string) => (await get('/settings')).bots.find((bot: { profile: string }) => bot.profile === profile)
  await expect.poll(async () => (await botSetting('HIGH_VALUE')).frequency).toBe(100)
  await expect.poll(async () => (await botSetting('REGULAR_SHOPPER')).intensity).toBe(2)
  await expect(page.getByRole('button', { name: 'Save changes' })).toBeDisabled()
  await page.getByRole('button', { name: 'Restore defaults' }).click()
  await expect(shopper.getByLabel('Intensity')).toHaveValue('1')
  expect((await botSetting('REGULAR_SHOPPER')).intensity).toBe(2)
  await page.getByRole('button', { name: 'Save changes' }).click()
  await expect.poll(async () => (await botSetting('HIGH_VALUE')).frequency).toBe(15)
  await expect.poll(async () => (await botSetting('REGULAR_SHOPPER')).intensity).toBe(1)
  await page.getByRole('button', { name: 'Attacker', exact: true }).click()
  await highValue.getByLabel('Chance per tick').fill('100')
  await page.getByRole('button', { name: 'Save changes' }).click()
  await expect.poll(async () => (await botSetting('HIGH_VALUE')).frequency).toBe(100)

  await page.getByRole('link', { name: 'Detection engine' }).click()
  const amount = page.locator('.bot-card').filter({ has: page.getByRole('heading', { name: 'Amount', exact: true }) })
  await expect(amount.getByText('Effectiveness')).toBeVisible()
  await amount.getByRole('checkbox', { name: 'Enable AMOUNT' }).uncheck()
  await expect(amount.getByLabel('AMOUNT weight')).toHaveValue('0')
  await page.getByRole('button', { name: 'Restore defaults' }).click()
  await expect(amount.getByRole('checkbox', { name: 'Enable AMOUNT' })).toBeChecked()
  await page.getByLabel('Block threshold').fill('99')
  await page.getByRole('button', { name: 'Save changes' }).click()
  await expect.poll(async () => (await get('/settings')).policy.blockThreshold).toBe(99)

  await page.getByRole('link', { name: 'Live Fraud Arena', exact: true }).click()
  await page.getByRole('button', { name: 'Advance one tick' }).click()
  await expect.poll(async () => (await get('')).currentTick).toBe(1)
  const pending = (await get('/transfers?status=PENDING&size=100')).transactions
  expect(pending.length).toBeGreaterThan(0)
  const tx = pending[0]

  await expect(page.getByRole('heading', { name: 'Active bots' })).toBeVisible()
  const activeRules = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Active detection rules', exact: true }) })
  const weights = (await get('/settings')).policy.weights as Record<string, number>
  await expect(activeRules.getByRole('listitem')).toHaveCount(Object.values(weights).filter(weight => weight > 0).length)
  await expect(page.getByRole('heading', { name: 'Decision breakdown' })).toBeVisible()
  await page.getByRole('button', { name: '1H', exact: true }).click()
  await expect(page.getByRole('button', { name: '1H', exact: true })).toHaveAttribute('aria-pressed', 'true')
  await expect(page.getByRole('img', { name: 'Transaction volume over the selected time range: total, flagged, allowed, challenged, blocked' })).toBeVisible()
  const fraudAlerts = page.locator('section').filter({ has: page.getByRole('heading', { name: 'Fraud alerts', exact: true }) })
  await fraudAlerts.getByRole('button', { name: /Transfer challenged/ }).first().click()
  await expect(page.getByRole('heading', { name: 'Risk score breakdown' })).toBeVisible()

  await page.getByRole('link', { name: /Review centre/ }).click()
  await expect(page.getByRole('heading', { name: 'Review history' })).toBeVisible()
  await expect(page.getByText('No resolved challenges yet')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Pending review' })).toHaveCount(0)
  await page.goBack()
  await expect(page.getByRole('heading', { name: 'Transfer #' + tx.id, exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'Open in review centre' }).click()
  await page.getByRole('button', { name: 'Pass verification' }).click()
  await expect(page.getByText('Verification passed', { exact: true })).toBeVisible()
  await page.getByLabel('Review reason').fill('Browser integration approval')
  await page.getByRole('button', { name: 'Approve', exact: true }).click()
  await expect.poll(async () => (await get('/transfers/' + tx.id)).status).toBe('COMPLETED')
  await page.getByRole('link', { name: /Review centre/ }).click()
  const historyEntry = page.getByRole('button', { name: 'View review for transfer #' + tx.id, exact: true })
  await expect(historyEntry).toBeVisible()
  await historyEntry.click()
  await expect(historyEntry).toHaveAttribute('aria-current', 'true')
  await expect(page.getByText('Browser integration approval')).toBeVisible()
  await page.getByRole('button', { name: 'Investigate transaction' }).click()
  await expect(page.getByRole('heading', { name: 'Risk score breakdown' })).toBeVisible()
  await expect(page.getByText('Browser integration approval')).toBeVisible()

  await page.goto('/#/overview?session=' + id)
  await expect(page).toHaveURL('/#/live-arena?session=' + id)
  await expect(page.getByRole('heading', { name: 'Performance evaluation' })).toBeVisible()
  const report = await get('/report')
  const { truePositives, trueNegatives, falsePositives, falseNegatives } = report.overall
  await expect(page.getByRole('img', { name: `Fraud payments: ${truePositives} blocked, ${falseNegatives} allowed` })).toBeVisible()
  await expect(page.getByRole('img', { name: `Genuine payments: ${falsePositives} blocked, ${trueNegatives} allowed` })).toBeVisible()
  await expect(page.getByRole('img', { name: new RegExp('Right predictions: ' + (truePositives + trueNegatives)) })).toBeVisible()
  await expect(page.getByRole('img', { name: new RegExp('Wrong predictions: ' + (falsePositives + falseNegatives)) })).toBeVisible()
  await page.getByText('Detailed metrics', { exact: true }).click()
  await expect(page.getByText('Average decision latency', { exact: true })).toBeVisible()
  await expect(page.locator('dt').filter({ hasText: /^Pending challenges$/ }).locator('..').locator('dd')).toHaveText(String(report.overall.pendingChallenges))
  const downloading = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Export transfers' }).click()
  const download = await downloading
  const file = await download.path()
  const csv = await readFile(file!, 'utf8')
  expect(csv.trimEnd().split('\n')).toHaveLength(report.overall.attempts + 1)

  await page.getByRole('button', { name: 'End session' }).click()
  await expect.poll(async () => (await get('')).status).toBe('STOPPED')
  await page.reload()
  await expect(page.getByRole('button', { name: 'Reset as new session' })).toBeVisible()
  await page.getByRole('link', { name: 'Simulation Center' }).click()
  await expect(page.getByRole('heading', { name: /^(Create a simulation|Performance by session|Sessions)$/ })).toHaveText([
    'Create a simulation', 'Performance by session', 'Sessions',
  ])
  await expect(page.getByRole('heading', { name: 'Performance evaluation', exact: true })).toHaveCount(0)
  await expect(page.getByRole('cell', { name, exact: true })).toBeVisible()
  const remove = page.getByRole('button', { name: 'Delete ' + name, exact: true })
  page.once('dialog', dialog => dialog.dismiss())
  await remove.click()
  await expect(remove).toBeVisible()
  page.once('dialog', dialog => dialog.accept())
  await remove.click()
  await expect(page.getByText('Session deleted.')).toBeVisible()
  await expect(page.getByRole('cell', { name, exact: true })).toHaveCount(0)
  expect((await request.get(path)).status()).toBe(404)
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Simulation Center' })).toBeVisible()
  await expect(page.getByRole('cell', { name, exact: true })).toHaveCount(0)
  expect(errors).toEqual([])
})
