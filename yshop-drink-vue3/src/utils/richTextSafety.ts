import createDOMPurify from 'dompurify'

type UrlUse = 'link' | 'media' | 'image'

export function isSafeRichTextUrl(value: unknown, use: UrlUse = 'link'): value is string {
  if (typeof value !== 'string' || !value.trim() || /[\u0000-\u001f\u007f]/.test(value)) return false
  if (use === 'image' && /^data:image\/(?:png|jpe?g|gif|webp|bmp|avif);base64,[a-z0-9+/]+={0,2}$/i.test(value)) {
    return true
  }
  try {
    const { protocol } = new URL(value, 'https://relative.invalid/')
    return protocol === 'https:' || protocol === 'http:' ||
      (use === 'link' && (protocol === 'mailto:' || protocol === 'tel:'))
  } catch {
    return false
  }
}

export function decodeRichTextLink(value: unknown): string | undefined {
  if (typeof value !== 'string') return
  try {
    const decoded = decodeURIComponent(value)
    if (isSafeRichTextUrl(decoded)) return decoded
  } catch {
    // Older image links may contain malformed percent encoding.
  }
}

const purifier = createDOMPurify()
if (purifier.isSupported) {
  purifier.addHook('uponSanitizeAttribute', (node, attribute) => {
    const { attrName, attrValue } = attribute
    if (attrName === 'href' || attrName === 'xlink:href') {
      attribute.keepAttr = isSafeRichTextUrl(attrValue)
    } else if (attrName === 'data-href') {
      attribute.keepAttr = !!decodeRichTextLink(attrValue)
    } else if (attrName === 'src' || attrName === 'poster') {
      attribute.keepAttr = isSafeRichTextUrl(attrValue, node.nodeName === 'IMG' || attrName === 'poster' ? 'image' : 'media')
    }
  })
  purifier.addHook('afterSanitizeAttributes', (node) => {
    if (node.nodeName === 'IFRAME') {
      const allowed = ['src', 'width', 'height', 'allowfullscreen', 'title', 'loading']
      for (const name of node.getAttributeNames()) {
        if (!allowed.includes(name)) node.removeAttribute(name)
      }
      node.setAttribute('sandbox', 'allow-scripts')
      node.setAttribute('referrerpolicy', 'no-referrer')
    }
    if (node.nodeName === 'A' && node.getAttribute('target') === '_blank') {
      node.setAttribute('rel', 'noopener noreferrer')
    }
  })
}

const policy = {
  ADD_TAGS: ['iframe'],
  ADD_ATTR: ['target', 'sandbox', 'referrerpolicy'],
  FORBID_ATTR: ['srcdoc']
}

export function sanitizeRichTextHtml(value: unknown): string {
  return purifier.isSupported && typeof value === 'string' ? purifier.sanitize(value, policy) : ''
}

export function sanitizeRichTextElement(node: Element): Element | undefined {
  if (!purifier.isSupported) return
  try {
    purifier.sanitize(node, { ...policy, IN_PLACE: true })
    return node
  } catch {
    // DOMPurify refuses to retain a forbidden root element in place.
  }
}

export function openRichTextLink(value: unknown) {
  if (isSafeRichTextUrl(value)) window.open(value, '_blank', 'noopener,noreferrer')
}

export function escapeRichTextAttribute(value: unknown): string {
  return typeof value === 'string'
    ? value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    : ''
}
