# 管理端富文本浏览器回归

在管理端目录执行。依赖使用项目锁文件安装。测试使用本地 Chromium 和合成表单，不登录、不上传，也不连接业务服务。可通过 `RIVER_CHROME_BIN` 指定 Chromium 可执行文件。

```sh
VITE_BASE_PATH=/ node node_modules/vite/bin/vite.js build --mode prod --config tests/browser/rich-text.vite.config.ts
python3 tests/browser/run-rich-text.py
```

测试挂载项目 Editor5 组件及设计器注册的 FcEditor，覆盖初始值、编辑、粘贴、保存回填、禁用态、旧版初始化契约和媒体属性。测试输出仅含合成用例结果与解析模块名。
