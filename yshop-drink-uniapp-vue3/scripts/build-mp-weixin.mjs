import { spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const inputDir = dirname(dirname(fileURLToPath(import.meta.url)))
const uni = join(inputDir, 'node_modules', '.bin', process.platform === 'win32' ? 'uni.cmd' : 'uni')
const args = ['build', '-p', 'mp-weixin']
const env = { ...process.env, UNI_INPUT_DIR: inputDir }
if (process.argv.includes('--local')) {
  const config = readFileSync(join(inputDir, '.env.development'), 'utf8')
  const apiUrl = config.match(/^VUE_APP_DEV_API_URL=(.+)$/m)?.[1]?.trim()
  if (!apiUrl || !/^https?:\/\//.test(apiUrl) || !apiUrl.endsWith('/app-api')) {
    throw new Error('Local mini-program API URL missing or invalid in .env.development')
  }
  env.VUE_APP_API_URL = apiUrl
  env.VUE_APP_BAR_API_URL = apiUrl
}
const result = spawnSync(uni, args, {
  cwd: inputDir,
  env,
  stdio: 'inherit',
})
if (result.error) {
  console.error(result.error.message)
  process.exit(1)
}
process.exit(result.status ?? 1)
