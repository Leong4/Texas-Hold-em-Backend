<template>
  <view class="river-app river-box" :style="themeStyle" :class="{ 'river-app--tables': page === 'tables', 'river-app--home': page === 'home', 'river-app--member': page === 'member', 'river-app--single': singleScreen, 'river-app--enter-alt': enterAlternate }">
    <view class="river-header river-box" :class="{ 'river-header--menu': page === 'menu' }" :style="headerPadStyle">
      <!-- #ifdef MP-WEIXIN -->
      <view v-if="singleScreen" class="table-native-inset" :style="{height: `${statusBarHeight}px`}" />
      <!-- #endif -->
      <button v-if="!['home','member'].includes(page)" class="icon-button river-header-back river-box river-button" aria-label="返回发现" @click="go('home')"><uv-icon name="arrow-leftward" :color="brand.colors.gold" size="18" /></button>
      <button v-if="page === 'home'" class="icon-button river-box river-button" aria-label="刷新首页" :disabled="loading" @click="$emit('refresh')">↻</button>
      <image class="river-logo river-box" :src="brand.assets.logo" mode="aspectFit" :alt="brand.name" />
    </view>
    <view v-if="page === 'home'" class="river-hero river-box">
      <image class="hero-art river-box" :src="heroArt" mode="aspectFill" :alt="brand.assets.heroAlt" />
      <view class="hero-shade river-box" />
      <view class="hero-copy river-box"><image class="hero-wordmark river-box" src="/static/brand/wordmark-gold.png" mode="aspectFit" alt="上水RIVER" /><text class="hero-title river-box">{{ brand.copy.heroTitle }}</text><text class="hero-subtitle river-box">{{ brand.copy.heroSubtitle }}</text></view>
      <button class="hero-link river-box river-button" @click="go('menu')">翻开菜单 <text class="river-box">↗</text></button>
    </view>
    <view class="river-content river-box">
      <view v-if="page === 'home' && (data.authRequired || error?.kind === 'auth')" class="notice river-box" role="alert"><text class="river-box">登录已失效，请重新登录</text><button class="text-button river-box river-button" @click="go('login')">去登录 →</button></view>
      <view v-if="!['home', 'tables', 'menu', 'ranks'].includes(page)" class="page-heading river-box"><text class="page-title river-box">{{ titles[page] }}</text><text class="muted river-box">{{ selectedShop?.name || '请选择门店' }}</text></view>
      <view v-if="loading" class="notice river-box" role="status">正在更新…</view>
      <view v-else-if="page !== 'home' && error && error.kind !== 'auth'" class="notice river-box" role="alert"><text class="river-box">{{ displayError }}</text><button class="text-button river-box river-button" @click="$emit('refresh')">重新加载 ↻</button></view>
      <template v-if="page === 'home'">
        <view class="home-stats river-box">
          <button class="stat-cell river-box river-button" @click="go(loggedIn ? 'member' : 'login')"><text class="stat-value river-box">{{ loggedIn ? formatTenths(data.wallet?.drinkCardTenths) : '—' }}</text><text class="stat-label river-box">水卡</text></button>
          <view class="stat-divider river-box"></view>
          <button class="stat-cell river-box river-button" @click="go(loggedIn ? 'warehouse' : 'login')"><text class="stat-value river-box">{{ loggedIn ? ticketQty : '—' }}</text><text class="stat-label river-box">入场券</text></button>
          <view class="stat-divider river-box"></view>
          <button class="stat-cell river-box river-button" @click="go(loggedIn ? 'member' : 'login')"><text class="stat-value river-box">{{ loggedIn ? formatFen(data.wallet?.balanceFen) : '—' }}</text><text class="stat-label river-box">酒馆余额</text></button>
          <view class="stat-divider river-box"></view>
          <button class="stat-cell river-box river-button" @click="go(loggedIn ? 'ranks' : 'login')"><text class="stat-value river-box">{{ loggedIn && data.rankCenter?.my?.rank ? `第${data.rankCenter.my.rank}名` : '—' }}</text><text class="stat-label river-box">当前排行</text></button>
        </view>
        <view v-if="clockLiveList.length" class="clock-live-block river-box">
          <view class="clock-live-head river-box"><text class="clock-live-title river-box">正在进行</text><text class="clock-live-caption river-box">赛场直击</text></view>
          <scroll-view class="clock-live-scroll river-box" scroll-x enable-flex>
            <button
              v-for="item in clockLiveList" :key="item.sessionId"
              class="clock-card river-box river-button" :class="{ 'clock-card--ended': item.status === 3 }"
              @click="goClockDetail(item)"
            >
              <text class="clock-card-table river-box">{{ item.tableName || item.tableCode || '赛场' }}</text>
              <text class="clock-card-name river-box">{{ item.templateName || item.templateCode }}{{ item.status === 3 ? ' · 刚结束' : item.status === 2 ? ' · 已暂停' : '' }}</text>
              <text class="clock-card-line river-box">第 {{ item.levelIndex + 1 }} 级 / 共 {{ item.levelTotal }} 级 · 已进行 {{ fmtClockElapsed(item.elapsedSec) }}（第 {{ item.minuteNo }} 分钟）</text>
              <text v-if="!item.isBreak && item.smallBlind != null" class="clock-card-blinds river-box">当前 {{ item.smallBlind }}/{{ item.bigBlind }}<template v-if="item.ante"> / 前注 {{ item.ante }}</template></text>
              <text v-else class="clock-card-blinds river-box">休息中</text>
            </button>
          </scroll-view>
        </view>
        <view class="home-features river-box">
          <button class="feature-card river-box river-button" @click="go('menu')">
            <view class="feature-copy river-box"><text class="feature-title river-box">菜单点单</text><text class="feature-note river-box">新饮 · 小食 →</text></view>
            <view class="feature-icon feature-icon--menu river-box" aria-hidden="true"><view class="icon-bar river-box"></view><view class="icon-bar river-box"></view><view class="icon-bar river-box"></view></view>
          </button>
          <button class="feature-card river-box river-button" @click="go('tables')">
            <view class="feature-copy river-box"><text class="feature-title river-box">店内牌桌</text><text class="feature-note river-box">{{ tables.length ? `${tables.length} 张桌 →` : '座位状态 →' }}</text></view>
            <view class="feature-icon feature-icon--tables river-box" aria-hidden="true"><view class="icon-table river-box"></view><view class="icon-table-dot river-box"></view></view>
          </button>
          <button class="feature-card river-box river-button" @click="go('scan')">
            <view class="feature-copy river-box"><text class="feature-title river-box">扫码入座</text><text class="feature-note river-box">桌台 · 牌桌 →</text></view>
            <view class="feature-icon river-box" aria-hidden="true">
              <view class="shortcut-code-icon river-box"><view class="shortcut-code-corner shortcut-code-corner--tl river-box"></view><view class="shortcut-code-corner shortcut-code-corner--tr river-box"></view><view class="shortcut-code-corner shortcut-code-corner--bl river-box"></view><view class="shortcut-code-corner shortcut-code-corner--br river-box"></view><view class="shortcut-code-cross river-box"></view></view>
            </view>
          </button>
          <button class="feature-card river-box river-button" @click="go(loggedIn ? 'ranks' : 'login')">
            <view class="feature-copy river-box"><text class="feature-title river-box">上水排行</text><text class="feature-note river-box">段位 · 赛季积分 →</text></view>
            <view class="feature-icon feature-icon--rank river-box" aria-hidden="true"><view class="rank-bar rank-bar--s river-box"></view><view class="rank-bar rank-bar--m river-box"></view><view class="rank-bar rank-bar--l river-box"></view></view>
          </button>
          <button class="feature-card feature-card--wide river-box river-button" @click="go('notice')">
            <view class="feature-copy river-box"><text class="feature-title river-box">店内活动 · 公告</text><text class="feature-note river-box">主题海报 · 活动预告 →</text></view>
            <view class="feature-poster river-box" aria-hidden="true"><image class="feature-poster-img river-box" src="/static/notice/poster-01.jpg" mode="aspectFill" /></view>
          </button>
        </view>
        <view class="home-ornament river-box" aria-hidden="true"><view class="orn-line orn-line--l river-box"></view><view class="orn-sun river-box"></view><view class="orn-line orn-line--r river-box"></view></view>
        <view class="footer-note river-box">{{ brand.copy.footer }}<text class="river-footer-brand river-box">{{ brand.name }}</text></view>
      </template>
      <template v-if="page === 'menu'">
        <BarSeatBanner />
        <BarMenu :theme="brand" :categories="data.menu || []" :wallet="data.wallet" :logged-in="loggedIn && !data.authRequired" :shop-id="selectedShop?.id" :loading="loading" :checkout-shop="checkoutShop" :menu-notice="data.menuNotice || ''" @navigate="go" @refresh="$emit('refresh')" />
      </template>
      <template v-if="page === 'ranks'">
        <view class="rank-hero river-box">
          <image class="rank-hero-img river-box" src="/static/rank/orange-sea.jpg" mode="aspectFill" alt="" />
          <view class="rank-hero-veil river-box"></view>
          <view class="rank-hero-stack river-box">
            <image class="rank-wordmark river-box" src="/static/brand/wordmark-gold.png" mode="aspectFit" alt="上水RIVER" />
            <view class="sun-disc river-box" aria-hidden="true"></view>
            <text class="rank-hero-shop river-box">上水RIVER酒馆</text>
            <text class="rank-hero-title river-box">总荣誉榜</text>
          </view>
        </view>
        <view class="rank-tabs river-box">
          <button :class="{active: rankPeriod === 'week'}" @click="filter('week','tier')" class="river-box river-button">周榜</button>
          <button :class="{active: rankPeriod === 'month'}" @click="filter('month','tier')" class="river-box river-button">月榜</button>
          <button :class="{active: rankPeriod === 'year'}" @click="filter('year','tier')" class="river-box river-button">年榜</button>
          <button :class="{active: rankPeriod === 'total'}" @click="filter('total','tier')" class="river-box river-button">总榜</button>
        </view>
        <view class="rank-list-shell river-box" :key="`${rankBoard}|${rankPeriod}|${data.rankingsPageKey || ''}`">
          <view v-if="podiumSlots.length" class="top3 river-box">
            <view v-for="slot in podiumSlots" :key="slot.entry.userId" class="t3 river-box" :class="{ champ: slot.rank === 1 }">
              <view class="av-wrap river-box">
                <view class="av river-box">
                  <image class="av-img river-box" :src="displayAvatar(slot.entry.avatar)" mode="aspectFill" alt="" />
                </view>
                <view class="badge river-box">{{ slot.rank }}</view>
              </view>
              <text class="nm river-box">{{ displayNickname(slot.entry.nickname) }}</text>
              <view class="scorebar river-box" :class="`scorebar--${slot.rank}`">{{ slot.entry.value ?? '—' }}</view>
            </view>
          </view>
          <view v-if="!loading && data.rankings?.list?.length === 0" class="empty river-box"><text class="empty-symbol river-box">♧</text><text class="river-box">榜单等待新的足迹</text><text class="muted river-box">有排名后会在这里显示。</text></view>
          <view v-for="entry in restRankList" :id="`rank-row-${entry.userId}`" :key="entry.userId" class="rank-row river-box"><text class="rank-position river-box">{{ entry.rank ?? '—' }}</text><image class="avatar river-box" :src="displayAvatar(entry.avatar)" mode="aspectFill" alt="" /><view class="rank-name river-box"><text class="river-box">{{ displayNickname(entry.nickname) }}</text><text class="small river-box">赛季积分</text></view><text class="rank-value river-box">★ {{ entry.value ?? '—' }}</text></view>
          <view v-if="restRankList.length && !loading && data.rankingsHasMore === false" class="rank-list-end river-box"><text class="river-box">没有更多了</text></view>
        </view>
        <view class="my-rank-bar river-box" @click="scrollToMyRow">
          <text class="my-rank-label river-box">我的排名</text>
          <text class="my-rank-value river-box">{{ loggedIn && data.rankCenter?.my?.rank ? `第${data.rankCenter.my.rank}名 · ★ ${data.rankCenter.my.score ?? 0}` : '暂未上榜 · 去赚积分' }}</text>
        </view>
      </template>
      <BarTables :theme="brand" v-if="page === 'tables'" :single-screen="singleScreen" :battles="data.battles" :loading="loading" :failed="Boolean(error)"
        :shop-id="selectedShop?.id" @refresh="$emit('refresh')" @navigate="go" />
      <template v-if="page === 'member'">
        <view v-if="!loggedIn || data.authRequired" class="empty river-box"><text class="empty-symbol river-box">♧</text><text class="section-title river-box">{{ brand.copy.accountPrompt }}</text><text class="muted river-box">登录后查看水卡与入场券。</text><button class="primary-button river-box river-button" @click="go('login')">登录 / 注册</button></view>
        <template v-else>
          <view class="member-banner river-box">
            <view class="member-avatar-btn river-box" @click="openManualProfile">
              <image class="member-avatar river-box" :src="displayAvatar(memberProfile.avatar)" mode="aspectFill" alt="" />
              <text class="member-avatar-badge river-box">＋</text>
            </view>
            <view class="member-copy river-box">
              <view class="member-name-row river-box" @click="openManualProfile">
                <text class="member-name river-box">{{ memberDisplayName }}</text>
                <view class="member-edit-chip river-box"><uv-icon name="edit-pen" :color="brand.colors.gold" size="10" /><text class="member-edit-text river-box">编辑</text></view>
              </view>
              <text class="member-shop river-box">当前门店 · {{ selectedShop?.name || '上水RIVER酒馆' }}</text>
              <text v-if="!profileComplete" class="member-profile-hint river-box">设置头像与昵称，让每次相聚都有名字</text>
            </view>
            <button class="member-rank river-box river-button" @click="go('ranks')"><text class="member-rank-label river-box">当前排行</text><text class="member-rank-value river-box">{{ data.rankCenter?.my?.rank ? `第${data.rankCenter.my.rank}名` : '—' }}</text></button>
          </view>
          <button class="recharge-banner squircle-off river-box river-button" @click="openRecharge">
            <view class="recharge-copy river-box"><text class="recharge-label river-box">酒馆余额</text><text class="recharge-amount river-box">{{ formatFen(data.wallet?.balanceFen) }}</text></view>
            <text class="recharge-cta river-box">去充值 ›</text>
          </button>
          <view class="section-top river-box"><text class="section-title river-box">我的服务</text></view>
          <view class="service-grid river-box">
            <button v-for="item in memberServices" :key="item.key" class="service-cell river-box river-button" @click="goMemberService(item)">
              <uv-icon :name="item.icon" :color="brand.colors.gold" size="22" />
              <text class="service-label river-box">{{ item.label }}</text>
            </button>
          </view>
          <view class="wallet-panel river-box"><view class="asset-strip river-box">
            <button class="strip-cell river-box river-button" @click="go('member')"><text class="strip-value river-box">{{ formatFen(data.wallet?.balanceFen) }}</text><text class="strip-label river-box">酒馆余额</text></button>
            <view class="stat-divider river-box"></view>
            <button class="strip-cell river-box river-button" @click="go('member')"><text class="strip-value river-box">{{ formatTenths(data.wallet?.drinkCardTenths) }}</text><text class="strip-label river-box">水卡</text></button>
            <view class="stat-divider river-box"></view>
            <button class="strip-cell river-box river-button" @click="go('warehouse')"><text class="strip-value river-box">{{ ticketQty }}</text><text class="strip-label river-box">入场券</text></button>
          </view></view>
          <view class="section-top river-box"><text class="section-title river-box">我的入场券</text></view>
          <button v-if="data.wallet && !data.wallet.tickets?.length" class="ticket-empty river-box river-button" @click="go('notice')">
            <uv-icon name="gift" :color="brand.colors.gold" size="20" />
            <view class="ticket-empty-copy river-box"><text class="ticket-empty-title river-box">暂无入场券</text><text class="ticket-empty-note river-box">店内活动可领</text></view>
            <text class="ticket-empty-cta river-box">去看看 ›</text>
          </button>
          <view v-for="ticket in data.wallet?.tickets || []" :key="ticket.itemId" class="ticket-row river-box"><text class="river-box">{{ ticket.name }}</text><text class="river-box">{{ ticket.qty }} 张</text></view>
          <button class="wide-link compact river-box river-button" @click="go('records')"><text class="river-box">资产流水</text><text class="river-box">↗</text></button>
          <button class="wide-link compact river-box river-button" @click="go('profile')"><text class="river-box">账户资料</text><text class="river-box">›</text></button><button class="wide-link compact river-box river-button" @click="go('logout')"><text class="river-box">退出登录</text><text class="river-box">›</text></button>
          <BarStaffEntry :logged-in="loggedIn && !data.authRequired" :loading="loading" />
        </template>
      </template>
      <template v-if="page === 'warehouse'">
        <view v-if="!loggedIn || data.authRequired" class="empty river-box"><text class="river-box">登录后查看仓库</text><button class="primary-button river-box river-button" @click="go('login')">去登录</button></view>
        <template v-else>
        <view class="warehouse-stock river-box">
          <view class="warehouse-stock-main river-box"><text class="warehouse-stock-label river-box">入场券库存</text><text class="warehouse-stock-value river-box">{{ ticketQty }}<text class="warehouse-stock-unit river-box">张</text></text></view>
          <view class="warehouse-stock-side river-box"><text class="warehouse-stock-side-num river-box">{{ ticketItems?.length || 0 }}</text><text class="warehouse-stock-side-label river-box">券种</text></view>
          <view class="warehouse-stock-side river-box"><text class="warehouse-stock-side-num river-box">{{ couponItems?.length || 0 }}</text><text class="warehouse-stock-side-label river-box">优惠券</text></view>
        </view>
        <view class="warehouse-section river-box">
          <view class="section-top river-box"><text class="section-title river-box">入场券</text></view>
          <view v-if="ticketItems === null" class="quiet-empty river-box">—（未加载）</view>
          <view v-else-if="!ticketItems.length" class="quiet-empty river-box">暂无入场券</view>
          <view v-for="ticket in ticketItems || []" :key="ticket.itemId" class="ticket-row river-box"><text class="river-box">{{ customerLabel(ticket.name || '入场券') }}</text><text class="river-box">{{ ticket.qty ?? '—' }} 张</text></view>
        </view>
        <view class="warehouse-section river-box">
          <view class="section-top river-box"><text class="section-title river-box">普通优惠券</text></view>
          <view v-if="couponItems === null" class="quiet-empty river-box">—（未加载）</view>
          <view v-else-if="!couponItems.length" class="quiet-empty river-box">暂无普通优惠券</view>
          <view v-for="coupon in couponItems || []" :key="coupon.id || coupon.couponId" class="coupon-row river-box"><view class="row-copy river-box"><text class="river-box">{{ customerLabel(coupon.name || coupon.title || coupon.couponName || '普通优惠券') }}</text><text v-if="coupon.value != null" class="small river-box">{{ coupon.least != null ? `满 ¥${coupon.least} ` : '' }}减 ¥{{ coupon.value }}</text><text v-if="coupon.shopName" class="small river-box">适用门店：{{ coupon.shopName }}</text><text v-if="coupon.endTime || coupon.validTime" class="small river-box">有效期至 {{ formatTimestamp(coupon.endTime || coupon.validTime) }}</text></view><text v-if="coupon.number !== undefined && coupon.number !== null" class="river-box">{{ coupon.number }} 张</text></view>
        </view>
        </template>
      </template>
      <template v-if="page === 'records'">
        <view v-if="!loggedIn || data.authRequired" class="empty river-box"><text class="river-box">登录后查看资产流水</text><button class="primary-button river-box river-button" @click="go('login')">去登录</button></view>
        <template v-else><view v-if="data.assetRecords && !data.assetRecords.list?.length" class="empty river-box">暂无资产流水</view><view v-for="record in data.assetRecords?.list || []" :key="record.id" class="record-row river-box"><view class="row-copy river-box"><text class="river-box">{{ recordLabel(record) }}</text><text class="small river-box">{{ customerLabel(record.remark || record.bizType) }} · {{ formatTimestamp(record.createTime) }}</text></view><text :class="{positive:record.delta>0}" class="river-box">{{ record.delta > 0 ? '+' : '' }}{{ flowAmount(record) }}</text></view><view v-if="data.assetRecords" class="pagination river-box"><button :disabled="pageNo<=1 || loading" @click="$emit('page-change',pageNo-1)" class="river-box river-button" :class="{ 'river-button--disabled': pageNo<=1 || loading }">上一页</button><text class="river-box">{{ pageNo }}</text><button :disabled="pageNo*10>=data.assetRecords.total || loading" @click="$emit('page-change',pageNo+1)" class="river-box river-button" :class="{ 'river-button--disabled': pageNo*10>=data.assetRecords.total || loading }">下一页</button></view></template>
      </template>
    </view>
    <view v-if="shopOpen" class="sheet-backdrop river-box" @click.self="closeSheet">
      <view class="river-sheet river-box" role="dialog" aria-modal="true" aria-label="选择门店">
        <view class="section-top river-box"><text class="section-title river-box">选择门店</text><button class="icon-button river-box river-button" aria-label="关闭" @click="closeSheet">×</button></view>
        <template v-if="shopOpen"><button v-for="shop in shops" :key="shop.id" class="shop-option river-box river-button" @click="chooseShop(shop)"><text class="river-box">{{ shop.name }}</text><text class="river-box">{{ String(shop.id) === String(selectedShop?.id) ? '已选择' : '选择' }}</text></button><text v-if="!shops.length" class="muted river-box">暂无可用门店，请稍后刷新。</text></template>

      </view>
    </view>
    <MemberProfilePrompt v-if="page === 'member'" ref="manualProfilePrompt" mode="manual" />
    <view v-if="rechargeOpen" class="recharge-mask" @click="closeRecharge">
      <view class="recharge-sheet" @click.stop>
        <view class="recharge-sheet-head"><text class="recharge-sheet-title">余额充值</text><text class="recharge-sheet-balance">当前 ￥{{ formatFen(data.wallet?.balanceFen) }}</text></view>
        <view class="recharge-presets">
          <button
            v-for="amount in rechargePresets" :key="amount"
            class="recharge-preset" :class="{ active: rechargeAmountFen === amount }"
            @click="rechargeAmountFen = amount"
          >￥{{ amount / 100 }}</button>
        </view>
        <view class="recharge-custom">
          <text class="recharge-custom-label">自定义</text>
          <input class="recharge-custom-input" type="number" v-model="rechargeCustomYuan" placeholder="1–2000" :disabled="rechargeBusy" />
          <text class="recharge-custom-unit">元</text>
        </view>
        <button class="recharge-pay" :disabled="rechargeBusy || !rechargeAmountFen" @click="payRecharge">
          {{ rechargeBusy ? '处理中…' : '微信支付 ￥' + (rechargeAmountFen / 100) }}
        </button>
        <button class="recharge-cancel" @click="closeRecharge">取消</button>
        <text class="recharge-note-safety">支付结果以服务端到账为准</text>
      </view>
    </view>
  </view>
</template>
<script setup>
import { computed, ref, watch, onMounted, onUnmounted } from 'vue'
import { formatFen, formatTenths, formatTimestamp, errorMessage } from '../../utils/bar-format.js'
import { customerTables } from '../../utils/table-seats.js'
import { displayNickname, displayAvatar, isPhoneLike } from '../../utils/identity.js'
import { useMainStore } from '../../store/store'
import { getClockLiveList } from '../../api/bar.js'
import { getRechargePresets, createRecharge, requestRechargePayment, waitForRecharge } from '../../api/recharge.js'
import MemberProfilePrompt from './MemberProfilePrompt.vue'
import BarSeatBanner from './BarSeatBanner.vue'
import BarMenu from './BarMenu.vue'
import BarStaffEntry from './BarStaffEntry.vue'
import BarTables from './BarTables.vue'
import { riverTheme, resolveBrandTheme, brandStyle } from '../../config/brand-theme.js'
const props = defineProps({theme:{type:Object,default:()=>riverTheme},page:{type:String,default:'home'},data:{type:Object,default:()=>({})},shops:{type:Array,default:()=>[]},selectedShop:Object,loading:Boolean,error:Object,loggedIn:Boolean,rankPeriod:{type:String,default:'total'},rankBoard:{type:String,default:'tier'},pageNo:{type:Number,default:1},statusBarHeight:{type:Number,default:0},navPadTop:{type:Number,default:null}})
const brand = computed(() => resolveBrandTheme(props.theme))
const themeStyle = computed(() => brandStyle(brand.value))
const heroArt = computed(() => process.env.UNI_PLATFORM === 'h5' ? (brand.value.assets.heroH5 || brand.value.assets.hero) : brand.value.assets.hero)
const emit = defineEmits(['refresh','select-shop','navigate','rank-filter','page-change'])
const singleScreen = computed(() => ['home', 'tables'].includes(props.page))
// 2026-11-11 店主反馈：头部行顶到右侧胶囊同一高度——非单屏页由 BarPage 传入胶囊顶偏移
// （仅 MP-WEIXIN 会有值，其余平台 null 走 CSS 基线）；home/tables 用自身状态栏内衬（table-native-inset），不受此影响。
// 基线 .river-header 是 min-height:70px + 垂直居中（内容中心≥35px），而胶囊中心在内容起点下 20px——
// 居中对不齐，必须改顶对齐：返回键/字标顶边=胶囊顶边。
const headerPadStyle = computed(() => (singleScreen.value || props.navPadTop == null) ? {} : { paddingTop: `${props.navPadTop}px`, alignItems: 'flex-start' })
// Replaying presentation on H5 route changes must not remount cart/seat state.
const enterAlternate=ref(false)
watch(()=>props.page,(page)=>{enterAlternate.value=!enterAlternate.value})
const shopOpen=ref(false)
const titles=computed(()=>({ranks:brand.value.copy.leaderboardTitle,tables:'店内牌桌',member:brand.value.copy.accountTitle,menu:'菜单',warehouse:'仓库',records:'资产流水'}))
const captions={ranks:'',tables:'',member:'',menu:'',warehouse:'',records:''} // v4 §4：孤立英文眉题移除
const boards=[{value:'tier',label:'积分榜'},{value:'card',label:'水卡榜'}]
const periods=[{value:'total',label:'赛季'},{value:'week',label:'本周'},{value:'month',label:'本月'}]
const assetNames={BALANCE:'酒馆余额',DRINK_CARD:'水卡',TICKET:'入场券',CHIP:'游戏币',FRAGMENT:'碎片'}
const displayError=computed(()=>{const failures=props.data.failures || [];return failures.length===1 && failures[0].code===1090000101 ? '当前暂无进行中的赛季' : errorMessage(props.error)})
// status 为占用状态，不能把有人的桌台从首页数量中排除。
const tables=computed(()=>customerTables(props.data.battles?.tables))
const asList=value=>{const list=Array.isArray(value) ? value : Array.isArray(value?.list) ? value.list : null;return list ? list.filter(item=>item && typeof item==='object') : null}
const checkoutShop=computed(()=> (props.selectedShop ? {
  mallShopId: props.selectedShop.mallShopId ?? null,
  barShopId: props.selectedShop.id ?? null,
  name: props.selectedShop.name || '',
} : null))
const ticketItems=computed(()=>asList(props.data.wallet?.tickets))
const ticketQty=computed(()=>ticketItems.value.reduce((sum,ticket)=>sum+(Number.isFinite(Number(ticket?.qty))?Number(ticket.qty):0),0))
// 榜单改版（2026-11-10 店主口径）：仅积分榜，前三名上领奖台，其余进列表；「我的积分」底栏。
const podiumSlots=computed(()=>{
  const list=asList(props.data.rankings?.list)||[]
  const top=list.slice(0,3).map(entry=>({entry:entry||{},rank:Number(entry?.rank)||0})).filter(slot=>slot.rank>=1&&slot.rank<=3)
  const order=[2,1,3]
  return order.map(rank=>top.find(slot=>slot.rank===rank)).filter(Boolean)
})
const restRankList=computed(()=>{
  const list=asList(props.data.rankings?.list)||[]
  return list.slice(3)
})
// 我的页资料（2026-11-16）：微信登录不再随登录下发头像昵称，改由「chooseAvatar + nickname 输入」补充。
// 读取 store（登录/保存后自动响应），store 为空时回退本地 userinfo，保存后 SET_MEMBER 持久化并刷新横幅。
const main = useMainStore()
const memberProfile = computed(() => {
  const live = main.member
  if (live && typeof live === 'object' && Object.keys(live).length) return live
  try { const stored = uni.getStorageSync('userinfo'); return stored && typeof stored === 'object' ? stored : {} } catch (_e) { return {} }
})
const memberDisplayName=computed(()=>{
  const raw = typeof memberProfile.value.nickname === 'string' ? memberProfile.value.nickname.trim() : ''
  return raw && !isPhoneLike(raw) ? raw : '上水会员'
})
const profileComplete=computed(()=>{
  const avatar = typeof memberProfile.value.avatar === 'string' ? memberProfile.value.avatar.trim() : ''
  const raw = typeof memberProfile.value.nickname === 'string' ? memberProfile.value.nickname.trim() : ''
  return Boolean(avatar) && Boolean(raw) && !isPhoneLike(raw)
})
const manualProfilePrompt=ref(null)
function openManualProfile(){ if (manualProfilePrompt.value && manualProfilePrompt.value.open) manualProfilePrompt.value.open() }
const memberServices=[
  { key:'orders', label:'我的订单', icon:'order', route:'orders' },
  { key:'records', label:'消费记录', icon:'list-dot', route:'records' },
  { key:'notice', label:'店内活动', icon:'gift', route:'notice' },
  { key:'warehouse', label:'我的卡包', icon:'coupon', route:'warehouse' },
]
function goMemberService(item){
  if (!item) return
  go(item.route)
}
// #030：自动弹出移交 shell 常驻 MemberProfilePrompt(auto)；本页仅保留手动完善入口。

// ---- 盲注时钟直播卡（升盲 GOAL P4）：15s 轮询，切页/卸载即停 ----
const clockLiveList = ref([])
let clockTimer = null
const fmtClockElapsed = (sec) => {
  const total = Math.max(0, Math.floor(Number(sec) || 0))
  return String(Math.floor(total / 60)).padStart(2, '0') + ':' + String(total % 60).padStart(2, '0')
}
const loadClockLive = async () => {
  if (!props.selectedShop?.id) return
  try {
    const res = await getClockLiveList(props.selectedShop.id)
    clockLiveList.value = Array.isArray(res?.items) ? res.items : []
  } catch (err) {
    // 静默：无场次/断网保持现状
  }
}
const stopClockPoll = () => {
  if (clockTimer) { clearInterval(clockTimer); clockTimer = null }
}
const startClockPoll = () => {
  stopClockPoll()
  if (props.page !== 'home' || !props.selectedShop?.id) return
  loadClockLive()
  clockTimer = setInterval(loadClockLive, 15000)
}
const goClockDetail = (item) => {
  uni.navigateTo({ url: '/pages-bar/clock/index?shopId=' + (props.selectedShop?.id || '') + '&tableId=' + item.tableId })
}
watch(() => [props.page, props.selectedShop?.id], () => {
  if (props.page === 'home' && props.selectedShop?.id) startClockPoll()
  else stopClockPoll()
}, { immediate: true })
onUnmounted(stopClockPoll)
// ---- #033 余额充值（金额分运算；支付以服务端到账为准）----
const rechargeOpen = ref(false)
const rechargePresets = ref([5000, 10000, 20000, 50000])
const rechargeAmountFen = ref(0)
const rechargeCustomYuan = ref('')
const rechargeBusy = ref(false)
function openRecharge() {
  rechargeAmountFen.value = rechargePresets.value[0] || 5000
  rechargeCustomYuan.value = ''
  rechargeOpen.value = true
  getRechargePresets().then((list) => { if (Array.isArray(list) && list.length) rechargePresets.value = list }).catch(() => {})
}
function closeRecharge() {
  if (rechargeBusy.value) return
  rechargeOpen.value = false
}
function applyCustomYuan() {
  const text = String(rechargeCustomYuan.value || '').trim()
  if (!/^\d+$/.test(text)) { rechargeAmountFen.value = rechargePresets.value[0] || 5000; return }
  const yuan = parseInt(text, 10)
  if (yuan >= 1 && yuan <= 2000) rechargeAmountFen.value = yuan * 100
  else rechargeAmountFen.value = rechargePresets.value[0] || 5000
}
async function payRecharge() {
  if (rechargeBusy.value) return
  applyCustomYuan()
  const amountFen = rechargeAmountFen.value
  if (!amountFen || amountFen < 100) { uni.showToast({ title: '请选择充值金额', icon: 'none' }); return }
  rechargeBusy.value = true
  try {
    const created = await createRecharge(amountFen)
    await requestRechargePayment(created.payment)
    const finalState = await waitForRecharge(created.rechargeId)
    if (finalState === 'PAID') {
      rechargeOpen.value = false
      uni.showToast({ title: '充值成功', icon: 'success' })
      emit('refresh')
    } else if (finalState === 'TIMEOUT') {
      rechargeOpen.value = false
      uni.showToast({ title: '支付结果确认中，到账后余额自动更新', icon: 'none' })
      emit('refresh')
    } else {
      uni.showToast({ title: '支付未完成，可重试', icon: 'none' })
    }
  } catch (err) {
    if (!err || !err.cancelled) uni.showToast({ title: (err && err.msg) || '充值失败，请重试', icon: 'none' })
  } finally {
    rechargeBusy.value = false
  }
}
const scrollToMyRow = () => {
  const my = props.data.rankCenter && props.data.rankCenter.my
  // v4 §5：身份与 uid 一律来自本地会话存储（不引入 pinia，保持组件可独立渲染）
  let uid = null
  try { uid = (uni.getStorageSync('userinfo') || {}).id || null } catch (_e) { uid = null }
  if (!my || !uid) { go('login'); return }
  try {
    uni.pageScrollTo({ selector: `#rank-row-${uid}`, duration: 300, fail: () => {} })
  } catch (_e) { /* 旧基础库无 selector 能力时静默 */ }
}
const couponItems=computed(()=>asList(props.data.coupons))
const go=route=>emit('navigate',route)
const filter=(period,board)=>{ if (props.loading) return; emit('rank-filter',period,board) }
const closeSheet=()=>{shopOpen.value=false}
const chooseShop=shop=>{closeSheet();emit('select-shop',shop)}
const customerLabel=value=>typeof value==='string' ? value.replace(/酒卡/g,'水卡') : value
const flowAmount=record=>record.assetType==='BALANCE'?formatFen(record.delta):record.assetType==='DRINK_CARD'?formatTenths(record.delta):record.delta
const recordLabel=record=>customerLabel(record.itemName || assetNames[record.assetType] || record.assetType)
watch(()=>[props.page,props.selectedShop?.id,props.data.battles],closeSheet)
</script>
<style>
@import './bar-shell.css';
.clock-live-block{margin:16px 0 0}.clock-live-head{display:flex;align-items:baseline;gap:10px;padding:2px 2px 10px}.clock-live-title{font-size:16px;letter-spacing:2px;color:var(--gold,#f1d99a)}.clock-live-caption{font-size:11px;color:var(--caption,#a58168);letter-spacing:2px}.clock-live-scroll{display:flex;gap:10px;white-space:nowrap}.clock-card{flex:0 0 240px;display:flex;flex-direction:column;align-items:flex-start;gap:5px;padding:14px;background:linear-gradient(165deg,#33202a 0%,#2a1720 55%,#251318 100%);border:1px solid rgba(185,133,80,.34);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07);text-align:left}.clock-card--ended{opacity:.62}.clock-card-table{font-size:17px;color:var(--gold,#f1d99a);letter-spacing:1px}.clock-card-name{font-size:12px;color:rgba(241,217,154,.75)}.clock-card-line{font-size:12px;color:#f4ead2}.clock-card-blinds{font-family:Georgia,serif;font-size:15px;color:var(--highlight,#d8883e)}.river-hero{position:relative;height:276px;overflow:hidden;margin:0 12px}.hero-art{object-position:var(--brand-hero-position,center);position:absolute;width:100%;height:100%;object-fit:cover}.hero-shade{position:absolute;inset:0;background:linear-gradient(90deg,var(--hero-shade,rgba(25,9,13,.62)),transparent),linear-gradient(0deg,var(--ink,#19090d),transparent 60%)}.hero-copy{position:absolute;left:20px;top:38px;display:flex;flex-direction:column;gap:13px}
.hero-wordmark{width:150px;height:45px}.hero-title{font-size:38px;font-weight:500;letter-spacing:4px}.hero-subtitle{font-size:14px;letter-spacing:1px}.river-app .hero-link{position:absolute;left:20px;bottom:22px;min-height:44px;display:flex;align-items:center;gap:24px;border-bottom:1px solid var(--copper,#b98550);font-size:13px}.home-summary{display:grid;grid-template-columns:minmax(0,1fr);border-top:1px solid var(--line);border-bottom:1px solid var(--line)}.river-app .summary-item{min-width:0;padding:18px 14px;display:flex;flex-direction:column;gap:6px}.summary-item+ .summary-item{padding-left:14px;border-left:1px solid var(--line)}.summary-value{font-size:20px;display:block}.river-app .wide-link{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;padding:24px 0;border-bottom:1px solid var(--line)}.link-title{display:block;font-size:23px;letter-spacing:1px;margin:7px 0}.arrow{font-size:26px}.asset-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;padding:10px 0}.asset-grid--two{grid-template-columns:repeat(2,minmax(0,1fr))}.river-app .asset-grid-item{display:flex;flex-direction:column;align-items:flex-start;gap:4px;width:100%;min-width:0;padding:10px 0}.asset-number{display:block;font-size:20px;line-height:2}.footer-note{padding:40px 0 0;text-align:center;color:var(--caption,#a58168);font-size:11px;letter-spacing:2px}.footer-note .river-footer-brand{display:block;margin-top:8px;font-size:9px}.segmented{display:flex;background:var(--panel,#291018);padding:4px;border:1px solid var(--line)}.segmented .river-button{flex:1;text-align:center;min-height:44px}.segmented .active{background:var(--active,#633021);color:var(--gold,#f1d99a)}.period-tabs{display:flex;gap:12px;margin:16px 0 4px}.period-tabs .river-button{min-height:44px;flex:1;text-align:center;color:var(--muted);border-bottom:1px solid transparent}.period-tabs .active{color:var(--gold);border-color:var(--highlight,#d8883e)}.rank-caption{padding:14px 0}.rank-row{display:flex;align-items:center;gap:12px;padding:14px;margin-bottom:10px;background:linear-gradient(165deg,#33202a 0%,#2a1720 55%,#251318 100%);border:1px solid rgba(185,133,80,.34);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07)}.rank-position{flex:0 0 34px;width:34px;height:34px;display:flex;align-items:center;justify-content:center;font-family:Georgia,serif;font-size:18px;color:var(--highlight,#d8883e);border:1px solid rgba(216,136,62,.45);border-radius:10px;background:rgba(216,136,62,.1)}.avatar{width:38px;height:38px;object-fit:cover;border-radius:50%;flex-shrink:0}.fallback{background:var(--fallback,#48202b);display:flex;align-items:center;justify-content:center}.rank-name{flex:1;font-size:14px;min-width:0;overflow-wrap:anywhere}.rank-value{font-family:Georgia,serif;font-size:17px;white-space:nowrap}.pagination{display:flex;align-items:center;justify-content:space-between;font-size:12px;margin-top:24px}.pagination .river-button{min-height:44px;padding:8px 16px;border:1px solid var(--line)}.river-app .table-row{width:100%;display:flex;align-items:center;gap:18px;padding:24px 0;border-bottom:1px solid var(--line)}.table-row .table-row-copy{flex:1}.seat-dots{width:57px;display:grid;grid-template-columns:repeat(3,1fr);gap:7px}.seat-dots .seat-dot{width:12px;height:12px;border:1px solid var(--copper,#b98550);border-radius:50%}.seat-dots .occupied{background:var(--highlight,#d8883e)}.wallet-panel{padding:6px 0;border-radius:14px;border:1px solid rgba(185,133,80,.28);background:linear-gradient(160deg,#30131a,#241116);display:flex;flex-direction:column;gap:12px;margin-top:24px}.wallet-value{font-family:Georgia,serif;font-size:38px}.wallet-panel .asset-grid{border-top:1px solid var(--line);margin-top:10px}.wallet-panel .asset-number{font-size:18px}.quiet-empty{color:var(--muted);font-size:12px;padding:18px 0}
.ticket-empty{display:flex;align-items:center;gap:12px;padding:20px 18px;border:1px dashed rgba(185,133,80,.28);border-radius:14px;background:rgba(41,16,24,.6)}
.ticket-empty-copy{display:flex;flex-direction:column;gap:4px;flex:1;min-width:0;text-align:left}
.ticket-empty-title{font-size:13px;line-height:1.5;color:rgba(241,217,154,.87)}
.ticket-empty-note{font-size:11.5px;line-height:1.45;color:var(--caption,#a58168)}
.ticket-empty-cta{font-size:11.5px;color:#f1d99a;flex:0 0 auto}
.river-app--member .river-content{padding-bottom:calc(88px + env(safe-area-inset-bottom))}.record-row{display:flex;justify-content:space-between;gap:15px;padding:20px 0;border-bottom:1px solid var(--line);font-size:14px;overflow-wrap:anywhere}.record-row .row-copy,.coupon-row .row-copy{display:flex;flex-direction:column;gap:7px;flex:1;min-width:0}.warehouse-section + .warehouse-section{margin-top:12px}.positive{color:var(--highlight,#d8883e)}.river-app .compact{font-size:14px;min-height:64px}.sheet-backdrop{position:fixed;inset:0;background:#0009;z-index:1000;display:flex;align-items:flex-end}.river-sheet{background:var(--panel,#291018);border-top:1px solid var(--copper,#b98550);width:100%;max-height:85vh;overflow-y:auto;padding:0 24px calc(28px + env(safe-area-inset-bottom))}.river-app .shop-option{display:flex;justify-content:space-between;gap:16px;min-height:64px;align-items:center;width:100%;font-size:14px;border-top:1px solid var(--line)}.seat-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin:20px 0}.seat-tile{padding:14px 8px;text-align:center;border:1px solid var(--line);font-size:13px;min-height:72px;display:flex;flex-direction:column;gap:8px}.seat-tile.taken{background:var(--active,#633021)}@media(min-width:650px){.river-hero{height:340px;max-width:720px;margin:auto}.river-sheet{max-width:720px;margin:auto}}
.menu-product{display:flex;align-items:center;gap:14px;border-bottom:1px solid var(--line);padding:20px 0}.product-symbol{width:60px;height:64px;background:var(--notice,#30151a);border-radius:10px;display:flex;align-items:center;justify-content:center;font-size:28px;color:var(--copper,#b98550)}.product-info{flex:1;display:flex;flex-direction:column;gap:8px;min-width:0}.menu-price{font-size:16px;color:var(--gold,#f1d99a)}.segmented{border-radius:10px}.wallet-panel{border-radius:12px}.river-sheet{border-radius:16px 16px 0 0}
/* 店主真机验收反馈：榜单页纵向间距按 8 的倍数节奏（1px≈2rpx）。
   segment 与上方内容 ≥32rpx（16px）；提示横幅与下方内容 ≥24rpx，统一为 32rpx（16px）。
   本块置于单屏紧凑规则（.river-app--single）之前：同权重时后者生效，home/tables 单屏布局不受影响。 */
.river-app .notice{margin:16px 0}
.river-app .segmented{margin-top:16px}
.river-app .rank-caption{padding:16px 0}
.river-app .home-summary .summary-item:first-child{padding-left:0}.home-shortcuts{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin-top:10px}.river-app .home-shortcut{min-width:0;height:116px;padding:12px 6px;display:flex;flex-direction:column;align-items:center;justify-content:space-between;text-align:center;background:var(--panel,#291018);border:1px solid var(--line);border-radius:var(--brand-card-radius,12px);overflow:hidden}.shortcut-value{display:flex;align-items:center;justify-content:center;min-height:27px;font-family:Georgia,serif;font-size:22px;line-height:1.2;white-space:nowrap}.shortcut-label{display:block;font-size:13px;line-height:1.4}.shortcut-note{display:block;color:var(--muted);font-size:10px;line-height:1.4;white-space:nowrap}.shortcut-code-icon{position:relative;width:30px;height:30px;flex:0 0 30px;color:var(--highlight,#d8883e)}.shortcut-code-corner{position:absolute;width:10px;height:10px;border:2px solid var(--highlight,#d8883e)}.shortcut-code-corner--tl{top:0;left:0;border-right:0;border-bottom:0}.shortcut-code-corner--tr{top:0;right:0;border-left:0;border-bottom:0}.shortcut-code-corner--bl{bottom:0;left:0;border-right:0;border-top:0}.shortcut-code-corner--br{right:0;bottom:0;border-left:0;border-top:0}.shortcut-code-cross{position:absolute;left:12px;top:12px;width:6px;height:6px;background:var(--highlight,#d8883e)}.shortcut-box-icon{position:relative;width:30px;height:23px;flex:0 0 23px;margin-top:7px;border:2px solid var(--highlight,#d8883e);border-radius:4px}.shortcut-box-icon::before{content:'';position:absolute;left:5px;right:5px;top:-8px;height:7px;border:2px solid var(--highlight,#d8883e);border-bottom:0;border-radius:4px 4px 0 0}.shortcut-box-icon::after{content:'';position:absolute;left:50%;top:0;bottom:0;border-left:2px solid var(--highlight,#d8883e)}

/* Keep the tables header clear of the native capsule. */
.river-app--tables .river-header{position:sticky;top:0;z-index:3;background:var(--ink,#19090d);display:grid;grid-template-columns:44px minmax(0,1fr);column-gap:12px;row-gap:0;padding-bottom:14px}
.table-native-inset{grid-column:1 / -1}
.river-app--tables .river-logo{width:146px;max-width:100%;height:40px;justify-self:start}
.river-app--tables .river-content{padding-bottom:calc(40px + env(safe-area-inset-bottom))}
/* #ifdef MP-WEIXIN */
.river-app--tables .river-header{padding-top:8px;padding-right:118px}
/* #endif */

/* Home and tables share a viewport frame; the native tab bar is outside windowHeight. */
.river-app.river-app--single{height:100vh;height:100dvh;min-height:0;display:flex;flex-direction:column}
.river-app--single .river-header{position:relative;flex-shrink:0;display:grid;grid-template-columns:44px minmax(0,1fr);gap:0 10px;min-height:0;padding:4px 18px 6px;background:var(--ink,#19090d)}
.river-app--single .river-header .river-logo{height:36px;width:132px;max-width:100%;justify-self:start}
.river-app--single .river-content{width:100%;max-width:720px;flex:1;min-height:0;padding:6px 16px 8px}
.river-app--single .notice{flex-shrink:0;margin:0 0 6px;padding:0 10px;min-height:44px;font-size:12px;line-height:1.4}
.river-app--single .notice .text-button{flex-shrink:0;font-size:12px}
.river-app--home .river-hero{width:100%;height:24vh;flex:0 1 24vh;min-height:96px;max-height:220px;margin:0}
.river-app--home .hero-copy{top:14px;left:18px}
.river-app--home .hero-copy .eyebrow{display:none}
.river-app--home .hero-title{font-size:32px;line-height:1.3;margin:0 0 7px}
.river-app--home .hero-subtitle{font-size:12px;line-height:1.4}
.river-app--home .hero-link{left:auto;right:18px;bottom:10px;min-height:44px;font-size:12px;gap:14px}
.river-app--home .river-content{flex:1 0 auto;display:flex;flex-direction:column;justify-content:flex-start;gap:5px;padding-top:6px}
.river-app--home .home-summary{flex-shrink:0}
.river-app--home .home-summary .summary-item{padding:8px 10px;min-height:64px}
.river-app--home .summary-item .muted{font-size:11px;line-height:1.3}
.river-app--home .summary-value{font-size:19px;line-height:1.3;margin:4px 0}
.river-app--home .summary-item .small{font-size:10px;line-height:1.3;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.river-app--home .wide-link{min-height:56px;padding:7px 0;flex-shrink:0}
.river-app--home .wide-link .eyebrow{display:none}
.river-app--home .wide-link .link-title{font-size:21px;line-height:1.2;margin:0 0 4px}
.river-app--home .wide-link .muted{font-size:11px;line-height:1.3}
.river-app--home .section-top{min-height:44px;margin:0;flex-shrink:0}
.river-app--home .section-title{font-size:16px}
.river-app--home .home-shortcuts{margin:0;gap:8px;flex-shrink:0}
.river-app--home .home-shortcut{height:76px;padding:7px 6px;border-radius:10px}
.river-app--home .shortcut-label{font-size:12px;line-height:1.2}
.river-app--home .shortcut-value{font-size:18px;min-height:24px;line-height:1.1}
.river-app--home .shortcut-note{font-size:10px;line-height:1.2}
.river-app--home .shortcut-code-icon{width:24px;height:24px;flex:0 0 24px}
.river-app--home .shortcut-code-cross{left:9px;top:9px}
.river-app--home .shortcut-box-icon{width:26px;height:19px;flex:0 0 19px;margin-top:5px}
.river-app--home .footer-note{padding:4px 0 0;font-size:10px;line-height:1.4;letter-spacing:1px;flex-shrink:0}
.river-app--home .footer-note .river-footer-brand{display:inline;margin:0 0 0 5px;font-size:9px}

.river-app--tables .river-content{display:flex;flex-direction:column}
/* #ifdef MP-WEIXIN */
.river-app--single .river-header{padding-right:118px}
.river-app--tables .river-content{padding-bottom:calc(6px + env(safe-area-inset-bottom))}
/* #endif */
@media(max-height:740px){
 .river-app--home .home-shortcut{height:68px;padding:5px}
 .river-app--home .footer-note{display:none}
 .river-app--member .page-heading{padding:12px 0;gap:8px}
 .river-app--member .empty{padding:12px 5px;gap:10px}
 .river-app--member .primary-button{margin-top:4px}
}
@media(max-height:640px){.river-app--home .river-content{gap:3px;padding-top:4px;padding-bottom:6px}}

/* The menu keeps its title in the brand bar so the product list starts sooner. */
.river-header.river-header--menu{display:grid;grid-template-columns:44px minmax(0,1fr) auto;gap:12px;min-height:62px;padding-top:8px;padding-bottom:12px}
.river-header--menu .river-logo{justify-self:center;width:132px;max-width:100%;min-width:0}
.river-header-title{font-size:18px;line-height:1.4;color:var(--gold,#f1d99a);white-space:nowrap}
/* #ifdef MP-WEIXIN */
.river-header.river-header--menu{padding-right:118px}
/* #endif */

/* 首页布局 v4.1（2026-11-10 店主参考图+层次反馈）：数据条 + 2×2 功能卡；组件浮起、背景做旧分层。 */
.hero-copy .hero-title{font-family:'Kaiti SC','STKaiti','KaiTi','Baoli SC','FZKaiTi',serif;font-weight:600;font-size:40px;letter-spacing:7px;text-shadow:0 2px 16px rgba(11,3,6,.65)}
.hero-copy .hero-subtitle{font-family:'Kaiti SC','STKaiti','KaiTi','Baoli SC',serif;font-size:15px;letter-spacing:3px;color:var(--gold,#f1d99a)}
.home-stats{display:flex;align-items:stretch;margin-top:14px;padding:16px 8px;background:linear-gradient(180deg,#34212b 0%,#2a1720 58%,#241116 100%);border:1px solid rgba(185,133,80,.42);border-radius:14px;box-shadow:0 8px 20px rgba(11,3,6,.45),inset 0 1px 0 rgba(241,217,154,.08)}
.river-app .stat-cell{flex:1;min-width:0;min-height:52px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:5px}
.stat-value{font-family:Georgia,serif;font-size:21px;color:var(--gold,#f1d99a);line-height:1.2;text-shadow:0 1px 8px rgba(11,3,6,.5)}
.stat-label{font-size:11px;color:var(--muted,#c3a794);letter-spacing:1px}
.stat-divider{width:1px;background:linear-gradient(180deg,rgba(185,133,80,.5),rgba(185,133,80,.12));margin:4px 0}
.home-features{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:11px;margin-top:11px}
.river-app .feature-card{display:flex;align-items:center;justify-content:space-between;gap:10px;min-height:104px;padding:14px;text-align:left;background:linear-gradient(165deg,#33202a 0%,#2a1720 55%,#251318 100%);border:1px solid rgba(185,133,80,.34);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07);overflow:hidden}
.river-app .feature-card:active{background:linear-gradient(165deg,#3c2530 0%,#301a23 55%,#2a161d 100%)}
.feature-copy{display:flex;flex-direction:column;gap:6px;min-width:0}
.feature-kicker{font-size:10px;letter-spacing:3px;color:var(--copper,#b98550)}
.feature-title{font-size:18px;font-weight:500;color:var(--gold,#f1d99a);letter-spacing:1px}
.feature-note{font-size:11px;color:var(--muted,#c3a794)}
.feature-icon{flex:0 0 auto;display:flex;align-items:center;justify-content:center;width:44px;height:44px;border:1px solid rgba(185,133,80,.45);border-radius:12px;background:rgba(185,133,80,.08);box-shadow:inset 0 1px 0 rgba(241,217,154,.06)}
.feature-icon--menu{flex-direction:column;gap:4px}
.feature-icon--menu .icon-bar{width:20px;height:2px;background:var(--copper,#b98550);border-radius:1px}
.feature-icon--menu .icon-bar:first-child{width:13px}
.feature-icon--tables{flex-direction:column;gap:2px}
.feature-icon--tables .icon-table{width:22px;height:22px;border:2px solid var(--copper,#b98550);border-radius:50%}
.feature-icon--tables .icon-table-dot{width:4px;height:4px;margin-top:-13px;background:var(--copper,#b98550);border-radius:50%}
.feature-icon--rank{align-items:flex-end;gap:3px}
.rank-bar{width:8px;background:linear-gradient(180deg,var(--highlight,#d8883e),var(--copper,#b98550));border-radius:2px 2px 0 0}
.rank-bar--s{height:10px;opacity:.55}
.rank-bar--m{height:16px;opacity:.78}
.rank-bar--l{height:22px}
.river-app--home .feature-card{min-height:96px}
.feature-card--wide{grid-column:1 / -1;min-height:84px}
.feature-poster{flex:0 0 auto;width:64px;height:52px;border-radius:8px;overflow:hidden;border:1px solid rgba(185,133,80,.4)}
.feature-poster-img{width:100%;height:100%}
.home-ornament{display:flex;align-items:center;justify-content:center;gap:12px;margin-top:26px}
.orn-line{width:64px;height:1px;background:linear-gradient(90deg,rgba(185,133,80,0),rgba(185,133,80,.55))}
.orn-line--r{background:linear-gradient(90deg,rgba(185,133,80,.55),rgba(185,133,80,0))}
.orn-sun{width:13px;height:13px;border-radius:50%;background:radial-gradient(circle at 42% 38%,#e9b26a 0%,#c44725 62%,#8f2024 100%);box-shadow:0 0 14px rgba(216,136,62,.5)}
.river-app--home .river-hero{height:26vh;flex:0 1 26vh;max-height:240px}
/* 榜单 v2（2026-11-10 店主反馈）：头部与 tab 上移收紧、tab 文字居中、领奖台冠军更高、Dock 镜像 */
.river-app .page-heading{padding:6px 0 8px}
.river-app .period-tabs{margin:6px 0 4px}
.river-app .period-tabs .river-button{display:flex;align-items:center;justify-content:center;line-height:1;padding:10px 0}
/* 与 tab 页 Dock 完全同款（custom-tab-bar 同值，含图标） */
.tab-dock--page{position:fixed;left:14px;right:14px;bottom:calc(10px + env(safe-area-inset-bottom));display:flex;padding:8px 6px;border-radius:22px;background:rgba(30,17,23,.72);backdrop-filter:blur(18px) saturate(140%);-webkit-backdrop-filter:blur(18px) saturate(140%);border:1px solid rgba(185,133,80,.4);box-shadow:0 12px 32px rgba(0,0,0,.5),inset 0 1px 0 rgba(241,217,154,.09);z-index:1500}
.tab-dock--page .dock-item{flex:1;display:flex;flex-direction:column;align-items:center;gap:3px;padding:6px 0}
.tab-dock--page .dock-icon{width:26px;height:26px}
.tab-dock--page .dock-label{font-size:10px;letter-spacing:1px;color:#c3a794}
.river-app--ranks .river-content{padding-bottom:calc(96px + env(safe-area-inset-bottom))}
/* 榜单改版（2026-11-10 店主参考 Paradise 格式 + 本店美术）：周月榜玻璃 pill + 领奖台层次 + 我的积分底栏 */
.period-tabs{background:linear-gradient(180deg,#34212b,#2a1720);border:1px solid rgba(185,133,80,.4);border-radius:999px;padding:5px;box-shadow:0 8px 20px rgba(11,3,6,.45),inset 0 1px 0 rgba(241,217,154,.08);margin:14px 0 4px}
.period-tabs .river-button{border-bottom:0;border-radius:999px;min-height:44px;color:var(--muted,#c3a794)}
.period-tabs .active{background:linear-gradient(160deg,var(--highlight,#d8883e) 0%,#b8542f 100%);color:#241419;font-weight:600;box-shadow:0 4px 12px rgba(11,3,6,.45),inset 0 1px 0 rgba(241,217,154,.25)}
/* 前三名参考模板（2026-11-10 店主定稿）：大头像+排名徽章叠底+名字+积分条；无三柱框 */
/* 榜单页橘子海 hero（2026-11-10 店主指定背景） */
/* §7.4 hero 三行居中：字标 → 落日圆形 → 酒馆小字 → 总荣誉榜（系统粗体暖米金） */
.rank-hero-stack{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;gap:10px;padding-bottom:18px}
.rank-wordmark{width:216px;height:64px}
.sun-disc{width:30px;height:30px;border-radius:50%;background:radial-gradient(circle at 42% 38%,#f3c778 0%,#d8883e 55%,#c44725 100%);box-shadow:0 0 22px rgba(216,136,62,.55)}
.rank-hero-shop{font-size:12px;color:#c3a794;letter-spacing:2px}
.rank-hero-title{font-size:24px;font-weight:700;color:#f1d99a;letter-spacing:3px}
/* tab 纯文字+短下划线（§7.4，无胶囊无背景） */
.rank-tabs{display:flex;gap:30px;justify-content:center;border-bottom:1px solid rgba(185,133,80,.25);margin-bottom:6px}
.rank-tabs .river-button{background:none;border:0;padding:8px 2px;font-size:14px;color:#c3a794;line-height:1.4;border-bottom:2px solid transparent;border-radius:0;min-height:0}
.rank-tabs .active{color:#f1d99a;border-bottom:2px solid #d8883e;font-weight:600}
.rank-hero{position:relative;height:280px;overflow:hidden;margin:-8px -24px 0}
.rank-hero-img{width:100%;height:100%;object-fit:cover;display:block;object-position:center 10%}
.rank-hero-veil{position:absolute;inset:0;background:linear-gradient(0deg,#19090d 6%,rgba(25,9,13,.42) 42%,rgba(25,9,13,.12) 78%,rgba(25,9,13,.25) 100%)}
.rank-hero-copy{position:absolute;left:20px;bottom:16px;display:flex;flex-direction:column;gap:8px}
.rank-hero-copy .hero-kicker{font-size:10px;letter-spacing:4px;color:#b98550}
.rank-hero-copy .hero-title{font-family:'Kaiti SC','STKaiti','KaiTi',serif;font-size:30px;color:#f1d99a;letter-spacing:5px;text-shadow:0 2px 14px rgba(11,3,6,.7)}
.rank-hero-copy .hero-sub{font-size:12px;color:#c3a794;letter-spacing:2px}
/* 前三名参考模板 v3（2026-11-10 对比店主裁图）：无边框头像+底部徽章+大白名字+高大积分条（分色描边），层次=名字/头像一层、积分条一层 */
/* 前三名 §7.4 定稿：左2/中1/右3；中头像 100px 最大，暗铜金圆边；徽章 暖铜橙/深酒红 叠底缘；微信昵称；积分横条只放积分 */
.top3{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;margin:14px 0 16px;align-items:end}
.t3{display:flex;flex-direction:column;align-items:center;gap:8px;position:relative;z-index:1}
.t3.champ{z-index:3}
.av-wrap{position:relative;width:76px;height:76px}
.t3.champ .av-wrap{width:100px;height:100px}
.av{width:76px;height:76px;border-radius:50%;border:2px solid #b98550;overflow:hidden;display:flex;align-items:center;justify-content:center;background:#2a1720}
.t3.champ .av{width:100px;height:100px;border-color:#d8883e;box-shadow:0 0 18px rgba(216,136,62,.35)}
.av-img{width:100%;height:100%}
.badge{position:absolute;bottom:-8px;left:50%;transform:translateX(-50%);min-width:30px;height:30px;padding:0 5px;border-radius:8px;display:flex;align-items:center;justify-content:center;font-family:Georgia,serif;font-size:15px;box-shadow:0 4px 10px rgba(11,3,6,.5);z-index:2}
.t3:not(.champ) .badge{background:#4b101e;border:1.5px solid #b98550;color:#f1d99a}
.t3.champ .badge{background:#b97446;border:1.5px solid #f1d99a;color:#19090d;font-weight:600}
.t3 .nm{font-size:14px;color:#fff;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
/* 积分横条：三人并排等宽、中间略宽，高 48~52px，低饱和底+同色系细边，只放积分数值；头像下缘与条上缘轻微叠压 */
.scorebar{width:100%;height:48px;border-radius:12px;display:flex;align-items:center;justify-content:center;font-family:Georgia,serif;font-size:20px;color:#f1d99a;margin-top:-6px}
.t3.champ .scorebar{margin:0 -6px;height:52px;background:rgba(143,32,36,.5);border:1.5px solid rgba(196,71,37,.65);box-shadow:0 6px 18px rgba(11,3,6,.45)}
.t3:not(.champ) .scorebar{background:rgba(75,16,30,.45);border:1px solid rgba(185,133,80,.5)}
/* 我的排名固定条：紧贴 tabBar 上方，滚动不动（§7.4） */
.my-rank-bar{position:fixed;left:0;right:0;bottom:calc(64px + env(safe-area-inset-bottom));z-index:1200;display:flex;align-items:center;justify-content:space-between;padding:12px 16px;background:rgba(25,9,13,.88);backdrop-filter:blur(16px) saturate(140%);-webkit-backdrop-filter:blur(16px) saturate(140%);border-top:1px solid rgba(185,133,80,.4);box-shadow:0 -8px 22px rgba(11,3,6,.45);cursor:pointer}
.my-rank-label{font-size:14px;color:#f0e8dd}
.my-rank-value{font-family:Georgia,serif;font-size:16px;color:#f1d99a}
/* 排行榜已 tab 化：内容避让 tabBar + 我的排名固定条 */
.river-app--ranks .river-content{padding-bottom:calc(150px + env(safe-area-inset-bottom))}
.my-rank-label{display:block;font-size:10px;letter-spacing:2px;color:var(--copper,#b98550)}
.my-rank-value{display:block;font-size:15px;color:var(--gold,#f1d99a);font-family:Georgia,serif}
.river-app .my-rank-action{min-height:40px;padding:8px 14px;border-radius:999px;background:rgba(185,133,80,.14);border:1px solid rgba(185,133,80,.45);color:var(--gold,#f1d99a);font-size:12px}
/* 我的页（2026-11-16 店主反馈重做）：会员横幅支持 chooseAvatar/昵称编辑 + 服务宫格五项一行 */
.member-banner{position:relative;display:flex;align-items:center;gap:14px;padding:20px 18px;background:radial-gradient(120% 140% at 8% 0%,rgba(216,136,62,.2) 0%,rgba(216,136,62,0) 56%),linear-gradient(165deg,#3a222c 0%,#2b1821 58%,#251318 100%);border:1px solid rgba(185,133,80,.36);border-radius:18px;box-shadow:0 12px 30px rgba(11,3,6,.5),inset 0 1px 0 rgba(241,217,154,.09)}
.river-app .member-avatar-btn{position:relative;flex:0 0 72px;width:72px;height:72px;padding:0;flex-shrink:0}
.member-avatar{width:72px;height:72px;border-radius:50%;display:block;object-fit:cover;border:2px solid rgba(216,136,62,.55);box-shadow:0 0 0 3px rgba(216,136,62,.12);background:rgba(216,136,62,.1)}
.member-avatar-badge{position:absolute;right:-3px;bottom:-3px;width:21px;height:21px;border-radius:50%;display:flex;align-items:center;justify-content:center;background:var(--highlight,#d8883e);color:#2a1019;font-size:13px;line-height:1;font-weight:700;border:2px solid #2b1821}
.member-copy{flex:1;display:flex;flex-direction:column;gap:6px;min-width:0;padding-right:2px}
.member-name-row{display:flex;align-items:center;gap:7px;min-width:0}
.member-name{font-size:18px;font-weight:600;letter-spacing:.5px;color:var(--gold,#f1d99a);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.member-shop{font-size:12px;line-height:1.45;color:var(--muted,#c3a794);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.member-profile-hint{font-size:11.5px;line-height:1.45;margin-top:2px;color:var(--highlight,#d8883e);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.river-app .member-rank{flex:0 0 64px;width:64px;display:flex;flex-direction:column;align-items:center;gap:3px;padding:7px 6px;border:1px solid rgba(185,133,80,.36);border-radius:12px;background:rgba(185,133,80,.08)}
.member-rank-label{font-size:10.5px;line-height:1.2;color:var(--copper,#b98550);letter-spacing:.5px}
.member-rank-value{font-family:Georgia,serif;font-size:16px;line-height:1.2;color:var(--gold,#f1d99a)}
.recharge-banner{display:flex;align-items:center;justify-content:space-between;gap:12px;width:100%;margin-top:24px;padding:18px;background:linear-gradient(160deg,#4b101e 0%,#38131f 60%,#2a1019 100%);border:1px solid rgba(216,136,62,.45);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.45)}

/* 仓库页 v4 卡片化（2026-11-11 店主口径：与会员横幅/酒卡参考风格一致）；ticket-row/coupon-row 作用域限定在 warehouse-section 内，不影响我的页同名列 */
.warehouse-stock{display:flex;align-items:center;gap:14px;margin-bottom:12px;padding:16px;background:linear-gradient(165deg,rgba(216,136,62,.16),rgba(75,16,30,.55));border:1px solid rgba(216,136,62,.5);border-radius:16px;box-shadow:0 10px 26px rgba(11,3,6,.45),inset 0 1px 0 rgba(241,217,154,.1)}
.warehouse-stock-main{flex:1;display:flex;flex-direction:column;gap:3px;min-width:0}
.warehouse-stock-label{font-size:11px;letter-spacing:2px;color:var(--copper,#b98550)}
.warehouse-stock-value{font-family:Georgia,serif;font-size:34px;line-height:1.1;color:var(--gold,#f1d99a)}
.warehouse-stock-unit{font-size:13px;font-family:-apple-system,'PingFang SC',sans-serif;color:var(--muted,#c3a794);margin-left:5px}
.warehouse-stock-side{flex:0 0 auto;display:flex;flex-direction:column;align-items:center;gap:2px;padding:2px 12px;border-left:1px solid rgba(185,133,80,.3)}
.warehouse-stock-side-num{font-family:Georgia,serif;font-size:20px;color:#f0e8dd}
.warehouse-stock-side-label{font-size:10px;color:var(--muted,#c3a794)}
.warehouse-section{padding:16px 14px;background:rgba(30,17,23,.72);backdrop-filter:blur(18px) saturate(140%);-webkit-backdrop-filter:blur(18px) saturate(140%);border:1px solid rgba(185,133,80,.4);border-radius:18px;box-shadow:0 12px 32px rgba(0,0,0,.5),inset 0 1px 0 rgba(241,217,154,.09)}
.warehouse-section .section-top{padding:2px 2px 12px}
.warehouse-section .ticket-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:13px 14px;margin:0 0 8px;background:linear-gradient(165deg,#33202a,#251318);border:1px solid rgba(185,133,80,.34);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07)}
.warehouse-section .ticket-row:last-child{margin-bottom:0}
.warehouse-section .coupon-row{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:13px 14px;margin:0 0 8px;background:linear-gradient(165deg,#33202a,#251318);border:1px solid rgba(185,133,80,.34);border-radius:14px;box-shadow:0 6px 16px rgba(11,3,6,.42),inset 0 1px 0 rgba(241,217,154,.07)}
.warehouse-section .coupon-row:last-child{margin-bottom:0}
.warehouse-section .coupon-row .row-copy .small{color:var(--muted,#c3a794)}


.recharge-copy{display:flex;flex-direction:column;gap:4px;min-width:0;align-items:flex-start}
.recharge-label{font-size:15px;line-height:1.3;color:rgba(241,217,154,.87)}
.recharge-amount{font-family:Georgia,serif;font-size:22px;line-height:1.25;color:#f1d99a}
.recharge-cta{flex:0 0 auto;padding:8px 12px;border:1px solid rgba(216,136,62,.55);border-radius:999px;color:var(--highlight,#d8883e);font-size:12px}
.service-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin-top:12px}
.river-app .service-cell{height:88px;padding:12px 6px 10px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;background:linear-gradient(165deg,#33202a,#251318);border:1px solid rgba(185,133,80,.32);border-radius:12px;color:var(--gold,#f1d99a)}
.river-app .service-cell:active{background:linear-gradient(165deg,#3d2632,#2b1821);border-color:rgba(216,136,62,.55)}
.service-label{font-size:11.5px;line-height:1.3;letter-spacing:.2px;white-space:nowrap}
/* #019 完善资料：居中弹窗（遮罩 + 深酒红卡面 + 暗铜金细边 + 投影） */
.member-edit-chip{display:flex;align-items:center;gap:3px;padding:2px 8px;border:1px solid rgba(216,136,62,.45);border-radius:999px;background:rgba(216,136,62,.08)}
.member-edit-text{font-size:10px;letter-spacing:1px;color:var(--gold,#f1d99a)}
/* 我的页资产四格（2026-11-10 参考 Paradise 我的页结构，本店美术） */
.asset-strip{display:flex;align-items:stretch;margin:0;padding:10px 6px;background:transparent;border:none;box-shadow:none}
.river-app .strip-cell{flex:1;min-width:0;min-height:64px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px}
.strip-value{font-family:Georgia,serif;font-size:22px;line-height:1.25;color:#f1d99a}
.strip-label{font-size:11.5px;line-height:1.3;letter-spacing:.5px;color:var(--caption,#a58168)}
/* #022 榜单切换平滑过渡：容器固定最小高度防塌陷；key 重挂载触发 200ms opacity+transform 淡入（GPU 合成） */
.rank-list-shell{min-height:420px;animation:rank-fade-in 200ms ease-out;will-change:opacity}
@keyframes rank-fade-in{from{opacity:0;transform:translateY(8px)}to{opacity:1;transform:translateY(0)}}
.rank-list-end{display:flex;justify-content:center;padding:14px 0 4px;color:var(--caption,#a58168);font-size:11px;letter-spacing:2px}
/* #022 我的/菜单/发现：数据原位替换，内容容器同样最小高度防塌陷（切换期间无白帧） */
@media(min-width:650px){.home-features{max-width:720px;margin-left:auto;margin-right:auto}}
.recharge-mask{position:fixed;inset:0;z-index:1200;background:rgba(10,4,7,.66);display:flex;align-items:center;justify-content:center;padding:24px}
.recharge-sheet{width:100%;max-width:340px;background:linear-gradient(165deg,#3a222c,#251318);border:1px solid rgba(185,133,80,.5);border-radius:18px;padding:20px 18px calc(16px + env(safe-area-inset-bottom));box-shadow:0 24px 60px rgba(0,0,0,.62)}
.recharge-sheet-head{display:flex;align-items:baseline;justify-content:space-between;gap:8px;margin-bottom:16px}
.recharge-sheet-title{font-size:18px;color:#f1d99a}
.recharge-sheet-balance{font-size:12px;color:#a58168}
.recharge-presets{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin-bottom:16px}
.recharge-preset{min-height:56px;display:flex;align-items:center;justify-content:center;background:linear-gradient(165deg,#33202a,#251318);border:1px solid rgba(185,133,80,.32);border-radius:12px;color:rgba(241,217,154,.87);font-size:15px}
.recharge-preset.active{border-color:rgba(216,136,62,.85);color:#f1d99a;background:linear-gradient(165deg,#4b101e,#2a1019)}
.recharge-custom{display:flex;align-items:center;gap:10px;margin-bottom:16px;padding:10px 14px;background:rgba(25,9,13,.5);border:1px solid rgba(185,133,80,.32);border-radius:12px}
.recharge-custom-label{font-size:12px;color:#a58168;flex:0 0 auto}
.recharge-custom-input{flex:1;height:36px;font-size:16px;color:#f1d99a}
.recharge-custom-unit{font-size:12px;color:#a58168;flex:0 0 auto}
.recharge-pay{min-height:44px;display:flex;align-items:center;justify-content:center;background:linear-gradient(180deg,#e0b070,#c08a45);color:#2a1019;font-size:15px;font-weight:600;border-radius:12px}
.recharge-cancel{min-height:36px;display:flex;align-items:center;justify-content:center;color:#a58168;font-size:13px;background:transparent}
.recharge-note-safety{display:block;margin-top:8px;text-align:center;font-size:11px;color:#a58168}
</style>
