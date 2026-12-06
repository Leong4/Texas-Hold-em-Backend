import baseConfig from '../../vite.config'
import type { ConfigEnv, Plugin } from 'vite'
import { writeFileSync } from 'node:fs'
const editorModules: Plugin = {
  name: 'river-editor-fixture-modules',
  generateBundle() {
    const matches = [...this.getModuleIds()]
      .filter((id) => /(?:@form-create\/(?:designer|component-wangeditor)|(?:@wangeditor\/[^/]+|\/wangeditor))\/(?:dist|release)\//.test(id))
      .map((id) => id.slice(id.lastIndexOf('/node_modules/') + 14)).sort()
    writeFileSync('.rich-text-editor-modules.json', JSON.stringify(matches, null, 2) + '\n')
  }
}
export default (env: ConfigEnv) => {
  const config = baseConfig(env)
  return { ...config, plugins: [...(config.plugins || []), editorModules],
    build: { ...config.build, minify: false, outDir: '.rich-text-fixture-dist', rollupOptions: { input: 'tests/browser/rich-text.html' } }
  }
}
