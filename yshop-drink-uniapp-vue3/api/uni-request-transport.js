const ABSOLUTE_URL = /^(?:[a-z][a-z\d+.-]*:)?\/\//i

export function buildRequestUrl(baseURL, requestURL) {
  const path = typeof requestURL === 'string' ? requestURL : ''
  if (!baseURL || !path || ABSOLUTE_URL.test(path)) return path

  const base = String(baseURL).replace(/\/+$/, '')
  const relativePath = path.replace(/^\/+/, '')
  return `${base}/${relativePath}`
}

export function requestWithUni(requestOptions) {
  return new Promise((resolve, reject) => {
    const uniApi = typeof uni === 'undefined' ? null : uni
    if (!uniApi || typeof uniApi.request !== 'function') {
      reject(new Error('uni.request is unavailable'))
      return
    }

    let settled = false
    const finish = (callback, value) => {
      if (settled) return
      settled = true
      callback(value)
    }

    try {
      const requestTask = uniApi.request({
        ...requestOptions,
        success: response => finish(resolve, response),
        fail: error => finish(reject, error),
      })

      if (requestTask && typeof requestTask.then === 'function') {
        requestTask.then(
          response => finish(resolve, response),
          error => finish(reject, error),
        )
      }
    } catch (error) {
      finish(reject, error)
    }
  })
}
