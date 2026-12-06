import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { createServer } from 'node:http'
import { fileURLToPath } from 'node:url'
import test from 'node:test'

const projectRoot = fileURLToPath(new URL('..', import.meta.url))

const listenLoopback = async (server) => {
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  return server.address().port
}

const closeServer = (server) => {
  if (!server.listening) return Promise.resolve()
  return new Promise((resolve, reject) => {
    server.close((error) => (error ? reject(error) : resolve()))
  })
}

const runIsolatedNode = (source, env) =>
  new Promise((resolve, reject) => {
    const child = spawn(process.execPath, ['--input-type=module', '-e', source], {
      cwd: projectRoot,
      env,
      stdio: ['ignore', 'pipe', 'pipe']
    })
    let stdout = ''
    let stderr = ''
    child.stdout.setEncoding('utf8').on('data', (chunk) => (stdout += chunk))
    child.stderr.setEncoding('utf8').on('data', (chunk) => (stderr += chunk))
    child.once('error', reject)
    child.once('close', (code) => resolve({ code, stdout, stderr }))
  })

test('Axios HTTP adapter honors isolated NO_PROXY and preserves response errors', async (t) => {
  const targetRequests = []
  const proxyRequests = []
  const target = createServer((request, response) => {
    targetRequests.push(request.url)
    if (request.url === '/ok') {
      response.writeHead(200, { 'content-type': 'application/json' })
      response.end(JSON.stringify({ source: 'target' }))
      return
    }
    if (request.url === '/error') {
      response.writeHead(422, { 'content-type': 'application/json' })
      response.end(JSON.stringify({ code: 'EXPECTED' }))
      return
    }
    response.writeHead(404)
    response.end()
  })
  const proxy = createServer((request, response) => {
    proxyRequests.push(request.url)
    response.writeHead(200, { 'content-type': 'application/json' })
    response.end(JSON.stringify({ source: 'isolated-proxy' }))
  })
  t.after(async () => Promise.all([closeServer(target), closeServer(proxy)]))

  const targetPort = await listenLoopback(target)
  const proxyPort = await listenLoopback(proxy)
  const childSource = `
    import assert from 'node:assert/strict'
    import axios from 'axios'

    assert.equal(axios.VERSION, '1.20.0')
    const targetUrl = process.env.TEST_TARGET_URL
    const direct = await axios.get(targetUrl + '/ok', { adapter: 'http', timeout: 3000 })
    assert.equal(direct.status, 200)
    assert.deepEqual(direct.data, { source: 'target' })

    const proxied = await axios.get(process.env.TEST_PROXY_PROBE_URL, { adapter: 'http', timeout: 3000 })
    assert.equal(proxied.status, 200)
    assert.deepEqual(proxied.data, { source: 'isolated-proxy' })

    let failure
    try {
      await axios.get(targetUrl + '/error', { adapter: 'http', timeout: 3000 })
    } catch (error) {
      failure = error
    }
    assert.equal(failure?.response?.status, 422)
    assert.deepEqual(failure?.response?.data, { code: 'EXPECTED' })
    process.stdout.write(JSON.stringify({ directStatus: direct.status, proxiedStatus: proxied.status, errorStatus: failure.response.status }))
  `

  const child = await runIsolatedNode(childSource, {
    HTTP_PROXY: `http://127.0.0.1:${proxyPort}`,
    NO_PROXY: '127.0.0.1,localhost',
    TEST_TARGET_URL: `http://127.0.0.1:${targetPort}`,
    TEST_PROXY_PROBE_URL: 'http://proxy-probe.invalid:9/proxied'
  })

  assert.equal(child.code, 0, child.stderr)
  assert.deepEqual(JSON.parse(child.stdout), { directStatus: 200, proxiedStatus: 200, errorStatus: 422 })
  assert.deepEqual(targetRequests, ['/ok', '/error'])
  assert.deepEqual(proxyRequests, ['http://proxy-probe.invalid:9/proxied'])
})
