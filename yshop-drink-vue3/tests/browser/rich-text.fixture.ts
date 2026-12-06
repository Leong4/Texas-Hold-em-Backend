import { createApp, h, nextTick, ref, shallowRef } from 'vue'
import { createPinia } from 'pinia'
import FcDesigner from '@form-create/designer'
import formCreate from '@form-create/element-ui'
import elementInstall from '@form-create/element-ui/auto-import'
import { createEditor, SlateTransforms } from '@wangeditor/editor'
import Editor from '@/components/Editor/src/Editor.vue'

const unsafe = 'javascript:void(0)'
const initial = '<p><strong>fixture</strong> <a href="' + unsafe + '" onclick="void(0)">canary</a> <a href="/help?x=1&amp;y=2">help</a></p>'
const checks: Record<string, boolean> = {}
const check = (name: string, value: unknown) => { checks[name] = Boolean(value) }
const step = async (name: string, run: () => Promise<void>) => {
  try { await run() } catch (error) {
    const description = error instanceof Error ? error.name + ': ' + error.message : typeof error
    document.getElementById('result')!.setAttribute('data-' + name + '-error', description.slice(0, 200))
  }
}
const wait = async <T>(read: () => T | undefined): Promise<T> => {
  for (let i = 0; i < 100; i++) {
    const value = read()
    if (value) return value
    await new Promise((resolve) => setTimeout(resolve, 20))
  }
  throw new Error('editor mount timed out')
}
const settle = () => new Promise((resolve) => setTimeout(resolve, 120))
const unsafeContent = (root: ParentNode) =>
  root.querySelector('[href^="javascript:" i], [src^="javascript:" i], [onclick], [onerror], [srcdoc]')

async function run() {
  await step('modern', async () => {
    const vm = shallowRef<InstanceType<typeof Editor>>()
    const value = ref(initial)
    const app = createApp({ render: () => h(Editor, {
      ref: vm,
      modelValue: value.value,
      editorConfig: { customAlert: undefined }
    }) })
    app.use(createPinia()).mount('#editor5')
    const instance = await wait(() => vm.value)
    let modern = await instance.getEditorRef()
    for (let index = 0; !modern && index < 100; index++) {
      await new Promise((resolve) => setTimeout(resolve, 20))
      modern = await instance.getEditorRef()
    }
    if (!modern) throw new Error('modern editor unavailable')
    const modernRoot = document.getElementById('editor5')!
    check('modern_initial_safe', !unsafeContent(modernRoot) && !modern.getHtml().includes(unsafe))
    check('modern_initial_formats', modernRoot.querySelector('strong')?.textContent === 'fixture' && modernRoot.querySelector('a[href^="/help"]'))
    value.value = '<p><a href="' + unsafe + '">later</a></p>'
    await nextTick()
    await new Promise((resolve) => setTimeout(resolve, 70))
    check('modern_model_update', modern.getHtml().includes('later') && !modern.getHtml().includes(unsafe))
    modern.setHtml('<p><strong>reset</strong><a href="' + unsafe + '">setter</a></p>')
    check('modern_set_html', modern.getHtml().includes('<strong>reset</strong>') && !modern.getHtml().includes(unsafe))
    await settle()
    modern.focus()
    await settle()
    modern.dangerouslyInsertHtml('<p><a href="' + unsafe + '" onclick="void(0)">pasted</a></p>')
    check('modern_html_paste', modern.getHtml().includes('pasted') && !modern.getHtml().includes(unsafe))
    await settle()
    const link = { type: 'link', url: unsafe, children: [{ text: 'fragment' }] }
    const fragment = [{ type: 'paragraph', children: [link] }]
    const data = new DataTransfer()
    data.setData('application/x-slate-fragment', btoa(encodeURIComponent(JSON.stringify(fragment))))
    modern.insertData(data)
    check('modern_fragment_paste', modern.getHtml().includes('fragment') && !JSON.stringify(modern.children).includes(unsafe))
    await settle()
    modern.blur()
    SlateTransforms.deselect(modern)
    document.getSelection()?.removeAllRanges()
    await settle()
    modern.setHtml('<p><a href="/legal">editable</a></p>')
    await settle()
    const p = modern.children[0] as { children: unknown[] }
    const index = p.children.findIndex((node) => typeof node === 'object' && node && 'url' in node)
    if (index < 0) throw new Error('modern link node not found')
    const path = [0, index]
    SlateTransforms.setNodes(modern, { url: '' } as never, { at: path })
    SlateTransforms.setNodes(modern, { url: unsafe } as never, { at: path })
    check('modern_link_reedit', !JSON.stringify(modern.children).includes(unsafe))
  })
  await step('media', async () => {
    const mediaRoot = document.createElement('div')
    document.body.append(mediaRoot)
    const mediaEditor = createEditor({ selector: mediaRoot, html: '<p>media</p>' })
    await settle()
    const video = { type: 'video', src: '<iframe src="/embed" srcdoc="canary" onerror="void(0)" sandbox="allow-same-origin"></iframe>', children: [{ text: '' }] }
    SlateTransforms.insertNodes(mediaEditor, video as never, { at: [1] })
    await new Promise((resolve) => setTimeout(resolve, 100))
    const frame = mediaRoot.querySelector('iframe')
    check('modern_video_sandbox', frame?.getAttribute('sandbox') === 'allow-scripts' && frame.getAttribute('referrerpolicy') === 'no-referrer' && !unsafeContent(mediaRoot))
    check('modern_video_src', frame?.getAttribute('src') === '/embed')
    const imageAlt = 'two "quotes" & one <symbol>'
    const imageLink = '/route?query=a%2525'
    const image = { type: 'image', src: '/image.png', alt: imageAlt, href: imageLink, children: [{ text: '' }] }
    SlateTransforms.insertNodes(mediaEditor, image as never, { at: [0, 1] })
    await settle()
    const exportHtml = mediaEditor.getHtml()
    const parsed = new DOMParser().parseFromString(exportHtml, 'text/html')
    const savedImage = parsed.querySelector('img')
    check('modern_image_serialization', savedImage?.getAttribute('alt') === imageAlt &&
      decodeURIComponent(savedImage.getAttribute('data-href') || '') === imageLink)
    SlateTransforms.deselect(mediaEditor)
    mediaEditor.setHtml(exportHtml)
    await settle()
    check('modern_image_roundtrip', JSON.stringify(mediaEditor.children).includes(imageLink))
    check('modern_media_roundtrip', mediaRoot.querySelector('iframe')?.getAttribute('sandbox') === 'allow-scripts')
  })
  await step('legacy', async () => {
    let legacy: any
    const config = { zIndex: 8, linkCheck: () => true }
    const init = (editor: unknown) => { legacy = editor }
    let disabledEditor: any
    const rules = [
      { type: 'FcEditor', field: 'copy', value: initial, props: { init, config, disabled: false } },
      { type: 'FcEditor', field: 'disabled-copy', value: '<p>disabled fixture</p>',
        props: { init: (editor: unknown) => { disabledEditor = editor }, config, disabled: true } }
    ]
    const SavedForm = FcDesigner.formCreate.$form()
    const app = createApp({ render: () => h(SavedForm, {
      rule: rules, option: { submitBtn: false, resetBtn: false }
    }) })
    formCreate.use(elementInstall)
    app.use(formCreate).use(FcDesigner).mount('#editor4')
    await wait(() => legacy?.$textElem?.elems?.[0])
    const edit = legacy.$textElem.elems[0] as HTMLElement
    check('legacy_init_config', legacy.config.zIndex === 8 && typeof legacy.txt.setJSON === 'function')
    check('legacy_initial_safe', !unsafeContent(edit) && !legacy.txt.html().includes(unsafe))
    check('legacy_initial_formats', edit.querySelector('strong')?.textContent === 'fixture' && edit.querySelector('a[href^="/help"]'))
    const imgHref = encodeURIComponent(unsafe)
    legacy.txt.html('<p><img src="/image.png" data-href="' + imgHref + '" onerror="void(0)"></p>')
    check('legacy_encoded_image_link', edit.querySelector('img') && !edit.querySelector('[data-href]') && !unsafeContent(edit))
    legacy.txt.html('<p><em>json-format</em><a href="/legal">json link</a></p>')
    const saved = legacy.txt.getJSON()
    legacy.txt.clear()
    legacy.txt.setJSON(saved)
    check('legacy_json_roundtrip', edit.querySelector('em')?.textContent === 'json-format' && edit.querySelector('a[href="/legal"]'))
    legacy.txt.html('<p>exec</p>')
    legacy.cmd.do('insertHTML', '<a href="' + unsafe + '" onclick="void(0)">inserted</a>')
    check('legacy_insert_html', edit.textContent?.includes('inserted') && !unsafeContent(edit))
    legacy.txt.html('<p>link text</p>')
    const range = document.createRange()
    range.selectNodeContents(edit.firstElementChild!)
    legacy.selection.saveRange(range)
    legacy.selection.restoreSelection()
    legacy.cmd.do('createLink', unsafe)
    check('legacy_exec_link', !unsafeContent(edit))
    legacy.txt.html('<p>paste target</p>')
    legacy.selection.restoreSelection()
    const clipboard = new DataTransfer()
    const alt = 'quoted " data-river-fixture="inert'
    clipboard.setData('text/html', `<p><img src="/image.png" alt='${alt}'></p>`)
    edit.dispatchEvent(new ClipboardEvent('paste', { clipboardData: clipboard, bubbles: true, cancelable: true }))
    await settle()
    const pasted = edit.querySelector('img')
    check('legacy_paste_preserves_quotes', pasted?.getAttribute('alt') === alt && !pasted.hasAttribute('data-river-fixture'))

    const disabledEdit = await wait<HTMLElement>(() => disabledEditor?.$textElem?.elems?.[0])
    const preview = disabledEditor.$textContainerElem.elems[0].querySelector('.w-e-content-preview')
    check('legacy_disabled', disabledEditor.isEnable === false && getComputedStyle(disabledEdit).display === 'none' &&
      preview?.textContent?.includes('disabled fixture'))
  })
  const result = document.getElementById('result')!
  result.textContent = JSON.stringify(checks)
  result.dataset.finished = 'true'
}
run()
