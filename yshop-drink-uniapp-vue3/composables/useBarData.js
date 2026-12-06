import { computed, ref, unref } from 'vue'

import {
  getMyCoupons,
  getMenu,
  getAssetRecords,
  getBattles,
  getJourney,
  getRankCenter,
  getRankings,
  getShops,
  getWallet,
} from '../api/bar.js'

const SELECTED_SHOP_KEY = 'bar_selected_shop_id'

const FAILURE_LABELS = {
  coupons: '优惠券',
  menu: '菜单',
  rankCenter: '段位中心',
  rankings: '排行榜',
  battles: '桌台看板',
  wallet: '钱包',
  assetRecords: '资产流水',
  journey: '征程',
}

function uniApi() {
  if (typeof uni !== 'undefined') {
    return uni
  }
  return typeof globalThis !== 'undefined' ? globalThis.uni : null
}

function storageGet(key) {
  try {
    const api = uniApi()
    return api && typeof api.getStorageSync === 'function'
      ? api.getStorageSync(key)
      : null
  } catch (_error) {
    return null
  }
}

function storageSet(key, value) {
  try {
    const api = uniApi()
    if (api && typeof api.setStorageSync === 'function') {
      api.setStorageSync(key, String(value))
    }
  } catch (_error) {
    // A storage failure must not prevent the current page from loading.
  }
}

function accessToken() {
  const token = storageGet('accessToken')
  return token === null || token === undefined ? '' : String(token)
}

function shopIdOf(shop) {
  if (!shop || typeof shop !== 'object') {
    return null
  }
  const id = shop.id
  return id === null || id === undefined || id === '' ? null : id
}

function sameId(left, right) {
  return left !== null && left !== undefined && right !== null && right !== undefined && String(left) === String(right)
}

function emptyData() {
  return {
    coupons: null,
    menu: null,
    menuNotice: '',
    shopId: null,
    rankCenter: null,
    rankings: null,
    // #022 榜单分页/切换状态
    rankingsPageKey: null,
    rankingsHasMore: false,
    battles: null,
    wallet: null,
    assetRecords: null,
    scoreRecords: null,
    journey: null,
    failures: [],
    partial: false,
    authRequired: false,
  }
}

function safeError(error) {
  const kind = error && error.kind ? error.kind : 'api'
  const code = error && error.code !== undefined ? error.code : null
  const statusCode = error && error.statusCode !== undefined ? error.statusCode : null
  const message = error && error.message ? String(error.message) : '请求失败'
  return { kind, code, statusCode, message }
}

function emptyShopError() {
  return { kind: 'empty', code: null, statusCode: null, message: '暂无可用门店' }
}

function authError() {
  return { kind: 'auth', code: 401, statusCode: null, message: '请先登录后查看会员数据' }
}

function normalizeShops(value) {
  if (!Array.isArray(value)) {
    throw { kind: 'protocol', message: '门店接口返回格式错误' }
  }

  return value.filter(shop => shop && typeof shop === 'object' && shop.id !== null && shop.id !== undefined && shop.id !== '')
}

function pageName(page) {
  return String(unref(page) || 'home').toLowerCase()
}

function readOption(options, key, fallback) {
  const value = options && options[key]
  return value === undefined || value === null ? fallback : unref(value)
}

/**
 * Shared data layer for the bar experience pages.
 *
 * The page owns its onShow lifecycle and calls refresh(). This composable only
 * uses Vue refs/computed and the bar API functions; it never starts a lifecycle
 * hook of its own.
 */
export function useBarData(page = 'home', options = {}) {
  options = options || {}
  const shops = ref([])
  const selectedShop = ref(null)
  const loading = ref(false)
  const error = ref(null)
  const data = ref(emptyData())
  const authToken = ref('')
  const authReady = ref(false)
  const authRequired = ref(false)
  // 店主口径（2026-11-10）：榜单只保留积分榜，默认本周周榜
  const rankPeriod = ref(readOption(options, 'period', 'total'))
  const rankBoard = ref(readOption(options, 'board', 'tier'))
  // #022：已加载榜单的缓存（key = shopId|board|period）——切回已看过的 tab 秒开，不重新拉接口
  const rankingsCache = ref({})
  let requestVersion = 0

  const isLoggedIn = computed(() => Boolean(authToken.value))

  function resolveShop(list) {
    const configuredShop = unref(options.shop)
    const configuredId = readOption(options, 'shopId', shopIdOf(configuredShop))
    const currentId = shopIdOf(selectedShop.value)
    const storedId = storageGet(SELECTED_SHOP_KEY)
    const candidateIds = [configuredId, currentId, storedId]

    for (const candidateId of candidateIds) {
      const found = list.find(shop => sameId(shop.id, candidateId))
      if (found) {
        return found
      }
    }

    // This is the first actual shop from /shops, never a fabricated fallback.
    return list[0] || null
  }

  function setSelectedShop(shop) {
    selectedShop.value = shop
    if (shop) {
      storageSet(SELECTED_SHOP_KEY, shop.id)
    }
  }

  function makeJobs(shop, silent = false) {
    const shopId = shop.id
    const currentPage = pageName(page)
    let pageNo = readOption(options, 'pageNo', 1)
    const pageSize = readOption(options, 'pageSize', 10)
    const seasonId = readOption(options, 'seasonId', undefined)
    const assetType = readOption(options, 'assetType', undefined)
    const itemId = readOption(options, 'itemId', undefined)
    // #022：静默轮询只刷新第 1 页；触底加载的后续页不会被轮询覆盖/重复追加
    if (silent && Number(pageNo) > 1) {
      if (currentPage === 'ranks' || currentPage === 'records') return []
      pageNo = 1
    }

    if (['scan', 'admission'].includes(currentPage)) {
      const jobs = [['battles', () => getBattles(shopId)]]
      if (isLoggedIn.value) jobs.push(['wallet', () => getWallet(shopId)])
      return jobs
    }
    if (currentPage === 'home') {
      const jobs = [
        ['rankCenter', () => getRankCenter(shopId)],
        ['battles', () => getBattles(shopId)],
      ]
      if (isLoggedIn.value) {
        jobs.push(['wallet', () => getWallet(shopId)])
      }
      return jobs
    }

    if (currentPage === 'menu') {
      // Products and orders live in the mall shop domain; bar shops only expose
      // an explicit mall_shop_id mapping. Unmapped shops must stay blocked.
      const jobs = []
      const mallShopId = shop.mallShopId
      if (mallShopId === null || mallShopId === undefined || mallShopId === '') {
        data.value.menuNotice = '门店未配置菜单映射，暂不可展示菜单；可直接向店员点单'
      } else {
        jobs.push(['menu', () => getMenu(mallShopId)])
      }
      if (isLoggedIn.value) jobs.push(['wallet', () => getWallet(shopId)])
      return jobs
    }
    if (currentPage === 'warehouse') {
      if (!isLoggedIn.value) return null
      return [['wallet', () => getWallet(shopId)], ['coupons', () => getMyCoupons({page: pageNo, pagesize: pageSize})]]
    }

    if (currentPage === 'ranks') {
      return [[
        'rankings',
        () => getRankings({
          shopId,
          board: rankBoard.value,
          period: rankPeriod.value,
          pageNo,
          pageSize,
        }),
      ]]
    }

    if (currentPage === 'tables') {
      return [['battles', () => getBattles(shopId)]]
    }

    if (currentPage === 'member') {
      if (!isLoggedIn.value) {
        return null
      }
      return [
        ['wallet', () => getWallet(shopId)],
        ['journey', () => getJourney(shopId, seasonId === undefined ? undefined : { seasonId })],
      ]
    }

    if (currentPage === 'records') {
      if (!isLoggedIn.value) {
        return null
      }
      return [[
        'assetRecords',
        () => getAssetRecords({ shopId, assetType, itemId, pageNo, pageSize }),
      ]]
    }

    return []
  }

  async function loadPage(shop, version, silent = false) {
    if (version !== requestVersion) {
      return null
    }

    // #022 防闪屏核心：加载/切换**不再清空已展示数据**——保留旧内容与 loading 状态，
    // 新数据就绪后原位替换；失败保留旧列表 + 局部/整页错误提示（可重试）。
    if (!silent) {
      authRequired.value = false
      error.value = null
      loading.value = true
    }

    const currentPage = pageName(page)
    if (!['home', 'ranks', 'tables', 'member', 'records', 'warehouse', 'menu', 'scan', 'admission'].includes(currentPage)) {
      error.value = { kind: 'validation', code: 400, statusCode: null, message: `不支持的酒馆页面：${currentPage}` }
      loading.value = false
      return null
    }

    const jobs = makeJobs(shop, silent)
    if (jobs === null) {
      data.value.authRequired = true
      authRequired.value = true
      error.value = authError()
      loading.value = false
      return null
    }

    const settled = await Promise.allSettled(jobs.map(([, task]) => task()))
    if (version !== requestVersion) {
      return null
    }

    const failures = []
    settled.forEach((result, index) => {
      const [key] = jobs[index]
      if (result.status === 'fulfilled') {
        // #022：榜单分页**追加**而非覆盖——同 shop+board+period 且第 2 页起才拼接，防止滑到底后旧内容消失
        if (key === 'rankings') {
          const pageKey = `${shop.id}|${rankBoard.value}|${rankPeriod.value}`
          const payload = result.value
          const nextList = Array.isArray(payload && payload.list) ? payload.list : []
          const prev = data.value.rankings
          const prevList = (data.value.rankingsPageKey === pageKey && Array.isArray(prev && prev.list))
            ? prev.list : []
          const merged = Number(readOption(options, 'pageNo', 1)) > 1 && prevList.length
            ? prevList.concat(nextList) : nextList
          data.value.rankings = { ...payload, list: merged }
          data.value.rankingsPageKey = pageKey
          data.value.rankingsHasMore = merged.length < (Number(payload && payload.total) || 0)
          rankingsCache.value[pageKey] = data.value.rankings
          return
        }
        data.value[key] = result.value
        return
      }

      const failure = safeError(result.reason)
      failures.push({
        key,
        kind: failure.kind,
        code: failure.code,
        message: failure.message,
      })
    })

    data.value.failures = failures
    data.value.partial = failures.length > 0 && failures.length < jobs.length
    authRequired.value = failures.some(failure => failure.kind === 'auth')
    data.value.authRequired = authRequired.value
    const allAuthFailures = failures.length > 0 && failures.every(failure => failure.kind === 'auth')
    if ((failures.length === 1 && jobs.length === 1) || allAuthFailures) {
      error.value = failures[0]
    } else if (failures.length > 0 && failures.length < jobs.length) {
      error.value = {
        kind: 'partial',
        code: null,
        statusCode: null,
        message: `部分数据加载失败：${failures.map(failure => FAILURE_LABELS[failure.key] || failure.key).join('、')}`,
        failures,
      }
    } else if (failures.length > 0) {
      error.value = {
        kind: 'api',
        code: null,
        statusCode: null,
        message: `数据加载失败：${failures.map(failure => FAILURE_LABELS[failure.key] || failure.key).join('、')}`,
        failures,
      }
    } else if (silent) {
      // 静默刷新全部成功时清掉滞留的旧错误提示。
      error.value = null
    }

    loading.value = false
    return data.value
  }

  /**
   * refresh({ silent: true }) 用于页面可见期间的定时轮询：
   * 不置 loading、不清空已展示数据，失败时保留旧数据只更新 error。
   */
  async function refresh(options) {
    const silent = Boolean(options && options.silent)
    const version = ++requestVersion
    authToken.value = accessToken()
    authReady.value = true
    // #022 防闪屏：非静默刷新也**不清空已展示数据**，保留旧内容直至新数据原位替换
    if (!silent) {
      loading.value = true
      error.value = null
      authRequired.value = false
    }

    try {
      const result = normalizeShops(await getShops())
      if (version !== requestVersion) {
        return null
      }

      shops.value = result
      const shop = resolveShop(result)
      if (!shop) {
        selectedShop.value = null
        if (!silent) {
          data.value = emptyData()
        }
        error.value = emptyShopError()
        return null
      }

      setSelectedShop(shop)
      return await loadPage(shop, version, silent)
    } catch (reason) {
      if (version === requestVersion) {
        const failure = safeError(reason)
        error.value = failure
        authRequired.value = failure.kind === 'auth'
        data.value.authRequired = authRequired.value
      }
      return null
    } finally {
      if (version === requestVersion) {
        loading.value = false
      }
    }
  }

  async function selectShop(shop) {
    const shopId = shopIdOf(shop)
    const validShop = shops.value.find(item => sameId(item.id, shopId))
    if (!validShop) {
      error.value = { kind: 'validation', code: 400, statusCode: null, message: '请选择有效门店' }
      return false
    }

    const version = ++requestVersion
    authToken.value = accessToken()
    authReady.value = true
    setSelectedShop(validShop)
    // #022：切换门店后旧门店的榜单/分页不可再展示——仅此处允许清空榜单状态
    if (data.value.rankingsPageKey && !String(data.value.rankingsPageKey).startsWith(`${String(validShop.id)}|`)) {
      data.value.rankings = null
      data.value.rankingsPageKey = null
      data.value.rankingsHasMore = false
    }
    await loadPage(validShop, version)
    return version === requestVersion
  }

  async function setRankFilter(period, board = rankBoard.value) {
    rankPeriod.value = period || 'total'
    rankBoard.value = board || 'tier'
    if (pageName(page) !== 'ranks' || !selectedShop.value) {
      return null
    }

    // #022：已加载过的榜单直接用缓存秒开，不重新拉接口（轮询在可见期间会持续更新缓存）
    const cacheKey = `${selectedShop.value.id}|${rankBoard.value}|${rankPeriod.value}`
    const cached = rankingsCache.value[cacheKey]
    if (cached) {
      data.value.rankings = cached
      data.value.rankingsPageKey = cacheKey
      data.value.rankingsHasMore = (Array.isArray(cached.list) ? cached.list.length : 0) <
        (Number(cached && cached.total) || 0)
      error.value = null
      return 'cached'
    }

    const version = ++requestVersion
    authToken.value = accessToken()
    authReady.value = true
    return loadPage(selectedShop.value, version)
  }

  return {
    shops,
    selectedShop,
    loading,
    error,
    data,
    refresh,
    selectShop,
    setRankFilter,
    isLoggedIn,
    authReady,
    authRequired,
    rankPeriod,
    rankBoard,
  }
}

export { SELECTED_SHOP_KEY }
