# 书页 · AU 文学阅读器

基于原生 Android WebView 的轻量阅读应用，默认打开 `https://shu9999.com/`。

## 功能

- 网站浏览：保留站点登录状态、浏览历史与常规链接跳转。
- 一键回首页：始终回到 AU 文学站首页。
- 下载当前小说：选择站点书源后，以最多 3 路并发抓取章节，逐章保存断点；可暂停后从底栏按钮或书架继续，跳过已成功章节并重试失败/中断章节，最终 TXT 始终按原章节顺序组装。
- TXT 命名：`小说名_作者.txt`；重名时追加序号。文件头按小说名、作者、简介、总章数排列，再开始章节正文。
- 阅读模式：从章节页提取正文，去掉网页导航、推广和阅读状态尾行；支持调节字号、日间 / 夜间 / 护眼纸色、章节书签、上一章/下一章，当前书源显示在章节名上方；过长章标题以跑马灯滚动显示。
- 阅读进度：沿用网页和阅读模式的系统细滚动条；从右侧滑块拖动可跳转，触摸会接管正在进行的惯性滚动。
- 阅读工具：顶栏“网页”和“工具”按钮并排显示，“工具”位于右侧；展开时 A−、A+、主题与书签横向显示在“工具”左侧，并隐藏网页按钮和章标题；收起后恢复网页与标题。
- 书架：查看下载的 TXT 与已收藏章节；TXT 以分页方式阅读，长按下载或书签条目可确认后删除。
- 来源标识：顶部及阅读页名称跟随当前书源变化；镜像章节缺少站点 Logo 时按章节网址识别。
- 自动续读：下次启动时恢复上次浏览的站内页面。

## 构建环境

本工程使用系统 Android SDK API 23 编译，`minSdkVersion=23`、`targetSdkVersion=28`。项目没有 Gradle 依赖；`build.sh` 使用 `javac`、独立 D8/R8、AAPT、zipalign 与 apksigner 打包。构建机需要 Java、Android SDK platform 23、Android build-tools、`jar` 和 `keytool`；仅当 `/tmp/shupage-build-tools/r8-8.3.37.jar` 缺失时才需要 `curl` 下载 R8 8.3.37。

```sh
bash build.sh
```

生成的 APK 位于 `build/ShuPage.apk`。当 `/sdcard/Download/DSH-Go` 存在时，脚本会额外复制到 `Download/DSH-Go/ShuPage/ShuPage.apk`；其他环境可通过 `SHUPAGE_DELIVERY_DIR` 指定复制目录。构建脚本会生成本机签名密钥 `build/shupage.keystore`；保留该密钥可用同一签名制作后续更新。它是本地测试签名，不是 Play 发布签名。

## 回归测试

回归测试使用 Node.js/npm，不参与 APK 构建。安装锁定依赖并运行：

```sh
npm ci --no-bin-links
npm test
```

覆盖实际注入的 ES5 下载脚本、三路并发与暂停恢复、断点文件系统读写和顺序导出、书源识别及原生阅读滚动交互契约。Android/Chromium 真机网络与触摸行为仍需在设备上确认。

## 目录

- `app/src/main/AndroidManifest.xml`：权限与启动入口。
- `app/src/main/java/com/shu9999/reader/MainActivity.java`：WebView、阅读器、书架与章节下载。
- `app/src/main/res/`：应用主题和启动图标。
- `app/src/main/java/com/shu9999/reader/`：包含滚动条手势、原生动作图标和书源识别辅助类。
- `build.sh`：独立 SDK 工具构建脚本。

## 交付

- 工作日志：`WORK_LOG.md`。
- 本次 GitHub 上传用源码包位于 `/sdcard/Download/DSH-Go/ShuPage/ShuPage-source.zip`；包含应用源码、下载脚本 / 断点 / 书源识别 / 滚动条及集成测试、npm 锁定文件、README、构建脚本、`.gitignore` 和工作日志，不包含 `node_modules/`、APK、`build/` 或签名密钥。
- APK：`/sdcard/Download/DSH-Go/ShuPage/ShuPage.apk`。

## 下载说明

下载从所选书源的 `book_data.chapter_list` 读取章节链接，最多同时请求 3 章，单章请求最多等待 20 秒。每章结果原子保存到应用私有目录；暂停或应用退出后，已成功章节保留，恢复时跳过已完成项、重试失败和中断项。TXT 开头依次写小说名、作者、简介、总章节数，正文按原章节顺序写入；未成功章节会标注缺失或抓取失败，下载任务仍可从底栏按钮或书架继续。
