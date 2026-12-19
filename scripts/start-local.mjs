import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { createServer } from 'node:net'
import { fileURLToPath } from 'node:url'

async function listen(server, ...address) {
  server.listen(...address)
  await once(server, 'listening')
}

async function isFraudArena(url) {
  try {
    const health = await fetch(`${url}/api/health`, { redirect: 'error', signal: AbortSignal.timeout(2000) })
    if (!health.ok || (await health.json()).status !== 'UP') return false
    const dashboard = await fetch(url, { redirect: 'error', signal: AbortSignal.timeout(2000) })
    return dashboard.ok && /<title>Fraud Arena\b[^<]*<\/title>/.test(await dashboard.text())
  } catch {
    return false
  }
}

async function start(port) {
  const host = '127.0.0.1'
  const url = `http://${host}:${port}`
  const launchLock = createServer(socket => socket.end())
  try {
    await listen(launchLock, `\\\\.\\pipe\\fraud-arena-start-${port}`)
  } catch (error) {
    if (error.code !== 'EADDRINUSE') throw error
    console.log(`Fraud Arena is already starting or running at ${url}.`)
    return
  }

  try {
    const probe = createServer()
    try {
      await listen(probe, { host, port })
      await new Promise((resolve, reject) => probe.close(error => error ? reject(error) : resolve()))
    } catch (error) {
      if (!['EADDRINUSE', 'EACCES'].includes(error.code)) throw error
      if (!await isFraudArena(url)) throw new Error(`Port ${port} is unavailable. Try an unused port, for example 8081.`)
      console.log(`Fraud Arena is already running at ${url}.`)
      return
    }

    console.log(`Starting Fraud Arena at ${url}.`)
    // Windows needs a shell for Maven's .cmd wrapper. The only interpolated argument is a validated port number.
    const command = `mvnw.cmd -Dmaven.repo.local=.maven-cache --no-transfer-progress -Dmaven.test.skip=true "-Dspring-boot.run.arguments=--server.address=${host} --server.port=${port}" spring-boot:run`
    const child = spawn(command, { shell: true, stdio: 'inherit', cwd: fileURLToPath(new URL('..', import.meta.url)) })
    const [code] = await once(child, 'exit')
    process.exitCode = code ?? 1
  } finally {
    launchLock.close()
  }
}

try {
  if (process.platform !== 'win32') throw new Error('On this platform, use ./mvnw spring-boot:run.')
  const port = Number(process.argv[2] ?? 8080)
  if (!Number.isInteger(port) || port < 1024 || port > 65535) throw new Error('Choose a port from 1024 to 65535.')
  await start(port)
} catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
