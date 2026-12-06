<template>
	<view class="brand-page refund-shell" :style="brandStyle(riverTheme)">
		<uv-navbar
		  :fixed="false"
		  :title="title"
		  left-arrow
		  bg-color="var(--ink)"
		  left-icon-color="var(--gold)"
		  :title-style="{ color: 'var(--gold)' }"
		  @leftClick="$onClickLeft"
		/>
		<view class="refund-page">
			<view v-if="contextLoading || contextError" class="refund-page__state" role="status">
				<text>{{ contextLoading ? '正在核对订单信息…' : contextError }}</text>
				<button v-if="!contextLoading" class="refund-page__retry" @tap="loadRefundContext(routeOptions)">重新核对</button>
			</view>
		<uv-list :custom-style="{ backgroundColor: 'var(--panel)' }">
			<uv-list-item :custom-style="{ backgroundColor: 'var(--panel)' }">
				<template #body><view class="refund-page__label">订单金额</view></template>
				<template #footer><text class="refund-page__value">{{ '¥'+totalPrice }}</text></template>
			</uv-list-item>
			<uv-list-item :custom-style="{ backgroundColor: 'var(--panel)' }">
				<template #body><view class="refund-page__label">退款金额</view></template>
				<template #footer><text class="refund-page__value">{{ '¥'+payPrice }}</text></template>
			</uv-list-item>
			<uv-list-item :custom-style="{ backgroundColor: 'var(--panel)' }">
				<template #body><view class="refund-page__label">退款类型</view></template>
				<template #footer><text class="refund-page__value">整个订单</text></template>
			</uv-list-item>
			<uv-list-item :custom-style="{ backgroundColor: 'var(--panel)' }">
				<template #body><view class="refund-page__label">退款原因</view></template>
				<template #footer><text class="refund-page__value">协商一致</text></template>
			</uv-list-item>
			<uv-list-item :custom-style="{ backgroundColor: 'var(--panel)' }">
				<template #body><view class="refund-page__label">退款留言</view></template>
				<template #footer><uv-input class="refund-page__input" placeholder="请输入内容" placeholder-style="color: var(--muted)" color="var(--gold)" border="none" v-model="refundReasonWapExplain"></uv-input></template>
			</uv-list-item>
		</uv-list>
		<view class="refund-page__submit">
			<uv-button shape="circle" type="warning" color="var(--highlight)" :custom-style="{ backgroundColor: 'transparent' }" :plain="true" size="small" text="申请退款" :disabled="!canSubmitRefund || refundSubmitting" :loading="refundSubmitting" @click="refund"></uv-button>
		</view>
		<uv-toast ref="toast"></uv-toast>
		</view>
	</view>
</template>

<script setup>
import {
  computed,
  ref,
} from 'vue'
import { onLoad} from '@dcloudio/uni-app'
import { riverTheme, brandStyle } from '@/config/brand-theme.js'
import { useBrandNavigation } from '@/composables/useBrandNavigation.js'
useBrandNavigation()
import { orderDetail, orderRefund } from '@/api/order'
const title = ref('申请退款')
const orderId = ref('')
const payPrice = ref('—')
const totalPrice = ref('—')
const refundReasonWapExplain = ref('')
const toast = ref()
const routeOptions = ref({})
const contextLoading = ref(false)
const contextError = ref('')
const verifiedOrder = ref(null)
const refundSubmitting = ref(false)
const canSubmitRefund = computed(() => Boolean(verifiedOrder.value && orderId.value
	&& payPrice.value !== '—' && totalPrice.value !== '—' && !contextLoading.value))

function amountText(value) {
	if (value === null || value === undefined || String(value).trim() === '') return '—'
	const amount = Number(value)
	return Number.isFinite(amount) && amount >= 0 ? amount.toFixed(2) : '—'
}

async function loadRefundContext(options = {}) {
	const requestedId = options && options.orderId !== null && options.orderId !== undefined
		? String(options.orderId).trim() : ''
	verifiedOrder.value = null
	orderId.value = ''
	payPrice.value = '—'
	totalPrice.value = '—'
	contextError.value = ''
	if (!requestedId) {
		contextError.value = '订单信息缺失，请从订单详情重新打开'
		return false
	}
	contextLoading.value = true
	try {
		const order = await orderDetail(requestedId)
		const serverOrderId = order && order.orderId !== null && order.orderId !== undefined
			? String(order.orderId).trim() : requestedId
		const paid = Number(order && order.paid)
		if (!order || typeof order !== 'object' || serverOrderId !== requestedId
			|| !Number.isFinite(paid) || paid <= 0
			|| Number(order.refundStatus) !== 0 || String(order.payAsset || '').toUpperCase() === 'DRINK_CARD') {
			contextError.value = '该订单当前不能申请退款，请返回订单详情刷新状态'
			return false
		}
		const verifiedPayPrice = amountText(order.payPrice)
		const verifiedTotalPrice = amountText(order.totalPrice)
		if (verifiedPayPrice === '—' || verifiedTotalPrice === '—') {
			contextError.value = '订单金额暂不可用，请稍后重新核对'
			return false
		}
		orderId.value = serverOrderId
		payPrice.value = verifiedPayPrice
		totalPrice.value = verifiedTotalPrice
		verifiedOrder.value = order
		return true
	} catch (_error) {
		contextError.value = '订单信息核对失败，请稍后重试'
		return false
	} finally {
		contextLoading.value = false
	}
}

onLoad((option) => {
	routeOptions.value = option && typeof option === 'object' ? { ...option } : {}
	return loadRefundContext(routeOptions.value)
})

const refund  = async() => {
	if (!canSubmitRefund.value || refundSubmitting.value) {
		uni.showToast({ title: contextError.value || '订单信息尚未核对，请稍后重试', icon: 'none' })
		return false
	}
	refundSubmitting.value = true
	try {
		const data = await orderRefund({ refundReasonWapExplain: refundReasonWapExplain.value, uni: orderId.value, text: '协商一致' })
		if (data) {
			uni.showToast({ title: '提交成功', icon: 'success' })
			return true
		}
		return false
	} finally {
		refundSubmitting.value = false
	}
}

</script>

<style lang="scss" scoped>
$refund-padding: $spacing-row-base;
$refund-submit-gap: $spacing-row-base;

.refund-page {
	padding: $refund-padding;
	color: var(--gold);

	&__submit {
		margin-top: $refund-submit-gap;
	}

	&__state {
		padding: 24rpx;
		color: var(--muted);
		background: var(--panel);
		border-radius: 12rpx;
	}

	&__retry {
		margin-top: 18rpx;
		color: var(--gold);
		background: transparent;
		font-size: 26rpx;
	}

	&__label {
		flex: 1;
		color: var(--muted);
	}

	&__value {
		max-width: 55vw;
		color: var(--gold);
		text-align: right;
		overflow-wrap: anywhere;
	}

	&__input {
		min-width: 0;
		color: var(--gold);
	}
}

.refund-shell {
	min-height: 100vh;
	background-color: var(--ink);
	color: var(--gold);
}
</style>
