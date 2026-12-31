# 青禾记账 · Android

离线记录日常收支，按月查看结余、分类和趋势。账本和照片保存在手机上，无需注册。支持 Android 10 及以上。

[下载 2.0.1 正式版 APK](https://github.com/fengshaw1/Qinghe-Ledger-Mobile/releases/download/v2.0.1/Qinghe-Ledger-Mobile-2.0.1.apk) · [SHA-256 校验文件](https://github.com/fengshaw1/Qinghe-Ledger-Mobile/releases/download/v2.0.1/Qinghe-Ledger-Mobile-2.0.1.apk.sha256) · [发布说明](https://github.com/fengshaw1/Qinghe-Ledger-Mobile/releases/tag/v2.0.1) · [手机版主页](https://fengshaw1.github.io/Qinghe-Ledger-Mobile/) · [电脑版](https://fengshaw1.github.io/Qinghe-Ledger-Desktop/)

## 功能

- **账单**：按月查看收支和结余，搜索备注，按日期、类型、分类、标签和图片筛选；支持隐藏金额。
- **录入**：底部「＋」快速记一笔，可选日期、分类、标签、照片和备注；账单可编辑、删除和撤销。
- **日历与统计**：按日补记，查看热力图、分类占比、收支趋势和标签明细。
- **备份与恢复**：完整 ZIP 备份包含图片，CSV 仅导出表格；导入按账单 ID 去重。
- **我的**：管理分类和标签，切换主题与深色模式。
- **电脑连接**：同一局域网内扫码或粘贴配对码，电脑可按授权只读查看账单、统计和图片数量。默认开启「切到后台后继续共享」，手机切到后台或锁屏后通过常驻通知保持连接并支持一键断开；关闭后仅在应用前台共享。

| 账单首页 | 快速录入 | 按日补记 | 支出热力图 |
| --- | --- | --- | --- |
| ![账单首页](docs/native-v2/saved.png) | ![录入支出](docs/native-v2/entry.png) | ![日历](docs/native-v2/calendar.png) | ![统计](docs/native-v2/stats.png) |

截图使用模拟数据。可在[手机版主页](https://fengshaw1.github.io/Qinghe-Ledger-Mobile/#native)查看大图。

## 安装与升级

- 下载 APK 后直接安装，适用于 Android 10 及以上。
- 升级前请先在「我的 → 完整备份 ZIP」保存账本。2.0 沿用 1.1.1 起的包名和正式签名，可从 1.1.1 起的正式版直接覆盖安装。
- 如果提示签名不匹配，请停止安装并保留原应用和账本；卸载会清除本地账本。
- 使用 1.1.0 或更早版本时，请先把备份保存到卸载后仍可访问的位置，确认可恢复后再卸载旧版、安装 2.0 并导入。
- 2.0 试用版（`cn.qinghe.ledger.v2preview`）可与正式版并存，数据相互独立。

## 构建和测试

需要 JDK 17、Android SDK Platform 35、Build Tools 34.0.0，以及 JAVA_HOME 与 ANDROID_HOME。项目使用 Gradle 8.9、Android Gradle Plugin 8.7.3、Kotlin 2.0.21 和 Compose BOM 2024.09.03。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File build.ps1 -Check
```

使用本地 Gradle 时可追加 `-Gradle <gradle.bat> -OfflineRepo tooling/m2 -Offline`。输出为 `build/preview/Qinghe-Ledger-Mobile-2.0-preview.apk` 及同名 `.sha256`。预览版使用本机测试证书，正式版使用正式密钥签名，仓库不包含签名信息。

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1
```

独立回归需要 Java 17；追加 `-Link` 可运行局域网只读协议回环测试，需 Node.js 与 ws 8.18.3。

## 维护入口

单一 app 模块，代码在 `app/src/main/java/cn/qinghe/ledger`。

| 文件 | 职责 |
| --- | --- |
| MainActivity.kt、Components.kt | 系统文件、相机和扫码结果，窗口、主题、弹窗及导航 |
| BookModel.kt、Models.kt | 状态、串行后台读写、分页请求校验、草稿和整分金额 |
| Book.kt、Editor.kt、Labels.kt | 账单、日历、录入、图片、分类标签 |
| Statistics.kt、SettingsPage.kt | 图表、备份、授权与电脑连接 |
| BookDb.java、Ledger.java | SQLite 版本 2、历史数据迁移、校验与聚合 |
| Transfers.java、Archive.java、Backup.java、ExchangeProvider.java | 图片处理、ZIP、CSV 和按 URI 授权分享 |
| QingheApp.kt、DeskRuntime.kt、DeskSessionService.kt | 进程级运行时、后台共享开关、前台服务与常驻通知 |
| AndroidDesk.java、DeskLink.java、DeskProtocol.java、DesktopReads.java、ScanActivity.java | 设备密钥、扫码与局域网只读协议 |

第三方许可随 assets 打包，Lucide 图标以 Android 矢量资源提供。app/libs 下旧版 Kotlin 标准库和注解仅供独立 Java 测试使用，Android 构建由 Gradle 解析 Kotlin 运行库。
