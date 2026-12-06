import { Boot, SlateElement, SlateNode } from '@wangeditor/editor'
import type { IDomEditor, SlateDescendant } from '@wangeditor/editor'
import { escapeRichTextAttribute, isSafeRichTextUrl, sanitizeRichTextHtml } from '@/utils/richTextSafety'

function parseVideoFrame(value: unknown): HTMLIFrameElement | undefined {
  if (typeof value !== 'string' || !/^<iframe[\s>]/i.test(value)) return
  const template = document.createElement('template')
  template.innerHTML = sanitizeRichTextHtml(value)
  const frame = template.content.firstElementChild
  if (frame instanceof HTMLIFrameElement && frame.getAttribute('src')) return frame
}

function safeVideoSource(value: unknown): string {
  if (typeof value !== 'string') return ''
  if (/^<iframe[\s>]/i.test(value)) return parseVideoFrame(value)?.outerHTML || ''
  return isSafeRichTextUrl(value, 'media') ? value : ''
}

function sanitizeFields(type: unknown, fields: object) {
  const clean = { ...fields }
  if ('url' in clean && clean.url != null && !isSafeRichTextUrl(clean.url)) clean.url = ''
  if ('href' in clean && clean.href != null && !isSafeRichTextUrl(clean.href)) clean.href = ''
  if ('src' in clean && clean.src != null) {
    clean.src = type === 'video'
      ? safeVideoSource(clean.src)
      : isSafeRichTextUrl(clean.src, type === 'image' ? 'image' : 'media') ? clean.src : ''
  }
  if ('poster' in clean && clean.poster != null && !isSafeRichTextUrl(clean.poster, 'image')) clean.poster = ''
  return clean
}

function sanitizeDescendant(node: SlateDescendant): SlateDescendant {
  if (!SlateElement.isElement(node)) return node
  const type = 'type' in node ? node.type : undefined
  return { ...node, ...sanitizeFields(type, node), children: node.children.map(sanitizeDescendant) }
}

function withRichTextSafety<T extends IDomEditor>(editor: T): T {
  const { apply, setHtml, dangerouslyInsertHtml, getHtml } = editor
  editor.setHtml = (html) => setHtml.call(editor, sanitizeRichTextHtml(html))
  editor.dangerouslyInsertHtml = (html, isRecursive) =>
    dangerouslyInsertHtml.call(editor, sanitizeRichTextHtml(html), isRecursive)
  editor.getHtml = () => sanitizeRichTextHtml(getHtml.call(editor))
  editor.apply = (operation) => {
    if (operation.type === 'insert_node' && SlateElement.isElement(operation.node)) {
      apply.call(editor, { ...operation, node: sanitizeDescendant(operation.node) })
      return
    }
    if (operation.type === 'set_node') {
      const node = SlateNode.get(editor, operation.path)
      if (SlateElement.isElement(node)) {
        const changes = operation.newProperties
        const type = 'type' in changes ? changes.type : 'type' in node ? node.type : undefined
        const newProperties = sanitizeFields(type, changes)
        const properties = { ...operation.properties }
        if ('type' in changes && !('src' in changes) && 'src' in node) {
          const clean = sanitizeFields(type, { src: node.src })
          if ('src' in clean && clean.src !== node.src) {
            Object.assign(newProperties, { src: clean.src })
            Object.assign(properties, { src: node.src })
          }
        }
        apply.call(editor, { ...operation, properties, newProperties })
        return
      }
    }
    apply.call(editor, operation)
  }
  return editor
}

Boot.registerPlugin(withRichTextSafety)

// The vendor serializers interpolate raw Slate fields into HTML attributes.
Boot.registerElemToHtml({
  type: 'link',
  elemToHtml(node, children) {
    const { url, target = '_blank' } = node as { url?: string; target?: string }
    return `<a href="${escapeRichTextAttribute(url)}" target="${escapeRichTextAttribute(target)}">${children}</a>`
  }
})

Boot.registerElemToHtml({
  type: 'image',
  elemToHtml(node) {
    const { src, alt, href, style } = node as {
      src?: string
      alt?: string
      href?: string
      style?: { width?: string; height?: string }
    }
    const template = document.createElement('template')
    const image = template.content.ownerDocument.createElement('img')
    image.setAttribute('src', typeof src === 'string' ? src : '')
    image.setAttribute('alt', typeof alt === 'string' ? alt : '')
    image.setAttribute('data-href', typeof href === 'string' ? encodeURIComponent(Array.from(href, (char) => /[\uD800-\uDFFF]/u.test(char) ? '\uFFFD' : char).join('')) : '')
    if (style?.width) image.style.width = style.width
    if (style?.height) image.style.height = style.height
    return image.outerHTML
  }
})

Boot.registerElemToHtml({
  type: 'video',
  elemToHtml(node) {
    const { src, poster, width = 'auto', height = 'auto' } = node as {
      src?: string
      poster?: string
      width?: string
      height?: string
    }
    const frame = parseVideoFrame(src)
    const w = escapeRichTextAttribute(String(width))
    const h = escapeRichTextAttribute(String(height))
    if (frame) {
      frame.setAttribute('width', String(width))
      frame.setAttribute('height', String(height))
    }
    const media = frame?.outerHTML ??
      `<video poster="${escapeRichTextAttribute(poster)}" controls="true" width="${w}" height="${h}"><source src="${escapeRichTextAttribute(src)}" type="video/mp4"></video>`
    return `<div data-w-e-type="video" data-w-e-is-void>${media}</div>`
  }
})
