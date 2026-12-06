// [npm-cli-build] 仅用于脱离 HBuilderX 的命令行发行（UNI_INPUT_DIR 指向本目录）
// HBuilderX GUI 发行同样读取本文件（Vue3 项目支持 vite.config.js），两条路径共用
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const inputDir = process.env.UNI_INPUT_DIR || __dirname

export default defineConfig(({ mode }) => {
  // uni 的 vite 管线不读 .env 文件，VUE_APP_* 需在此显式烘焙进 define
  // 供 config/index.js 的 process.env.VUE_APP_* 引用；同时兼顾 HBuilderX GUI 发行
  const env = loadEnv(mode, inputDir, ['VUE_APP_', 'VITE_'])
  // 兜底：任何未被具体键命中的 process.env.X 访问也必须可解析——
  // 小程序无 process 全局，裸残留会在启动第一毫秒抛 ReferenceError（黑屏根因）
  const processEnv = { NODE_ENV: mode === 'development' ? 'development' : 'production', ...env }
  const customDefine = {
    'process.env': JSON.stringify(processEnv),
  }
  for (const [k, v] of Object.entries(env)) {
    customDefine[`process.env.${k}`] = JSON.stringify(v)
  }
  return {
    resolve: {
      alias: {
        '@': inputDir,
      },
    },
    define: customDefine,
    plugins: [
      uni(),
      {
        name: 'river-project-i18n',
        enforce: 'post',
        config() {
          // Run after uni's platform aliases, which otherwise select its v9 wrapper.
          return {
            resolve: {
              alias: [{
                find: /^vue-i18n(?:\/runtime)?$/,
                replacement: fileURLToPath(new URL('./node_modules/vue-i18n/dist/vue-i18n.esm-bundler.js', import.meta.url)),
              }],
            },
          }
        },
      },
    ],
  }
})
