<template>
  <div :class="[prefixCls, 'river-login']">
    <section class="river-login__visual" aria-label="上水RIVER 品牌区域">
      <header class="river-login__brand" aria-label="上水RIVER · 运营后台">
        <img class="river-login__wordmark" :src="wordmark" alt="上水RIVER 原始字标" />
        <span class="river-login__brand-suffix">· 运营后台</span>
      </header>

      <img class="river-login__riverbank" :src="riverbank" alt="" aria-hidden="true" />
      <div class="river-login__visual-copy">
        <span class="river-login__visual-rule" aria-hidden="true"></span>
        <p>海珠盈熙广场店</p>
        <span>门店运营工作台</span>
      </div>
    </section>

    <main class="river-login__main">
      <header class="river-login__brand river-login__brand--compact" aria-label="上水RIVER · 运营后台">
        <img class="river-login__wordmark" :src="wordmark" alt="上水RIVER 原始字标" />
        <span class="river-login__brand-suffix">· 运营后台</span>
      </header>

      <div class="river-login__store">
        <span>登录门店</span>
        <strong>海珠盈熙广场店</strong>
      </div>

      <LoginForm class="river-login-form-panel" />
    </main>
  </div>
</template>

<script lang="ts" name="Login" setup>
import { useDesign } from '@/hooks/web/useDesign'
import { useAppStore } from '@/store/modules/app'
import wordmark from '@/assets/river/original-wordmark.png'
import riverbank from '@/assets/river/riverbank.png'

import { LoginForm } from './components'

const appStore = useAppStore()
const { getPrefixCls } = useDesign()
const prefixCls = getPrefixCls('login')
appStore.setIsDark(false)
</script>

<style lang="scss" scoped>
.river-login {
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(420px, 0.92fr);
  min-height: 100vh;
  min-height: 100dvh;
  overflow: hidden;
  color: #f8edcf;
  background: #19090d;
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif;
}

.river-login__visual {
  position: relative;
  display: flex;
  min-width: 0;
  flex-direction: column;
  justify-content: space-between;
  overflow: hidden;
  padding: clamp(28px, 4.5vw, 68px);
  isolation: isolate;

  &::after {
    position: absolute;
    z-index: 1;
    inset: 0;
    background:
      linear-gradient(90deg, rgb(25 9 13 / 64%) 0%, rgb(25 9 13 / 18%) 58%, rgb(25 9 13 / 14%) 100%),
      linear-gradient(0deg, rgb(25 9 13 / 62%) 0%, transparent 42%);
    content: '';
    pointer-events: none;
  }
}

.river-login__riverbank {
  position: absolute;
  z-index: 0;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 63% center;
}

.river-login__brand {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.river-login__wordmark {
  display: block;
  width: clamp(180px, 20vw, 280px);
  height: auto;
  flex: 0 1 auto;
  filter: invert(1);
  mix-blend-mode: screen;
}

.river-login__brand-suffix {
  color: #f1d99a;
  font-size: 17px;
  font-weight: 600;
  letter-spacing: 0.08em;
  white-space: nowrap;
}

.river-login__visual-copy {
  position: relative;
  z-index: 2;
  padding: 0 0 4px;
  color: #f5e4ba;

  p {
    margin: 0 0 8px;
    font-size: clamp(22px, 2.4vw, 32px);
    font-weight: 600;
    letter-spacing: 0.08em;
  }

  span:last-child {
    color: rgb(245 228 186 / 76%);
    font-size: 14px;
    letter-spacing: 0.2em;
  }
}

.river-login__visual-rule {
  display: block;
  width: 58px;
  height: 2px;
  margin-bottom: 18px;
  background: #b98550;
}

.river-login__main {
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: clamp(28px, 5vw, 76px);
  background:
    radial-gradient(ellipse at 100% 0%, rgb(143 32 36 / 38%) 0%, transparent 42%),
    linear-gradient(155deg, #3b101b 0%, #19090d 76%);
}

.river-login__brand--compact {
  display: none;
}

.river-login__store {
  display: flex;
  width: min(100%, 430px);
  align-items: baseline;
  gap: 12px;
  margin-bottom: 18px;
  color: #f1d99a;

  span {
    color: rgb(241 217 154 / 72%);
    font-size: 13px;
    letter-spacing: 0.08em;
  }

  strong {
    font-size: 16px;
    font-weight: 600;
  }
}

.river-login :deep(.river-login-form-panel) {
  width: min(100%, 430px);
  margin: 0;
  padding: clamp(24px, 3vw, 38px);
  border: 1px solid rgb(185 133 80 / 50%);
  border-radius: 18px;
  color: #2f211e;
  background: #f5efe5;
  box-shadow: 0 24px 70px rgb(8 2 4 / 28%);
}

.river-login :deep(.river-login-form-panel .el-form-item) {
  margin-bottom: 17px;
}

.river-login :deep(.river-login-form-panel .el-form-item__error) {
  position: static;
  width: 100%;
  margin-top: 6px;
  line-height: 1.4;
}

.river-login :deep(.river-login-form-panel .el-form-item__label) {
  height: auto;
  padding: 0 0 7px;
  color: #51413b;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.4;
}

.river-login :deep(.river-login-form-panel .el-input__wrapper) {
  min-height: 48px;
  border-radius: 10px;
  background: #fffdf8;
  box-shadow: 0 0 0 1px #d8c7b2 inset;
  transition: box-shadow 160ms ease, background-color 160ms ease;
}

.river-login :deep(.river-login-form-panel .el-input__wrapper:hover) {
  box-shadow: 0 0 0 1px #b98550 inset;
}

.river-login :deep(.river-login-form-panel .el-input__wrapper.is-focus) {
  outline: 3px solid rgb(185 133 80 / 48%);
  outline-offset: 2px;
  box-shadow: 0 0 0 1px #8f2024 inset;
}

.river-login :deep(.river-login-form-panel .el-input__inner) {
  color: #2f211e;
}

.river-login :deep(.river-login-form-panel .el-checkbox) {
  min-height: 44px;
  color: #51413b;
}

.river-login :deep(.river-login-form-panel .el-checkbox__input.is-focus .el-checkbox__inner) {
  outline: 3px solid rgb(185 133 80 / 48%);
  outline-offset: 2px;
}

.river-login :deep(.river-login-form-panel .el-button--primary) {
  min-height: 48px;
  border-color: #4b101e;
  border-radius: 10px;
  color: #fff8ea;
  background: #4b101e;
  transition: background-color 160ms ease, transform 160ms ease, box-shadow 160ms ease;
}

.river-login :deep(.river-login-form-panel .el-button--primary:hover) {
  border-color: #6a1728;
  background: #6a1728;
  box-shadow: 0 8px 18px rgb(75 16 30 / 20%);
}

.river-login :deep(.river-login-form-panel .el-button--primary:active) {
  transform: translateY(1px);
}

.river-login :deep(.river-login-form-panel .el-button--primary:focus-visible) {
  outline: 3px solid #b98550;
  outline-offset: 3px;
}

.river-login :deep(.river-login-title) {
  margin: 0 0 10px;
  color: #30151b;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

@media (max-width: 980px) {
  .river-login {
    grid-template-columns: minmax(0, 1fr);
  }

  .river-login__visual {
    display: none;
  }

  .river-login__main {
    min-height: 100vh;
    min-height: 100dvh;
    padding: 30px 24px;
  }

  .river-login__brand--compact {
    display: flex;
    width: min(100%, 430px);
    margin-bottom: 34px;
  }

  .river-login__brand--compact .river-login__wordmark {
    width: clamp(170px, 30vw, 240px);
  }
}

@media (max-width: 540px) {
  .river-login__main {
    justify-content: flex-start;
    padding: 28px 16px 36px;
  }

  .river-login__brand--compact {
    gap: 10px;
    margin: 10px 0 38px;
  }

  .river-login__brand--compact .river-login__wordmark {
    width: min(54vw, 190px);
  }

  .river-login__brand-suffix {
    font-size: 14px;
  }

  .river-login__store {
    gap: 9px;
    margin-bottom: 14px;
  }

  .river-login__store strong {
    font-size: 15px;
  }

  .river-login :deep(.river-login-form-panel) {
    padding: 24px 20px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .river-login :deep(.river-login-form-panel *) {
    transition-duration: 0.01ms !important;
  }
}
</style>
