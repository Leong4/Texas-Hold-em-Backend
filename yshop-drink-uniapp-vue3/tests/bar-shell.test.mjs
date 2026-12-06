import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import test from 'node:test'

const clientRoot = resolve(fileURLToPath(new URL('..', import.meta.url)))
const repoRoot = resolve(clientRoot, '..')

test('shared shell styles are included in the independent scan preview bundle', () => {
  const output = mkdtempSync(join(tmpdir(), 'river-shell-preview-'))
  try {
    execFileSync(process.execPath, [join(repoRoot, 'scripts/build-river-preview.cjs'), output], {
      cwd: repoRoot,
      encoding: 'utf8',
    })
    execFileSync(process.execPath, ['--check', join(output, 'preview-app.js')], { encoding: 'utf8' })

    const css = readFileSync(join(output, 'river.css'), 'utf8')
    const scanModule = readFileSync(join(output, 'modules/BarScanFlow.js'), 'utf8')
    assert.match(css, /\.river-app \.river-box\s*\{\s*box-sizing:\s*border-box/)
    assert.match(css, /\.scan-input-panel \.scan-input\s*\{/)
    assert.doesNotMatch(css, /@import\s+['"]\.\/bar-shell\.css/)
    assert.equal(css.match(/\.river-app \.river-box\s*\{/g)?.length, 1)
    assert.match(scanModule, /river-button--disabled/)
    const menuModule = readFileSync(join(output, 'modules/BarMenu.js'), 'utf8')
    assert.match(menuModule, /const isPreview = computed\(\(\) => true\)/)
    const nativeGuard = readFileSync(join(output, 'modules/preview-native-guard.js'), 'utf8')
    assert.match(nativeGuard, /throw new Error/)
    assert.doesNotMatch(nativeGuard, /setStorageSync|fetch\(/)
    for (const filename of readdirSync(join(output, 'modules'))) {
      const module = readFileSync(join(output, 'modules', filename), 'utf8')
      for (const [, specifier] of module.matchAll(/from\s+['"]([^'"]+)['"]/g)) {
        const target = specifier.startsWith('/') ? join(output, specifier) : resolve(output, 'modules', specifier)
        assert.ok(existsSync(target), `${filename} import ${specifier} must exist in the standalone preview`)
      }
    }
    for (const component of ['BarExperience.vue', 'BarScanFlow.vue']) {
      const source = readFileSync(join(clientRoot, 'components/bar', component), 'utf8')
      assert.match(source, /@import\s+['"]\.\/bar-shell\.css['"];/)
    }
  const scanPage = readFileSync(join(clientRoot, 'pages-bar/scan/index.vue'), 'utf8')
  assert.match(scanPage, /#ifdef MP-WEIXIN\s*-->\s*<uv-status-bar :bg-color="riverTheme.colors.ink"\s*\/>\s*<!-- #endif/)
  assert.match(scanPage, /admission-recovery-button\.river-button--disabled/)
  } finally {
    rmSync(output, { recursive: true, force: true })
  }
})

test('configured menu products no longer carry a permanent card-price warning', () => {
  const source = readFileSync(join(clientRoot, 'components/bar/BarMenu.vue'), 'utf8')
  const template = source.match(/<template>([\s\S]*?)<\/template>/)?.[1]
  assert.ok(template, 'BarMenu template is present')
  assert.doesNotMatch(template, /水卡兑换价待配置|river-menu-card-note/)
  assert.match(template, /goodsPrice\(goods\)/)
  assert.match(template, /规格待配置/)
  assert.match(template, /本地预估，价格待确认/)
})

test('WeChat experience headers clear the native capsule and short member screens retain the login action', () => {
  const shell = readFileSync(join(clientRoot, 'components/bar/bar-shell.css'), 'utf8')
  const experience = readFileSync(join(clientRoot, 'components/bar/BarExperience.vue'), 'utf8')
  const template = experience.match(/<template>([\s\S]*?)<\/template>/)?.[1]
  const styles = experience.split('<style>')[1]?.split('</style>')[0]
  assert.match(shell, /#ifdef MP-WEIXIN[\s\S]*?\.river-app \.river-header\s*\{[^}]*padding-right:\s*118px/)
  assert.ok(template?.includes("'river-app--member': page === 'member'"))
  assert.match(experience, /<button class="primary-button[^\"]*" @click="go\('login'\)">登录 \/ 注册<\/button>/)
  assert.ok(styles?.includes('@media(max-height:740px){'))
  assert.ok(styles?.includes('.river-app--member .page-heading{padding:12px 0;gap:8px}'))
  assert.ok(styles?.includes('.river-app--member .empty{padding:12px 5px;gap:10px}'))
  assert.match(shell, /\.river-app \.primary-button\s*\{[^}]*min-height:\s*48px/)
})
