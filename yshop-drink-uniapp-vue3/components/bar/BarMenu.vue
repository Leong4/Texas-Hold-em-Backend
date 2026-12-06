<template>
  <view class="river-menu river-box river-menu--flat" :style="themeStyle">
    <view class="river-menu-assets river-box" aria-label="水卡与仓库">
      <button
        class="river-menu-asset river-menu-asset--card river-box river-button"
        type="button"
        :aria-label="loggedIn ? `水卡余额 ${waterCardLabel}` : '登录后查看水卡余额'"
        @click="openWaterCard"
      >
        <text class="river-menu-eyebrow river-box">WATER CARD</text>
        <text class="river-menu-asset-value river-box">{{ waterCardLabel }}</text>
        <text class="river-menu-asset-note river-box">水卡余额</text>
      </button>
      <button
        class="river-menu-asset river-menu-asset--warehouse river-box river-button"
        type="button"
        aria-label="打开仓库"
        @click="navigate('warehouse')"
      >
        <text class="river-menu-warehouse-mark river-box" aria-hidden="true"></text>
        <view class="river-menu-warehouse-copy river-box">
          <text class="river-menu-asset-title river-box">仓库</text>
          <text class="river-menu-asset-note river-box">优惠券 / 入场券</text>
        </view>
      </button>
    </view>

    <view v-if="isPreview" class="river-menu-preview-banner river-box" role="note">演示商品 · 不可下单</view>
    <view v-if="loading" class="river-menu-status river-box" role="status" aria-live="polite">正在更新菜单…</view>
    <!-- 店主反馈（2026-11-10）：单店经营不存在切换门店场景，「已切换门店」提示整体移除 -->
    <view v-if="notice" class="river-menu-notice river-box" role="status" aria-live="polite">{{ notice }}</view>

    <view v-if="categoryList.length" class="river-menu-body river-box">
      <view class="river-menu-category-rail river-box" aria-label="商品分类">
        <button
          v-for="category in categoryList"
          :key="categoryKey(category)"
          class="river-menu-category river-box river-button"
          :class="{ 'river-menu-category--active': categoryKey(category) === activeCategoryKey }"
          type="button"
          :aria-label="`查看${category.name || '商品分类'}`"
          :aria-pressed="categoryKey(category) === activeCategoryKey"
          @click="selectCategory(category)"
        >
          <text class="river-menu-category-name river-box">{{ category.name || '未命名分类' }}</text>
          <text v-if="categoryCount(category)" class="river-menu-category-count river-box">{{ categoryCount(category) }}</text>
        </button>
      </view>

      <view class="river-menu-products river-box" role="group" :aria-label="activeCategory?.name || '菜单商品'">
        <view v-if="!activeGoods.length" class="river-menu-empty river-menu-empty--category river-box">
          <text class="river-menu-empty-title river-box">这个分类暂时没有商品</text>
          <text class="river-menu-empty-copy river-box">商品上架后，会在这里显示。</text>
        </view>

        <view
          v-for="goods in activeGoods"
          :key="goodsKey(goods)"
          class="river-menu-product river-box"
        >
          <image
            v-if="goods.image"
            class="river-menu-product-image river-box"
            :src="goods.image"
            mode="aspectFill"
            :aria-label="`${goodsName(goods)}图片`"
          />
          <view v-else class="river-menu-product-image river-menu-product-image--placeholder river-box" role="img" :aria-label="`${goodsName(goods)}暂无图片`">
            <view class="river-menu-placeholder-ring river-box" aria-hidden="true"></view>
          </view>

          <view class="river-menu-product-main river-box">
            <view class="river-menu-product-heading river-box">
              <text class="river-menu-product-name river-box">{{ goodsName(goods) }}</text>
              <text class="river-menu-product-price river-box">{{ goodsPrice(goods) }}</text>
            </view>
            <text class="river-menu-product-info river-box">{{ goodsInfo(goods) }}</text>

            <view class="river-menu-product-actions river-box">
              <view class="river-menu-product-action-copy river-box">
                <text v-if="requiresSpec(goods) && !canPickSpec(goods)" class="river-menu-product-hint river-box">规格待配置</text>
                <text v-else-if="requiresSpec(goods)" class="river-menu-product-hint river-box">多规格，请选规格</text>
                <text v-else-if="isSoldOut(goods)" class="river-menu-product-hint river-box">暂时售罄</text>
                <text v-else-if="!estimateOf(goods)" class="river-menu-product-hint river-box">本地预估，价格待确认</text>
              </view>

              <button
                v-if="requiresSpec(goods)"
                class="river-menu-spec-button river-box river-button"
                type="button"
                :disabled="!canPickSpec(goods)"
                :aria-label="canPickSpec(goods) ? `${goodsName(goods)}选规格` : `${goodsName(goods)}规格待配置`"
                @click="openSpec(goods)" :class="{ 'river-button--disabled': !canPickSpec(goods) }"
              >
                选规格
              </button>
              <view v-else class="river-menu-quantity river-box" :aria-label="`${goodsName(goods)}数量`">
                <button
                  class="river-menu-quantity-button river-box river-button"
                  type="button"
                  :disabled="quantityFor(goods) < 1"
                  :aria-label="`减少${goodsName(goods)}`"
                  @click="decrease(goods)" :class="{ 'river-button--disabled': quantityFor(goods) < 1 }"
                >
                  −
                </button>
                <text class="river-menu-quantity-value river-box" aria-live="polite">{{ quantityFor(goods) }}</text>
                <button
                  class="river-menu-quantity-button river-box river-button"
                  type="button"
                  :disabled="isSoldOut(goods)"
                  :aria-label="`增加${goodsName(goods)}`"
                  @click="increase(goods)" :class="{ 'river-button--disabled': isSoldOut(goods) }"
                >
                  ＋
                </button>
              </view>
            </view>
          </view>
        </view>
      </view>
    </view>

    <view v-else-if="!loading" class="river-menu-empty river-box" role="status">
      <view class="river-menu-empty-mark river-box" aria-hidden="true"><view class="river-menu-empty-line river-box"></view></view>
      <text class="river-menu-empty-title river-box">菜单正在准备</text>
      <text class="river-menu-empty-copy river-box">商品上架后，会在这里显示。<br />现在可以直接向店员点单。</text>
      <button class="river-menu-refresh-button river-box river-button" type="button" @click="refreshMenu">重新加载</button>
    </view>

    <view class="river-menu-cart-bar river-box" :class="{ 'river-menu-cart-bar--empty': !cartSummary.count }">
      <button
        class="river-menu-cart-summary river-box river-button"
        type="button"
        :disabled="!cartSummary.count"
        :aria-label="cartSummary.count ? `打开购物清单，共${cartSummary.count}件` : '购物清单为空'"
        @click="cartOpen = true" :class="{ 'river-button--disabled': !cartSummary.count }"
      >
        <view class="river-menu-cart-mark river-box" aria-hidden="true"><text class="river-box">{{ cartSummary.count || '0' }}</text></view>
        <view class="river-menu-cart-copy river-box">
          <text class="river-menu-cart-title river-box">购物清单</text>
          <text class="river-menu-cart-count river-box">{{ cartSummary.count ? `${cartSummary.count} 件` : '选好商品后预览' }}</text>
        </view>
      </button>
      <view class="river-menu-cart-total river-box">
        <text v-for="totalLine in cartTotalLines" :key="totalLine" class="river-menu-cart-total-value river-box">{{ totalLine }}</text>
      </view>
      <button
        class="river-menu-checkout-button river-box river-button"
        type="button"
        :disabled="!cartSummary.count"
        :aria-label="cartSummary.count ? '核对订单' : '暂无商品可核对'"
        @click="goCheckout" :class="{ 'river-button--disabled': !cartSummary.count }"
      >
        核对订单
      </button>
    </view>

    <view v-if="cartOpen" class="river-menu-overlay river-box" @click.self="cartOpen = false">
      <view class="river-menu-sheet river-box" role="dialog" aria-modal="true" aria-labelledby="river-menu-cart-title">
        <view class="river-menu-sheet-header river-box">
          <view class="river-box">
            <text id="river-menu-cart-title" class="river-menu-sheet-title river-box">购物清单</text>
            <text class="river-menu-sheet-subtitle river-box">当前页面本地保存</text>
          </view>
          <button class="river-menu-close-button river-box river-button" type="button" aria-label="关闭购物清单" @click="cartOpen = false">×</button>
        </view>

        <view v-if="cartLines.length" class="river-menu-sheet-lines river-box">
          <view v-for="line in cartLines" :key="line.cartKey" class="river-menu-cart-line river-box">
            <view class="river-menu-cart-line-copy river-box">
              <text class="river-menu-cart-line-name river-box">{{ goodsName(line.goods) }}</text>
              <text class="river-menu-cart-line-price river-box">{{ line.sku && line.sku.sku ? `${line.sku.sku} · ` : '' }}{{ linePriceLabel(line) }}</text>
            </view>
            <view class="river-menu-cart-line-actions river-box">
              <button class="river-menu-quantity-button river-box river-button" type="button" :aria-label="`减少${goodsName(line.goods)}`" @click="decreaseLine(line)">−</button>
              <text class="river-menu-quantity-value river-box">{{ line.quantity }}</text>
              <button class="river-menu-quantity-button river-box river-button" type="button" :disabled="line.quantity >= 99" :aria-label="`增加${goodsName(line.goods)}`" @click="increaseLine(line)" :class="{ 'river-button--disabled': line.quantity >= 99 }">＋</button>
              <button class="river-menu-remove-button river-box river-button" type="button" :aria-label="`删除${goodsName(line.goods)}`" @click="removeLine(line)">删除</button>
            </view>
          </view>
        </view>
        <view v-else class="river-menu-sheet-empty river-box">购物清单为空</view>

        <view class="river-menu-sheet-footer river-box">
          <view class="river-menu-sheet-total river-box">
            <text v-for="totalLine in cartTotalLines" :key="`sheet-${totalLine}`" class="river-box">{{ totalLine }}</text>
          </view>
          <button class="river-menu-clear-button river-box river-button" type="button" :disabled="!cartLines.length" @click="clearCart" :class="{ 'river-button--disabled': !cartLines.length }">清空</button>
          <button class="river-menu-review-button river-box river-button" type="button" :disabled="!cartLines.length" @click="goCheckout" :class="{ 'river-button--disabled': !cartLines.length }">核对订单</button>
        </view>
      </view>
    </view>

    <view v-if="reviewOpen" class="river-menu-overlay river-box" @click.self="reviewOpen = false">
      <view class="river-menu-sheet river-menu-review-sheet river-box" role="dialog" aria-modal="true" aria-labelledby="river-menu-review-title">
        <view class="river-menu-sheet-header river-box">
          <view class="river-box">
            <text id="river-menu-review-title" class="river-menu-sheet-title river-box">核对订单</text>
            <text class="river-menu-sheet-subtitle river-box">只读预估清单</text>
          </view>
          <button class="river-menu-close-button river-box river-button" type="button" aria-label="关闭核对订单" @click="reviewOpen = false">×</button>
        </view>

        <view class="river-menu-review-list river-box">
          <view v-for="line in cartLines" :key="`review-${line.productId}`" class="river-menu-review-line river-box">
            <view class="river-menu-review-line-copy river-box">
              <text class="river-menu-cart-line-name river-box">{{ goodsName(line.goods) }}</text>
              <text class="river-menu-cart-line-price river-box">{{ line.quantity }} 件</text>
            </view>
            <text class="river-menu-review-price river-box">{{ linePriceLabel(line) }}</text>
          </view>
        </view>

        <view class="river-menu-review-notice river-box" role="note">
          <text class="river-box">精确金额暂未核定</text>
          <text class="river-menu-review-secondary river-box">服务端核算后才可确认支付。</text>
        </view>
        <view class="river-menu-review-actions river-box">
          <button class="river-menu-review-back river-box river-button" type="button" @click="reviewOpen = false">返回菜单</button>
          <button class="river-menu-pay-button river-box river-button river-button--disabled" type="button" disabled aria-label="支付暂未接通">支付（暂未接通）</button>
        </view>
      </view>
    </view>

    <view v-if="specOpen" class="river-menu-overlay river-box" @click.self="closeSpec">
      <view class="river-menu-sheet river-box" role="dialog" aria-modal="true" aria-labelledby="river-menu-spec-title">
        <view class="river-menu-sheet-header river-box">
          <view class="river-box">
            <text id="river-menu-spec-title" class="river-menu-sheet-title river-box">选规格</text>
            <text class="river-menu-sheet-subtitle river-box">{{ specGoods ? goodsName(specGoods) : '' }}</text>
          </view>
          <button class="river-menu-close-button river-box river-button" type="button" aria-label="关闭选规格" @click="closeSpec">×</button>
        </view>

        <view v-if="specOptions" class="river-menu-spec-groups river-box">
          <view v-for="(option, optionIndex) in specOptions" :key="option.name" class="river-menu-spec-group river-box">
            <text class="river-menu-spec-name river-box">{{ option.name }}</text>
            <view class="river-menu-spec-values river-box">
              <button
                v-for="value in option.values"
                :key="value"
                class="river-menu-spec-value river-box river-button"
                :class="{ 'river-menu-spec-value--active': specSelected[optionIndex] === value }"
                type="button"
                :aria-pressed="specSelected[optionIndex] === value"
                @click="selectSpec(optionIndex, value)"
              >
                {{ value }}
              </button>
            </view>
          </view>
        </view>
        <view v-else class="river-menu-sheet-empty river-box">规格信息加载不完整，请刷新菜单</view>

        <view class="river-menu-sheet-footer river-box">
          <view class="river-menu-sheet-total river-box">
            <text class="river-box">{{ specPriceLabel }}</text>
          </view>
          <button class="river-menu-review-button river-box river-button" type="button" :disabled="!specComplete" @click="addSpecToCart" :class="{ 'river-button--disabled': !specComplete }">
            {{ specComplete ? '加入清单' : '请选全规格' }}
          </button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { riverTheme, resolveBrandTheme, brandStyle } from '../../config/brand-theme.js'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import { estimateCart, productEstimate, singleSku, skuEstimate, specOptionsOf, matchSku } from '../../utils/menu-cart.js'
import { formatFen, formatTenths } from '../../utils/bar-format.js'
import { buildCheckoutHandoff, checkoutIdentity, writeCartForCheckout } from '../../utils/bar-checkout.js'
import { useMainStore } from '../../store/store'
import { VUE_APP_API_URL } from '../../config'

const props = defineProps({
  theme: { type: Object, default: () => riverTheme },
  categories: {
    type: Array,
    default: () => [],
  },
  wallet: {
    type: Object,
    default: null,
  },
  loggedIn: {
    type: Boolean,
    default: false,
  },
  shopId: {
    type: [String, Number],
    default: null,
  },
  loading: {
    type: Boolean,
    default: false,
  },
  // Mapped mall shop for checkout handoff: { mallShopId, name }; null = 未配置映射.
  checkoutShop: {
    type: Object,
    default: null,
  },
  menuNotice: {
    type: String,
    default: '',
  },
  previewPrices: {
    type: Object,
    default: null,
  },
})

const brand = computed(() => resolveBrandTheme(props.theme))
const themeStyle = computed(() => brandStyle(brand.value))
const emit = defineEmits(['navigate', 'refresh'])

const selectedCategoryId = ref(null)
const cart = ref({})
const notice = ref('')
const cartOpen = ref(false)
const reviewOpen = ref(false)
const lastShopKey = ref(valueKey(props.shopId))
// Multi-spec picker: key is the cart is `productId::sku` (sku = DO.sku string).
const specOpen = ref(false)
const specGoods = ref(null)
const specSelected = ref([])

const isPreview = computed(() => Boolean(props.previewPrices))

function valueKey(value) {
  return value === null || value === undefined ? '' : String(value)
}

function categoryKey(category) {
  return valueKey(category?.id ?? category?.categoryId ?? category?.name)
}

function goodsId(goods) {
  return goods?.id ?? goods?.productId ?? null
}

function goodsKey(goods) {
  return valueKey(goodsId(goods))
}

function goodsName(goods) {
  return goods?.storeName || goods?.name || '未命名商品'
}

function plainSummary(value) {
  if (value === null || value === undefined) return ''

  const namedEntities = {
    amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ',
    copy: '©', reg: '®', trade: '™', mdash: '—', ndash: '–', middot: '·', hellip: '…',
  }

  return String(value)
    .replace(/<!--[\s\S]*?-->/g, '')
    .replace(/<(script|style)\b[^>]*>[\s\S]*?<\/\1\s*>/gi, ' ')
    .replace(/<br\b[^>]*>/gi, '\n')
    .replace(/<(?:hr)\b[^>]*\/?>/gi, '\n')
    .replace(/<\/(?:p|div|li|h[1-6]|blockquote|section|article|ul|ol|pre)\s*>/gi, '\n')
    .replace(/<\/?[a-z][^>]*>/gi, '')
    .replace(/&(#x[\da-f]+|#\d+|[a-z][a-z\d]+);/gi, (entity, name) => {
      if (name[0] !== '#') {
        const key = name.toLowerCase()
        return Object.prototype.hasOwnProperty.call(namedEntities, key) ? namedEntities[key] : entity
      }
      const codePoint = name[1].toLowerCase() === 'x'
        ? Number.parseInt(name.slice(2), 16)
        : Number.parseInt(name.slice(1), 10)
      if (!Number.isInteger(codePoint) || codePoint < 0 || codePoint > 0x10ffff || (codePoint >= 0xd800 && codePoint <= 0xdfff)) return entity
      return String.fromCodePoint(codePoint)
    })
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t]*\n[ \t]*/g, '\n')
    .trim()
}

function goodsInfo(goods) {
  // 店主反馈（2026-11-10）：展示层剔除旧平台迁移括号（如"（导入自旧平台 #450）"），避免无意义噪音。
  const raw = plainSummary(goods?.storeInfo) || plainSummary(goods?.description) || plainSummary(goods?.unitName) || '—'
  return raw.replace(/[（(]导入自旧平台\s*#?\d+[）)]/g, '').trim() || '—'
}

function requiresSpec(goods) {
  return !singleSku(goods) || !goodsId(goods)
}

function estimateOf(goods) {
  if (props.previewPrices) return props.previewPrices[goods?.id] || null
  return productEstimate(goods)
}

function isSoldOut(goods) {
  if (goods?.stock === null || goods?.stock === undefined || goods?.stock === '') return false
  const stock = Number(goods.stock)
  return Number.isFinite(stock) && stock <= 0
}

function goodsPrice(goods) {
  const price = estimateOf(goods)
  if (!price) return '价格待确认'
  if (price.unit === 'card' && Number.isSafeInteger(price.amountMinor)) return formatTenths(price.amountMinor)
  if (price.unit === 'yuan' && Number.isSafeInteger(price.amountMinor)) return formatFen(price.amountMinor)
  return '价格待确认'
}

const categoryList = computed(() => {
  const categories = Array.isArray(props.categories) ? props.categories : []
  return categories.filter((category) => Array.isArray(category?.goodsList) && category.goodsList.length > 0)
})

const allGoods = computed(() => categoryList.value.flatMap((category) => category.goodsList))

const activeCategory = computed(() => {
  return categoryList.value.find((category) => categoryKey(category) === valueKey(selectedCategoryId.value)) || categoryList.value[0] || null
})

const activeCategoryKey = computed(() => categoryKey(activeCategory.value))

const activeGoods = computed(() => Array.isArray(activeCategory.value?.goodsList) ? activeCategory.value.goodsList : [])

const waterCardLabel = computed(() => {
  if (!props.loggedIn) return '登录后查看'
  if (!props.wallet || typeof props.wallet !== 'object' || !Object.prototype.hasOwnProperty.call(props.wallet, 'drinkCardTenths')) return '—'
  return formatTenths(props.wallet.drinkCardTenths)
})

function categoryCount(category) {
  return category.goodsList.reduce((total, goods) => total + quantityFor(goods), 0)
}

function quantityFor(goods) {
  const quantity = Number(cart.value[goodsKey(goods)])
  return Number.isInteger(quantity) && quantity > 0 ? quantity : 0
}

function lineFor(goods) {
  const quantity = quantityFor(goods)
  if (!quantity || !goodsId(goods)) return null
  return {
    cartKey: goodsKey(goods),
    productId: goodsId(goods),
    quantity,
    goods,
    sku: singleSku(goods),
    price: estimateOf(goods),
  }
}

// Multi-spec rows live under `productId::sku` keys; single-SKU rows keep the
// bare productId key. Every line carries the resolved SKU entry (or null).
const cartLines = computed(() => {
  const goodsById = new Map()
  allGoods.value.forEach((goods) => {
    if (goodsId(goods) && !goodsById.has(goodsKey(goods))) goodsById.set(goodsKey(goods), goods)
  })

  return Object.keys(cart.value)
    .map((cartKey) => {
      const sep = cartKey.indexOf('::')
      const baseKey = sep === -1 ? cartKey : cartKey.slice(0, sep)
      const goods = goodsById.get(baseKey)
      if (!goods) return null
      const quantity = Number(cart.value[cartKey])
      if (!Number.isInteger(quantity) || quantity < 1) return null
      let sku = null
      let price = null
      if (sep === -1) {
        sku = singleSku(goods)
        price = estimateOf(goods)
      } else {
        sku = goods?.productValue?.[cartKey.slice(sep + 2)] || null
        price = skuEstimate(sku)
      }
      return {
        cartKey,
        productId: goodsId(goods),
        quantity,
        goods,
        sku: sku && typeof sku === 'object' ? sku : null,
        price,
      }
    })
    .filter(Boolean)
})

const cartSummary = computed(() => {
  try {
    return estimateCart(cartLines.value.map((line) => ({
      productId: line.productId,
      quantity: line.quantity,
      price: line.price,
    })))
  } catch {
    const count = cartLines.value.reduce((sum, line) => sum + line.quantity, 0)
    return { count, yuanFen: 0, cardTenths: 0, unknownCount: count, complete: false }
  }
})

const cartTotalLines = computed(() => {
  if (!cartSummary.value.count) return ['未选择商品']

  const lines = []
  if (cartLines.value.some(line => line.price?.unit === 'yuan')) {
    lines.push(`预估 ${formatFen(cartSummary.value.yuanFen)}`)
  }
  if (cartLines.value.some(line => line.price?.unit === 'card')) {
    lines.push(`预估 ${formatTenths(cartSummary.value.cardTenths)}`)
  }
  if (!cartSummary.value.complete) lines.push('价格待确认')
  return lines.length ? lines : ['价格待确认']
})

function linePriceLabel(line) {
  if (line.price?.unit === 'card' && Number.isSafeInteger(line.price.amountMinor * line.quantity)) {
    return formatTenths(line.price.amountMinor * line.quantity)
  }
  if (line.price?.unit === 'yuan' && Number.isSafeInteger(line.price.amountMinor * line.quantity)) {
    return formatFen(line.price.amountMinor * line.quantity)
  }
  return line.sku ? '价格待确认' : (requiresSpec(line.goods) ? '规格待选' : '价格待确认')
}

function canPickSpec(goods) {
  return Boolean(goodsId(goods) && specOptionsOf(goods))
}

function updateQuantity(goods, quantity) {
  const id = goodsKey(goods)
  if (!id) return

  const next = { ...cart.value }
  if (quantity > 0) next[id] = Math.min(99, quantity)
  else delete next[id]
  cart.value = next
}

function updateCartKeyQuantity(cartKey, quantity) {
  if (!cartKey) return
  const next = { ...cart.value }
  if (quantity > 0) next[cartKey] = Math.min(99, quantity)
  else delete next[cartKey]
  cart.value = next
}

function increase(goods) {
  if (requiresSpec(goods) || isSoldOut(goods)) return
  const current = quantityFor(goods)
  if (current >= 99) {
    notice.value = '每种商品最多选择 99 件'
    return
  }
  updateQuantity(goods, current + 1)
}

function decrease(goods) {
  updateQuantity(goods, quantityFor(goods) - 1)
}

function remove(goods) {
  updateQuantity(goods, 0)
}

function increaseLine(line) {
  const current = Number(cart.value[line.cartKey]) || 0
  if (current >= 99) {
    notice.value = '每种商品最多选择 99 件'
    return
  }
  updateCartKeyQuantity(line.cartKey, current + 1)
}

function decreaseLine(line) {
  updateCartKeyQuantity(line.cartKey, (Number(cart.value[line.cartKey]) || 0) - 1)
}

function removeLine(line) {
  updateCartKeyQuantity(line.cartKey, 0)
}

// ---- multi-spec picker ----

const specOptions = computed(() => specOptionsOf(specGoods.value))
const specMatched = computed(() => matchSku(specGoods.value, specSelected.value))
const specComplete = computed(() => {
  const options = specOptions.value
  return Boolean(options) && specSelected.value.length === options.length && specMatched.value
})
const specPriceLabel = computed(() => {
  const price = skuEstimate(specMatched.value)
  return price && price.unit === 'yuan' ? formatFen(price.amountMinor) : '价格待确认'
})

function openSpec(goods) {
  if (!canPickSpec(goods)) return
  specGoods.value = goods
  specSelected.value = []
  specOpen.value = true
}

function closeSpec() {
  specOpen.value = false
  specGoods.value = null
  specSelected.value = []
}

function selectSpec(optionIndex, value) {
  const next = [...specSelected.value]
  next[optionIndex] = value
  specSelected.value = next
}

function addSpecToCart() {
  if (!specComplete.value || !goodsId(specGoods.value)) return
  const key = `${goodsKey(specGoods.value)}::${specMatched.value.sku}`
  updateCartKeyQuantity(key, (Number(cart.value[key]) || 0) + 1)
  notice.value = ''
  closeSpec()
}

function clearCart() {
  cart.value = {}
  cartOpen.value = false
}

function selectCategory(category) {
  selectedCategoryId.value = categoryKey(category)
}

function refreshMenu() {
  emit('refresh')
}

function navigate(route) {
  emit('navigate', route)
}

function openWaterCard() {
  if (!props.loggedIn) navigate('login')
}

function openReview() {
  if (!cartSummary.value.count) return
  cartOpen.value = false
  reviewOpen.value = true
}

// Real mode hands the cart to the existing checkout page, which owns the
// server-side exact confirmation and payment. Preview mode stays read-only.
function goCheckout() {
  if (isPreview.value) {
    openReview()
    return
  }
  if (!cartSummary.value.count) return
  cartOpen.value = false
  try {
    const identity = checkoutIdentity({ apiScope: VUE_APP_API_URL || '' })
    const handoff = buildCheckoutHandoff({
      lines: cartLines.value,
      checkoutShop: props.checkoutShop,
      identity,
    })
    if (!handoff.ok) {
      notice.value = handoff.reason
      return
    }
    writeCartForCheckout({
      identity,
      items: handoff.cartItems,
      onTakeover: () => uni.showToast({ title: '已切换到当前账号的购物清单', icon: 'none' }),
    })
    console.log('[cart-checkout] handoff ok, items=' + handoff.cartItems.length)
    const main = useMainStore()
    main.SET_ORDER_TYPE(handoff.orderType)
    main.SET_STORE({
      id: handoff.mallShopId,
      name: props.checkoutShop?.name || '',
      distance: 0,
      deliveryPrice: 0,
      min_price: 0,
    })
    main.DEL_COUPON()
    notice.value = ''
    uni.navigateTo({ url: '/pages-checkout/pay/pay' })
  } catch (error) {
    console.log('[cart-checkout] handoff failed: ' + (error?.message || 'unknown'))
    notice.value = error?.message || '暂时无法进入结算，请稍后重试'
  }
}

function syncCategories() {
  const firstCategory = categoryList.value[0]
  if (!firstCategory) {
    selectedCategoryId.value = null
    return
  }

  const stillExists = categoryList.value.some((category) => categoryKey(category) === valueKey(selectedCategoryId.value))
  if (!stillExists) selectedCategoryId.value = categoryKey(firstCategory)
}

function removeStaleCartItems() {
  const validIds = new Set(allGoods.value.map(goodsKey).filter(Boolean))
  const staleIds = Object.keys(cart.value).filter((id) => !validIds.has(id.split('::')[0]))
  if (!staleIds.length) return

  const next = { ...cart.value }
  staleIds.forEach((id) => delete next[id])
  cart.value = next
  notice.value = `菜单已更新，已移除 ${staleIds.length} 个下架商品`
}

watch(
  () => props.categories,
  () => {
    syncCategories()
    removeStaleCartItems()
  },
  { deep: true, immediate: true },
)

watch(
  () => props.shopId,
  (nextShopId) => {
    const nextKey = valueKey(nextShopId)
    if (nextKey !== lastShopKey.value) {
      cart.value = {}
      cartOpen.value = false
      reviewOpen.value = false
      closeSpec()
      // 店主反馈（2026-11-10）：单店经营不展示「已切换门店」提示，静默清空即可。
      lastShopKey.value = nextKey
    }
  },
)

onBeforeUnmount(() => {
  cart.value = {}
})
</script>

<style scoped>
.river-menu {
  --river-menu-ink: var(--ink,#19090d);
  --river-menu-panel: var(--panel,#291018);
  --river-menu-gold: var(--gold,#f1d99a);
  --river-menu-muted: var(--muted,#c3a794);
  --river-menu-line: var(--line,#69412f);
  --river-menu-accent: var(--copper,#b98550);
  width: 100%;
  max-width: 480px;
  min-width: 0;
  margin: 0 auto;
  padding: 8px 10px calc(18px + env(safe-area-inset-bottom));
  box-sizing: border-box;
  color: var(--river-menu-gold);
  background: var(--river-menu-ink);
  font-family: system-ui, -apple-system, BlinkMacSystemFont, 'PingFang SC', sans-serif;
  overflow-wrap: anywhere;
}

/* #ifndef MP-WEIXIN */
.river-menu * {
  box-sizing: border-box;
}
/* #endif */

/* #ifdef MP-WEIXIN */
.river-menu .river-box {
  box-sizing: border-box;
}
/* #endif */

.river-menu .river-button {
  border: 0;
  margin: 0;
  padding: 0;
  color: inherit;
  background: transparent;
  font: inherit;
  line-height: 1.4;
  text-align: left;
  cursor: pointer;
}

.river-menu .river-button::after {
  border: 0;
}

.river-menu .river-button:focus-visible {
  outline: 2px solid var(--highlight,#d8883e);
  outline-offset: 3px;
}

.river-menu .river-button--disabled {
  opacity: 0.42;
  cursor: default;
}

.river-menu .river-menu-assets {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(120px, 0.92fr);
  gap: 8px;
  min-width: 0;
  padding: 2px;
  border: 1px solid var(--river-menu-line);
  border-radius:var(--brand-card-radius,10px);
  background: var(--river-menu-panel);
}

.river-menu .river-menu-asset {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
  min-height: 58px;
  padding: 10px 16px;
  border-radius: 8px;
}

.river-menu .river-menu-asset--card {
  flex-direction: column;
  align-items: flex-start;
  justify-content: center;
}

.river-menu .river-menu-asset--warehouse {
  border-left: 1px solid var(--river-menu-line);
}

.river-menu .river-menu-eyebrow {
  display: block;
  color: var(--price,#d2a572);
  font-size: 9px;
  letter-spacing: 1.5px;
  line-height: 1.35;
}

.river-menu .river-menu-asset-value {
  display: block;
  max-width: 100%;
  font-family: Georgia, 'Times New Roman', serif;
  font-size: 18px;
  line-height: 1.2;
  white-space: nowrap;
}

.river-menu .river-menu-asset-note {
  display: block;
  min-width: 0;
  color: var(--river-menu-muted);
  font-size: 10px;
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.river-menu .river-menu-asset-title {
  display: block;
  font-size: 15px;
}

.river-menu .river-menu-warehouse-mark {
  position: relative;
  flex: 0 0 24px;
  width: 24px;
  height: 24px;
  border: 1px solid var(--river-menu-accent);
  border-radius: 4px;
}

.river-menu .river-menu-warehouse-mark::before,
.river-menu .river-menu-warehouse-mark::after {
  position: absolute;
  left: 5px;
  right: 5px;
  height: 1px;
  background: var(--river-menu-accent);
  content: '';
}

.river-menu .river-menu-warehouse-mark::before {
  top: 7px;
}

.river-menu .river-menu-warehouse-mark::after {
  bottom: 7px;
}

.river-menu .river-menu-warehouse-copy {
  min-width: 0;
  flex: 1;
}

.river-menu .river-menu-preview-banner {
  min-height: 42px;
  margin-top: 8px;
  padding: 10px 12px;
  border: 1px solid var(--highlight,#d8883e);
  border-radius: 10px;
  color: var(--river-menu-ink);
  background: var(--river-menu-gold);
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 1px;
  text-align: center;
}

.river-menu .river-menu-status,
.river-menu .river-menu-notice {
  display: flex;
  align-items: center;
  min-height: 38px;
  margin-top: 8px;
  padding: 8px 10px;
  border-left: 2px solid var(--river-menu-accent);
  border-radius: 8px;
  color: var(--river-menu-muted);
  background: var(--selected,#391620);
  font-size: 11px;
  line-height: 1.5;
}

.river-menu .river-menu-notice {
  color: var(--river-menu-gold);
}

.river-menu .river-menu-body {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  min-width: 0;
  margin-top: 20px;
}

.river-menu .river-menu-category-rail {
  position: sticky;
  top: 8px;
  flex: 0 0 68px;
  width: 68px;
  max-height: calc(100vh - 112px);
  overflow-y: auto;
}

.river-menu .river-menu-category {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 68px;
  min-height: 48px;
  margin-bottom: 6px;
  padding: 6px 4px;
  border: 1px solid rgba(185, 133, 80, .28);
  border-radius:var(--brand-category-radius,10px);
  color: var(--river-menu-muted);
  background: rgba(36, 17, 22, .88);
  box-shadow: 0 3px 10px rgba(11, 3, 6, .3), inset 0 1px 0 rgba(241, 217, 154, .05);
  font-size: 11px;
  text-align: center;
}

.river-menu .river-menu-category--active {
  border-color: rgba(185, 133, 80, .6);
  color: var(--river-menu-gold);
  background: linear-gradient(160deg, #4b101e 0%, #38131f 100%);
  box-shadow: 0 4px 14px rgba(11, 3, 6, .42), inset 0 1px 0 rgba(241, 217, 154, .1);
}

.river-menu .river-menu-category-name {
  display: block;
  max-width: 100%;
  line-height: 1.35;
}

.river-menu .river-menu-category-count {
  position: absolute;
  top: -4px;
  right: -2px;
  min-width: 16px;
  padding: 1px 4px;
  border-radius: 10px;
  color: var(--river-menu-ink);
  background: var(--river-menu-accent);
  font-size: 9px;
  line-height: 1.3;
  text-align: center;
}

.river-menu .river-menu-products {
  flex: 1;
  min-width: 0;
}

.river-menu .river-menu-product {
  display: grid;
  grid-template-columns: 70px minmax(0, 1fr);
  gap: 10px;
  min-width: 0;
  margin-bottom: 10px;
  padding: 12px;
  border: 1px solid rgba(185, 133, 80, .34);
  border-radius:var(--brand-product-radius,12px);
  background: linear-gradient(165deg, #33202a 0%, #2a1720 55%, #251318 100%);
  box-shadow: 0 6px 16px rgba(11, 3, 6, .42), inset 0 1px 0 rgba(241, 217, 154, .07);
}

.river-menu .river-menu-product-image {
  display: block;
  flex: 0 0 70px;
  width: 70px;
  height: 70px;
  border-radius: 10px;
  background: var(--raised,#351820);
  object-fit: cover;
}

.river-menu .river-menu-product-image--placeholder {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--line,#4e2f2a);
}

.river-menu .river-menu-placeholder-ring {
  width: 28px;
  height: 28px;
  border: 1px solid var(--river-menu-accent);
  border-radius: 50%;
  box-shadow: inset 0 0 0 6px var(--raised,#351820);
}

.river-menu .river-menu-product-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
  gap: 5px;
}

.river-menu .river-menu-product-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  min-width: 0;
}

.river-menu .river-menu-product-name {
  flex: 1 1 96px;
  min-width: 0;
  color: var(--river-menu-gold);
  font-size: 15px;
  line-height: 1.35;
}

.river-menu .river-menu-product-price {
  flex: 0 0 auto;
  color: var(--river-menu-gold);
  font-family: system-ui, -apple-system, 'PingFang SC', sans-serif;
  font-size: 16px;
  font-weight: 500;
  font-variant-numeric: lining-nums tabular-nums;
  white-space: nowrap;
}

.river-menu .river-menu-product-info {
  min-height: 16px;
  color: var(--river-menu-muted);
  font-size: 11px;
  line-height: 1.45;
}

.river-menu .river-menu-product-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  column-gap: 0;
  row-gap: 6px;
  min-width: 0;
  margin-top: auto;
}

.river-menu .river-menu-product-action-copy {
  flex: 1 1 72px;
  min-width: 0;
}

.river-menu .river-menu-product-hint {
  display: block;
  color: var(--river-menu-muted);
  font-size: 10px;
  line-height: 1.35;
}

.river-menu .river-menu-spec-button,
.river-menu .river-menu-quantity-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  min-height: 44px;
  border: 1px solid var(--river-menu-line) !important;
  border-radius: 10px;
  color: var(--river-menu-gold);
  background: var(--raised,#351820) !important;
  font-size: 13px;
  text-align: center !important;
}

.river-menu .river-menu-quantity {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  flex: 0 0 auto;
}

.river-menu .river-menu-quantity-value {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 24px;
  min-height: 44px;
  font-size: 14px;
  text-align: center;
}

.river-menu .river-menu-quantity-button {
  flex: 0 0 44px;
  padding: 0;
  font-size: 19px;
}

.river-menu .river-menu-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 220px;
  padding: 34px 14px;
  color: var(--river-menu-gold);
  text-align: center;
}

.river-menu .river-menu-empty--category {
  min-height: 150px;
  padding: 24px 8px;
}

.river-menu .river-menu-empty-mark {
  position: relative;
  width: 44px;
  height: 44px;
  margin-bottom: 16px;
  border: 1px solid var(--river-menu-accent);
  border-radius: 50%;
}

.river-menu .river-menu-empty-line {
  position: absolute;
  top: 21px;
  left: 10px;
  width: 22px;
  height: 1px;
  background: var(--river-menu-accent);
  transform: rotate(-34deg);
}

.river-menu .river-menu-empty-title {
  display: block;
  font-size: 16px;
}

.river-menu .river-menu-empty-copy {
  display: block;
  margin-top: 9px;
  color: var(--river-menu-muted);
  font-size: 11px;
  line-height: 1.8;
}

.river-menu .river-menu-refresh-button {
  min-height: 44px;
  margin-top: 16px;
  padding: 8px 18px !important;
  border: 1px solid var(--river-menu-line) !important;
  border-radius: 10px;
  color: var(--river-menu-gold);
  background: var(--river-menu-panel) !important;
  font-size: 12px !important;
}

.river-menu .river-menu-cart-bar {
  position: sticky;
  bottom: var(--river-menu-cart-bottom, 0px);
  /* #ifdef MP-WEIXIN */
  bottom: calc(88px + env(safe-area-inset-bottom));
  /* #endif */
  z-index: 5;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 8px;
  min-width: 0;
  margin-top: 8px;
  padding: 8px;
  border: 1px solid rgba(185, 133, 80, .38);
  border-radius: var(--brand-card-radius,12px);
  background: rgba(24, 13, 18, .88);
  backdrop-filter: blur(22px) saturate(150%);
  -webkit-backdrop-filter: blur(22px) saturate(150%);
  box-shadow: 0 -14px 34px rgba(11, 3, 6, .62), 0 4px 18px rgba(11, 3, 6, .5), inset 0 1px 0 rgba(241, 217, 154, .1);
}

.river-menu .river-menu-cart-bar--empty {
  grid-template-columns: minmax(0, 1fr) auto auto;
}

.river-menu .river-menu-cart-summary {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  min-height: 48px;
}

.river-menu .river-menu-cart-mark {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border: 1px solid rgba(216, 136, 62, .55);
  border-radius: 10px;
  color: var(--river-menu-gold);
  background: linear-gradient(160deg, #4b101e 0%, #38131f 100%);
  box-shadow: inset 0 1px 0 rgba(241, 217, 154, .12);
  font-family: Georgia, 'Times New Roman', serif;
  font-size: 14px;
}

.river-menu .river-menu-cart-copy {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.river-menu .river-menu-cart-title {
  display: block;
  font-size: 13px;
}

.river-menu .river-menu-cart-count,
.river-menu .river-menu-cart-total-note {
  display: block;
  color: var(--river-menu-muted);
  font-size: 10px;
  line-height: 1.45;
}

.river-menu .river-menu-cart-total {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  min-width: 0;
  text-align: right;
}

.river-menu .river-menu-cart-total-value {
  display: block;
  max-width: 136px;
  color: var(--river-menu-gold);
  font-size: 13px;
  line-height: 1.35;
  white-space: nowrap;
}

.river-menu .river-menu-checkout-button,
.river-menu .river-menu-review-button {
  display: flex;
  align-items: center;
  justify-content: center;
  min-width: 88px;
  min-height: 44px;
  padding: 0 14px !important;
  border-radius: var(--brand-button-radius,10px);
  color: var(--river-menu-gold);
  background: linear-gradient(160deg, var(--highlight,#d8883e) 0%, #b8542f 100%) !important;
  font-size: 13px !important;
  text-align: center !important;
}

.river-menu .river-menu-overlay {
  position: fixed;
  inset: 0;
  /* 高于毛玻璃 Dock：清单升起时像淘宝一样覆盖 Dock（含底部安全区） */
  z-index: 3000;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 10px;
  padding-bottom: calc(10px + env(safe-area-inset-bottom));
  background: rgba(0, 0, 0, 0.64);
}

.river-menu .river-menu-sheet {
  width: 100%;
  max-width: 480px;
  max-height: 84vh;
  padding: 16px 14px calc(14px + env(safe-area-inset-bottom));
  overflow-y: auto;
  border: 1px solid var(--river-menu-line);
  border-radius: 16px;
  background: var(--river-menu-panel);
  box-shadow: 0 14px 44px rgba(0, 0, 0, 0.36);
}

.river-menu .river-menu-sheet-header,
.river-menu .river-menu-sheet-footer,
.river-menu .river-menu-review-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
}

.river-menu .river-menu-sheet-header {
  padding-bottom: 12px;
  border-bottom: 1px solid var(--river-menu-line);
}

.river-menu .river-menu-sheet-title {
  display: block;
  font-size: 19px;
}

.river-menu .river-menu-sheet-subtitle {
  display: block;
  margin-top: 3px;
  color: var(--river-menu-muted);
  font-size: 10px;
}

.river-menu .river-menu-close-button {
  flex: 0 0 44px;
  width: 44px;
  min-height: 44px;
  color: var(--river-menu-gold) !important;
  font-size: 24px !important;
  text-align: center !important;
}

.river-menu .river-menu-sheet-lines,
.river-menu .river-menu-review-list {
  padding: 4px 0;
}

.river-menu .river-menu-cart-line,
.river-menu .river-menu-review-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
  padding: 13px 0;
  border-bottom: 1px solid var(--river-menu-line);
}

.river-menu .river-menu-cart-line-copy,
.river-menu .river-menu-review-line-copy {
  display: flex;
  flex-direction: column;
  min-width: 0;
  gap: 3px;
}

.river-menu .river-menu-cart-line-name {
  display: block;
  min-width: 0;
  font-size: 13px;
}

.river-menu .river-menu-cart-line-price {
  display: block;
  color: var(--river-menu-muted);
  font-size: 10px;
}

.river-menu .river-menu-cart-line-actions {
  display: flex;
  align-items: center;
  flex: 0 0 auto;
  gap: 3px;
}

.river-menu .river-menu-remove-button,
.river-menu .river-menu-clear-button,
.river-menu .river-menu-review-back {
  min-height: 44px;
  padding: 6px 8px !important;
  color: var(--river-menu-muted) !important;
  font-size: 11px !important;
  white-space: nowrap;
}

.river-menu .river-menu-sheet-empty {
  padding: 36px 0;
  color: var(--river-menu-muted);
  font-size: 12px;
  text-align: center;
}

.river-menu .river-menu-sheet-footer {
  padding-top: 12px;
}

.river-menu .river-menu-sheet-total {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  font-size: 13px;
}

.river-menu .river-menu-review-sheet {
  max-height: 88vh;
}

.river-menu .river-menu-review-price {
  flex: 0 0 auto;
  color: var(--river-menu-gold);
  font-family: Georgia, 'Times New Roman', serif;
  font-size: 13px;
  white-space: nowrap;
}

.river-menu .river-menu-review-notice {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 14px;
  padding: 12px;
  border-left: 2px solid var(--river-menu-accent);
  border-radius: 8px;
  color: var(--river-menu-gold);
  background: var(--selected,#391620);
  font-size: 11px;
  line-height: 1.5;
}

.river-menu .river-menu-review-secondary {
  color: var(--river-menu-muted);
}

.river-menu .river-menu-review-actions {
  justify-content: flex-end;
  margin-top: 14px;
}

.river-menu .river-menu-pay-button {
  min-height: 44px;
  padding: 8px 14px !important;
  border-radius: var(--brand-button-radius,10px);
  color: var(--river-menu-gold);
  background: var(--accent,#8f3225) !important;
  font-size: 12px !important;
  text-align: center !important;
}

@media (max-width: 359px) {
  .river-menu {
    padding-right: 8px;
    padding-left: 8px;
  }

  .river-menu .river-menu-assets {
    grid-template-columns: minmax(0, 1fr) minmax(112px, 0.92fr);
  }

  .river-menu .river-menu-product {
    grid-template-columns: 44px minmax(0, 1fr);
    padding: 8px;
    gap: 8px;
  }

  .river-menu .river-menu-product-image {
    grid-row: 1 / span 2;
    width: 44px;
    height: 54px;
  }

  .river-menu .river-menu-product-main {
    display: contents;
  }

  .river-menu .river-menu-product-heading,
  .river-menu .river-menu-product-info {
    grid-column: 2;
  }

  .river-menu .river-menu-product-actions {
    grid-column: 1 / -1;
  }

  .river-menu .river-menu-cart-bar {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .river-menu .river-menu-cart-total {
    grid-column: 1;
    grid-row: 2;
    align-items: flex-start;
    text-align: left;
  }

  .river-menu .river-menu-checkout-button {
    grid-column: 2;
    grid-row: 1 / span 2;
  }
}

/* #ifndef MP-WEIXIN */
@media (prefers-reduced-motion: reduce) {
  .river-menu * {
    scroll-behavior: auto;
  }
}
/* #endif */

/* #ifdef MP-WEIXIN */
@media (prefers-reduced-motion: reduce) {
  .river-menu .river-menu-category-rail,
  .river-menu .river-menu-sheet {
    scroll-behavior: auto;
  }
}
/* #endif */
</style>
<style scoped>
/* appended: multi-spec picker styles */
.river-menu .river-menu-spec-groups {
  padding: 6px 0 2px;
}

.river-menu .river-menu-spec-group {
  margin-bottom: 12px;
}

.river-menu .river-menu-spec-name {
  display: block;
  margin-bottom: 8px;
  color: var(--river-menu-muted);
  font-size: 12px;
}

.river-menu .river-menu-spec-values {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.river-menu .river-menu-spec-value {
  /* 触控目标 ≥44px */
  min-height: 44px;
  padding: 8px 16px !important;
  border: 1px solid var(--river-menu-line) !important;
  border-radius: 10px;
  color: var(--river-menu-gold);
  background: var(--raised,#351820) !important;
  font-size: 13px;
}

.river-menu .river-menu-spec-value--active {
  border-color: var(--river-menu-accent) !important;
  color: var(--river-menu-ink);
  background: var(--river-menu-accent) !important;
  font-weight: 600;
}

/* #027-B2：菜单页去整屏渐变/斜纹，改纯色 + 仅顶部一层极弱暖光晕 */
.river-menu--flat {
  background:
    radial-gradient(85% 18% at 50% 0%, rgba(216, 136, 62, 0.14) 0%, rgba(216, 136, 62, 0) 70%),
    #19090d;
}
</style>
