# NekoFiles

基于 [Amaze File Manager](https://github.com/TeamAmaze/AmazeFileManager) 扩展的 Android 文件管理器（个人自用版本），保留 GPL-3.0-or-later 许可证。

- 应用 ID：`com.neko.files`（debug 构建为 `com.neko.files.debug`）
- 显示名：NekoFiles
- 当前版本：`1.0.0`（versionCode 29）

## 功能特性

**浏览与管理**
- 多标签、多窗口（独立任务窗口，可切换）、列表/网格视图、双指缩放切换视图
- 双面板文件管理：左右独立浏览、跨面板复制/移动/删除、防递归校验
- 快捷入口自定义图标库：从图片导入或文字/表情生成图标，仅存应用私有目录
- 隐藏文件开关、属性与文件夹大小分布、重名冲突处理、进度与取消

**存储来源**
- 本地 / SD 卡 / OTG、Root、Shizuku/Sui 特权访问（AUTO 顺序 Shizuku → Root → SAF 降级）、FTP/FTPS、SFTP、SMB、WebDAV

**查看与编辑**
- 内置图片查看器（缩放、滑动切图、旋转）、音视频播放器、PDF 查看器（PdfRenderer）
- 音视频分离：长按视频或播放器顶栏一键提取音频（MP3）、无损提取无声视频（MP4）或同时分离
- 文本/代码编辑器：行号、语法高亮（Kotlin/Java/XML/JSON/Markdown）、查找替换
- 压缩包内置浏览与解压、数据库查看器、APK 包信息与权限查看

**压缩**
- ZIP / TAR / TAR.GZ / TAR.BZ2 / TAR.XZ 压缩，压缩级别可选
- ZIP 支持 AES-256 加密与分卷（5–200 MB）

**搜索**
- 即时搜索（防抖）、文件名/内容、类型/大小/日期/正则/大小写/全字筛选、结果高亮
- 可选后台索引（默认关闭）、索引管理、批量操作

**工具**
- 存储分析：目录占用、大文件 Top 200、可操作（打开/重命名/复制/移动/删除/分享/属性）、页内搜索
- 清理建议：临时文件、缓存目录、重复文件（SHA-256 分组保留最靠近根目录的一份）、安装包残留、空文件夹
- 保险箱：PBKDF2-HMAC-SHA256（12 万次）+ AES-256-GCM 加密，密文仅存应用私有目录
- 局域网传文件：内置 HTTP 服务 + 二维码扫码/发现
- 应用管理：APK 导出/卸载、XAPK/APKS/APKM 解析与分包安装
- 默认打开应用按 7 类文件类别分别记忆（视频/音频/图片/文档/压缩包/安装包/其他），全局生效
- 日志系统：内存缓冲 + 5 MB 轮转、写入前脱敏凭据、查看/复制/导出 TXT/清空

**界面**
- 现代换肤（Material 3 风格）、明/暗/纯黑主题、抽屉头部与设置页卡片重做
- 五套语言同步：英、简中、通用中文、港繁、台繁

## 构建

环境：JDK 21、Android SDK（compileSdk 36）、Gradle 8.14.5。

```bash
# 调试包（产物在 app/build/outputs/apk/fdroid/debug/）
./gradlew :app:assembleFdroidDebug

# 单元测试
./gradlew :app:testFdroidDebugUnitTest
```

离线构建可使用 `-I ../gradle-mirror-init.gradle --offline`（仓库镜像初始化脚本，不在本仓库内）。

## 许可证与致谢

本项目基于 [Amaze File Manager](https://github.com/TeamAmaze/AmazeFileManager) 修改而来，遵循 **GNU General Public License v3.0 or later**（见 `LICENSE.txt`）。原项目版权归 Amaze File Manager 作者及贡献者所有；上游原始 README 保留在 `README.amaze.md`，修改说明见 `NOTICE`。
