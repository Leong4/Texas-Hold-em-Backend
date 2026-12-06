# 上水RIVER 素材来源

`original-wordmark.png` 是店主原始字标的无损 PNG 灰度编码运行文件（6000×1800，73645 bytes），默认 CSS 滤镜显示，不缩放、不重绘字形。按 RGBA 解码后的每个像素字节与原字标完全一致，SHA256 为 `328574cd2b773b711401aea974a9b43042a1095ed206ba30dc086c8770f200cf`；店主原始字节文件保存在 `../../../docs/audit/20261026_miniapp_quality/original-wordmark-before.png`，先前 174689-byte 运行编码保留在本次变更前 Git 历史。换客户字标可在 `config/brand-theme.js` 配置资产和滤镜；彩色透明字标通常设 filter/blend 为 none/normal。

## 2026-10-22 展示组件贴图

店主确认提示词与 HTML 方向并授权生图后生成；仍为暂存稿，未晋升正式成品或长期品牌规范。

- `riverbank.jpg`：新铜版蚀刻落日河岸的编码副本，900×600，JPEG 质量65，113200 bytes。H5使用 `static/h5/riverbank.png` 原PNG（1536×1024，2502843 bytes）；微信构建排除 static/h5。
- `table-texture.jpg`：深酒红、边缘轻纹理、中心安静的桌面底纹，256×256，JPEG质量60，5825 bytes。默认45%透明度；座位号、字标、状态与边框都是独立组件，未烘焙进图片。
- 提示词、原PNG、编码副本和截图完整保留在店主暂存数据库 `20261022_上水RIVER_小程序贴图组件_预览_v01`。原始图未被编码副本覆盖。
- 旧2026-10-13背景仍在Git历史和原暂存目录，新运行资源取代旧路径不等于删去旧素材。

生成约束：深酒红/落日红橙/铜金；无文字、字标、数字、二维码、人物、商品、筹码或扑克牌。字标继续使用店主原图。

资源哈希及验证见 `docs/audit/20261022_brand_theme/verification.json`。实际微信构建后仍须运行 `scripts/check-miniapp-size.cjs`，文件预算检查不代替上传或真机验收。
