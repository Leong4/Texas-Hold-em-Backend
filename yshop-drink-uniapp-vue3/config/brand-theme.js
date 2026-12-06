// Build-time brand configuration. Never put prices, permissions or API identity here.
// Components accept partial `theme` props for isolated demos / customer variants.
export const riverTheme = {
  name: '上水RIVER',
  assets: {
    logo: '/static/river/original-wordmark.png',
    hero: '/static/river/riverbank.jpg',
    heroH5: '/static/h5/riverbank.png',
    felt: '/static/river/table-texture.jpg',
    heroAlt: '铜版蚀刻落日河岸',
    tabHome: '/static/images/tabBar/index-warm.png', tabHomeSelected: '/static/images/tabBar/index-gold.png',
    tabMenu: '/static/images/tabBar/drink-warm.png', tabMenuSelected: '/static/images/tabBar/drink-gold.png',
    tabOrders: '/static/images/tabBar/order-warm.png', tabOrdersSelected: '/static/images/tabBar/order-gold.png',
    tabAccount: '/static/images/tabBar/mine-warm.png', tabAccountSelected: '/static/images/tabBar/mine-gold.png',
  },
  colors: {
    ink: '#19090d', panel: '#291018', gold: '#f1d99a', muted: '#c3a794', line: '#69412f',
    accent: '#8f3225', highlight: '#d8883e', copper: '#b98550',
    // 风格指南 v02 八色系统补全（新键不覆盖旧键；ink/gold/occupied/highlight/copper 与八色同源）：
    // 夜幕黑红=ink、暖米金=gold、暗铜金=copper、琥珀橙=highlight，深酒红见 occupied/wineDeep。
    sunset: '#c44725', crimson: '#8f2024', wineDeep: '#4b101e', copperOrange: '#b97446',
    amber: '#d8883e', accentLight: '#c44725', amberLight: '#d8883e',
    grainLine: 'rgba(185,133,80,.26)',
    // 底色光感（brandStyle 自动映射为 --page-glow）：v4 按店主"做旧+层次"反馈——琥珀柔光保留，
    // 卡片区加红橙微光带，底部暗角收束，叠铜版排线颗粒做旧；同色温连续、避免整面红块。
    pageGlow: 'radial-gradient(85% 30% at 22% -4%, rgba(216,136,62,.32) 0%, rgba(216,136,62,.10) 45%, rgba(216,136,62,0) 72%), radial-gradient(72% 24% at 50% 30%, rgba(196,71,37,.13) 0%, rgba(196,71,37,0) 66%), radial-gradient(130% 44% at 50% 114%, rgba(11,3,6,.55) 0%, rgba(11,3,6,0) 60%), repeating-linear-gradient(135deg, rgba(185,133,80,.045) 0px, rgba(185,133,80,.045) 1px, rgba(185,133,80,0) 1px, rgba(185,133,80,0) 7px), linear-gradient(180deg, #40121b 0%, #33101a 18%, #2a1019 40%, #221017 62%, #1a0d13 80%, #19090d 100%)',
    // 铜版排线质感（brandStyle 自动映射为 --texture-line）：暗铜金细线。
    textureLine: 'repeating-linear-gradient(135deg, rgba(185,133,80,.16) 0px, rgba(185,133,80,.16) 1px, rgba(185,133,80,0) 1px, rgba(185,133,80,0) 4px)',
    selected: '#391620', raised: '#351820', subtle: '#241116',
    occupied: '#4b101e', unknown: '#201318', subdued: '#b89f91',
    felt: '#291018', feltLine: '#805337', selectedLine: '#a67349',
    seat: '#211015', marker: '#dca866', badge: '#bc835733',
    caption: '#a58168', price: '#d2a572', wallet: '#30131a',
    active: '#633021', notice: '#30151a', fallback: '#48202b',
    heroShade: 'rgba(25,9,13,.62)', shadow: 'rgba(25,9,13,.35)',
    readingPaper: '#f8f1e6', readingInk: '#301a17',
  },
  navigation: { textStyle: 'white', borderStyle: 'black' },
  copy: {
    heroEyebrow: 'RIVER · AFTER HOURS', heroTitle: '上水有约', heroSubtitle: '一杯酒，一场相聚。',
    staffEyebrow: 'RIVER OPERATIONS',
    accountTitle: '上水账户', accountPrompt: '你的上水账户', leaderboardTitle: '上水榜单',
    loginWelcome: '登录上水，查看你的酒馆账户',
    loginBenefitLabels: ['水卡账户', '入场券', '我的存酒', '赛季积分'],
    remarkQuickInputs: ['少冰', '常温', '不要吸管', '请与我确认后再制作'],
    footer: '落日之后，上水相见。', walletEyebrow: 'RIVER WALLET', menuEyebrow: 'RIVER MENU',
  },
  components: {
    logo: { filter: 'invert(1) sepia(.45)', blend: 'screen' },
    hero: { position: 'center' },
    card: { radius: '12px' },
    button: { radius: '10px' },
    menu: { productRadius: '12px', categoryRadius: '10px' },
    table: { seatRadius: '10px', textureOpacity: 0.45 },
    login: { logoWidth: '200px', contentWidth: '420px', benefitRadius: '14px', buttonRadius: '999px' },
  },
}

// Merge only presentation groups; do not mutate the reusable default or caller.
export function resolveBrandTheme(overrides = {}) {
  const input = overrides || {}
  return {
    name: input.name ?? riverTheme.name,
    assets: { ...riverTheme.assets, ...input.assets,
      ...(input.assets?.hero !== undefined && input.assets?.heroH5 === undefined ? { heroH5: input.assets.hero } : {}),
    },
    colors: { ...riverTheme.colors, ...input.colors },
    copy: { ...riverTheme.copy, ...input.copy },
    navigation: { ...riverTheme.navigation, ...input.navigation },
    components: Object.fromEntries(Object.entries(riverTheme.components).map(([key, values]) =>
      [key, { ...values, ...input.components?.[key] }])),
  }
}

export function brandStyle(theme) {
  const t = resolveBrandTheme(theme), c = t.components
  return {
    ...Object.fromEntries(Object.entries(t.colors).map(([key, value]) =>
      [`--${key.replace(/[A-Z]/g, char => '-' + char.toLowerCase())}`, value])),
    '--brand-logo-filter': c.logo.filter, '--brand-logo-blend': c.logo.blend,
    '--brand-hero-position': c.hero.position, '--brand-card-radius': c.card.radius,
    '--brand-button-radius': c.button.radius, '--brand-product-radius': c.menu.productRadius,
    '--brand-category-radius': c.menu.categoryRadius, '--brand-seat-radius': c.table.seatRadius,
    '--brand-texture-opacity': Math.max(0, Math.min(1, Number(c.table.textureOpacity) || 0)),
    '--brand-login-logo-width': c.login.logoWidth, '--brand-login-content-width': c.login.contentWidth,
    '--brand-login-benefit-radius': c.login.benefitRadius, '--brand-login-button-radius': c.login.buttonRadius,
  }
}
