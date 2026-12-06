<template>
	<view class="brand-page order-list-shell" :style="brandStyle(riverTheme)">
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  left-arrow
		  bg-color="var(--ink)"
		  left-icon-color="var(--gold)"
		  :title-style="{ color: 'var(--gold)' }"
		  @leftClick="$onClickLeft"
		/>
		<view class="container order-page">
		<view class="order-page__tabs">
			<uv-tabs :list="tabList" :current="current" @change="change" keyName="name" :scrollable="false" line-color="var(--highlight)" :active-style="{ color: 'var(--gold)' }" :inactive-style="{ color: 'var(--muted)' }"></uv-tabs>
		</view>
		<view class="order-page__list d-flex flex-column w-100">
			<view class="order-item" v-for="item in orders" :key="item.orderId">
				<list-cell :hover="false" bgcolor="var(--panel)" color="var(--gold)">
					<view class="w-100 d-flex align-items-center">
						<view class="flex-fill d-flex flex-column order-item__identity">
							<view class="font-size-lg text-color-base order-item__shop">
								{{ item.shop.name }}
							</view>
							<view class="font-size-sm text-color-assist">{{ customerOrderTypeLabel(item.orderType) }}</view>
							<view class="font-size-sm text-color-assist">订单编号：{{ item.orderId }}</view>
						</view>
						<view class="font-size-lg text-color-primary order-item__status">
							{{ customerOrderStatusLabel(item) }}
						</view>
					</view>
				</list-cell>
				<list-cell :hover="false" last bgcolor="var(--panel)" color="var(--gold)">
					<view class="w-100 d-flex flex-column">
						<view class="w-100 text-truncate font-size-lg text-color-base order-item__goods">
							<view class="flex order-item__goods-row mb-2" v-for="(good, gIndex) in item.cartInfo" :key="good.id || `${good.title}-${gIndex}`">
								<image :src="good.image" mode="aspectFill" class="order-item__thumb" lazy-load></image>
								<view class="flex flex-column">
									<view class="font-size-medium mt-1 text-color-base">{{ good.title }}</view>
									<view class="font-size-sm mt-1">{{ good.spec }}</view>
									<view class="font-size-sm mt-2">×{{ good.number }}  ¥{{ good.price }}</view>
								</view>
							</view>
						</view>
						<view class="d-flex justify-content-between align-items-center order-item__meta">
							<view class="font-size-sm text-color-assist">
								{{formatDateTime(item.createTime) }}
							</view>
							<view class="d-flex font-size-sm text-color-base align-items-center">
								<view class="order-item__summary">共{{ goodsNum(item.cartInfo) }}件商品，实付</view>
								<view class="font-size-lg">{{ orderPaymentLabel(item) }}</view>
							</view>
						</view>
						<view class="d-flex align-items-center justify-content-end order-item__actions">
							<button
								v-if="canReceiveOrder(item)"
								class="order-item__btn"
								plain
								size="mini"
								@tap.stop="receive(item)"
				>确认收货</button>
							<button class="order-item__btn" plain size="mini" @tap="detail(item.orderId)">订单详情</button>
						</view>
					</view>
				</list-cell>
			</view>
		</view>
		<uv-empty v-if="orders.length == 0" mode="order" text-color="var(--muted)" icon-color="var(--caption)"></uv-empty>
		</view>
	</view>
</template>


<script setup>
import {
  ref,
  computed
} from 'vue'
import { useTabBarSync } from '@/composables/useTabBarSync.js'

useTabBarSync(2)
import { useMainStore } from '@/store/store'
import { storeToRefs } from 'pinia'
import { onLoad,onPullDownRefresh,onReachBottom} from '@dcloudio/uni-app'
import { formatDateTime,kmUnit } from '@/utils/util'
import {
  orderGetOrders,
  orderReceive
} from '@/api/order'
import { canReceiveOrder, orderPaymentLabel } from '@/utils/order-status'
import { customerOrderStatusLabel, customerOrderTypeLabel } from '@/utils/customer-order-display'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
const main = useMainStore()
const { isLogin } = storeToRefs(main)
const title = ref('我的订单')

const page = ref(1)
const pageSize = ref(10)
const orders = ref([])
const tabList = ref([{
			type: -1,
			name: '全部',
		}, {
			type: 0,
			name: '待支付',
		}, {
			type: 1,
			name: '进行中'
		}, {
			type: 4,
			name: '已完成'
		}, {
			type: -3,
			name: '退款单'
		}]
)
const current = ref(0)
const type = ref(-1)

const goodsNum = computed(() => { //计算单个饮品添加到购物车的数量
	return (goods) => {
		let num = 0;
		goods.forEach(good => num += parseInt(good.number))
		return num;
	}
})
onLoad(() => {
	// 会话以 storage 为准，但响应式 token 只在 init()/SET_TOKEN 等入口同步。
	// 冷启动后 storage 可能晚于 onLaunch 才写入（如外部预置令牌），守卫前先
	// 从 storage 重新同步一次；init 只会恢复 storage 中真实存在的令牌，
	// 不会绕过登录守卫。
	main.init()
	if(!isLogin.value) {
		uni.navigateTo({url: '/pages-user/login/login'})
	}
	getOrders(false)
})
onPullDownRefresh(() => {
	 getOrders(false)
})
onReachBottom(() => {
	getOrders(false)
})

// tab栏切换
const change = (e) => {
	//console.log('e;',e.type)
	//console.log('e.index;',e.index)
	type.value = e.type
	getOrders(true)
}

const getOrders = async(isRefresh = false) => {
	uni.showLoading({
		title: '加载中'
	})
	if(isRefresh) {
		orders.value = []
		page.value = 1
	}
	let ordersData = await orderGetOrders({page:page.value, limit:pageSize.value,type:type.value});

	if(ordersData) {
		orders.value = orders.value.concat(ordersData)
		page.value += 1
	}
	uni.stopPullDownRefresh();
	uni.hideLoading()
}
const detail = (id) => {
	uni.navigateTo({
		url: '/pages-order/orders/detail?id=' + id
	})
}
// 确认收到货
const receive  = async(order) => {
	let data = await orderReceive({uni:order.orderId});
	if (data) {
		await getOrders(true)
	}
}
	

</script>

<style lang="scss" scoped>
// 订单页局部 token（与 uni.scss 全局变量配合）
$order-list-padding-x: $spacing-row-base;
$order-list-padding-bottom: 0;
$order-item-gap: $spacing-row-lg;
$order-section-gap: $spacing-row-base;
$order-btn-gap: $spacing-row-base;
$order-summary-gap: $spacing-row-base;
$order-thumb-size: 160rpx;
$order-thumb-radius: 8rpx;

.order-page {
	--order-thumb-size: #{$order-thumb-size};

	&__list {
		padding: $order-list-padding-x;
		padding-bottom: $order-list-padding-bottom;
	}

	&__tabs {
		background-color: var(--panel);
	}
}

.order-list-shell {
	min-height: 100vh;
	background-color: var(--ink);
	color: var(--gold);
}

.order-item {
	&__identity { flex: 1; min-width: 0; overflow-wrap: anywhere; }
	&__status { flex-shrink: 0; white-space: nowrap; margin-left: 16rpx; }
	margin-bottom: $order-item-gap;

	&__shop {
		margin-bottom: $order-section-gap;
	}

	&__goods {
		margin-bottom: $order-section-gap;
	}

	&__thumb {
		flex-shrink: 0;
		width: var(--order-thumb-size);
		height: var(--order-thumb-size);
		margin-right: $spacing-row-lg;
		border-radius: $order-thumb-radius;
	}

	&__meta {
		margin-bottom: $order-item-gap;
	}

	&__summary {
		margin-right: $order-summary-gap;
	}

	&__btn + &__btn {
		margin-left: $order-btn-gap;
	}

	&__btn {
		color: var(--gold);
		background-color: transparent;
		border: 1rpx solid var(--line);
		border-radius: var(--brand-button-radius);

		&::after {
			border: 0;
		}
	}
}
</style>
