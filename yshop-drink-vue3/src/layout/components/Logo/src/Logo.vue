<script lang="ts" setup>
import { computed } from 'vue'
import { useAppStore } from '@/store/modules/app'
import { useDesign } from '@/hooks/web/useDesign'

defineOptions({ name: 'Logo' })

const { getPrefixCls } = useDesign()

const prefixCls = getPrefixCls('logo')

const appStore = useAppStore()

const layout = computed(() => appStore.getLayout)

const collapse = computed(() => appStore.getCollapse)
const isCollapsedClassic = computed(() => layout.value === 'classic' && collapse.value)
</script>

<template>
  <div>
    <router-link
      :class="[
        prefixCls,
        layout !== 'classic' ? `${prefixCls}__Top` : '',
        'river-logo flex !h-[var(--logo-height)] w-full items-center justify-center cursor-pointer relative decoration-none',
        { 'river-logo--collapsed': isCollapsedClassic }
      ]"
      to="/"
      aria-label="上水RIVER 运营后台首页"
    >
      <img
        :class="[
          'river-wordmark',
          layout === 'classic' ? 'river-wordmark--sidebar' : 'river-wordmark--header',
          { 'river-wordmark--collapsed': isCollapsedClassic }
        ]"
        src="@/assets/river/original-wordmark.png"
        alt="上水RIVER"
      />
    </router-link>
  </div>
</template>

<style scoped lang="scss">
.river-logo {
  padding-inline: 12px;
}

.river-logo--collapsed {
  padding-inline: 2px;
}

.river-wordmark {
  display: block;
  width: min(100%, 168px);
  height: auto;
  max-height: calc(var(--logo-height) - 10px);
  object-fit: contain;
  flex: 0 1 auto;
}

.river-wordmark--sidebar {
  filter: invert(1) sepia(0.42) saturate(1.05) hue-rotate(350deg) brightness(1.08);
  mix-blend-mode: screen;
}

.river-wordmark--header {
  width: min(100%, 168px);
}

.river-wordmark--collapsed {
  width: min(100%, 60px);
}
</style>
