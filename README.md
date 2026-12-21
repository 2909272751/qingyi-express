# 轻驿（QingYi Express）

清爽的快递聚合 Android 应用：**不用输入单号**，登录淘宝/菜鸟账号按手机号同步名下全部包裹与取件码，同时自动识别购物 App 通知与快递短信。原生 Java 实现，零第三方 UI 框架，APK 约 1.75 MB。

- 产物：`dist/qingyi-express-v1.0.0.apk`（正式签名，minSdk 23 / targetSdk 34，v1+v2 签名已验证）
- 包名：`com.qingyi.express`　版本：1.0.0

## 功能

### 1. 自动获取订单（无需输入单号）

| 渠道 | 接入方式 | 能拿到 |
| --- | --- | --- |
| **菜鸟 / 淘宝**（主） | 应用内嵌官方登录页（支持扫码、账号密码、短信验证码、滑块验证），登录后自动检测 `unb` 并同步 | 名下全部包裹、驿站、取件码、商品标题 |
| **丰巢快递柜** | 手机号 + 短信验证码登录（RSA PKCS1 签名），自动查在柜件 | 在柜包裹、真实取件码、柜机与格口 |
| **小米快递** | 手机「小米账号 / 米家」App 扫码授权（不输密码、不影响手机登录）→ 按手机号聚合查询 | 包裹列表、轨迹、取件码、驿站、快递图标 |
| **京东** | 应用内加载电脑版登录页（京东 App 扫码 / 账号密码 / 短信，不会挤掉手机端登录）→ 从「我的订单」提取 | 运单号、快递公司、状态、取件码、商品名与商品图 |
| **拼多多** | 用手机拼多多 App 扫码登录（电脑 UA 登录页的「扫码登录」，不会挤掉手机 App 登录）→ 读取订单页内嵌 JSON + 拼多多驿站接口 | 运单号、快递公司、状态、驿站取件码、商品名与商品图 |
| **抖音** | 抖音 App 物流通知自动入库；渠道页可一键跳转抖音订单页，或复制物流文本后「粘贴抖音物流文本」识别 | 运单号、取件码、驿站、物流描述 |
| **短信 / 通知监听** | 系统权限自动捕获 | 顺丰、中通、圆通、申通、韵达、极兔、EMS 等所有快递短信与购物 App 物流通知 |
| **手动兜底** | 首页输入框 / 分享入口 | 单号或整段短信文本；`DEMO…` 为演示单号 |


### 2. 包裹管理

- 待取件按驿站汇总（取件码排序、驿站电话一键拨打、营业时间、`needSms`/柜机无码降级提示）
- 商品缩略图：列表与详情显示商品图片（菜鸟、京东、拼多多返回的商品图；小米用快递图标），无图时回退承运商首字标
- 在途 / 派送中 / 已签收 / 异常 分类，星标、备注、归档、删除（菜鸟同步来的包裹删除后不再自动拉回）
- 详情页：状态卡、物流时间线（按天分组、最新节点高亮、地点）、单号/取件码复制、联系快递、官网查询
- 数据源：**快递100 企业版 → 快递鸟 → 快递100 公共源** 三级自动兜底，覆盖 41 家承运商；演示单号走本地演示数据

### 3. 提醒与后台

- 状态变化（揽收 / 派送 / 到站待取 / 签收 / 异常）写入「状态提醒」页并发送系统通知；到站取件为高优先级通知且标题带取件码
- 打开软件自动同步：每次回到前台且距上次同步超过 5 分钟时，后台静默同步所有已登录渠道（无需手动点）
- 定时自动刷新（AlarmManager，10–240 分钟可选，默认 30 分钟），开机自动恢复
- 登录态持久化：各渠道登录一次后长期复用，仅登录失效时需重新登录
- 深色模式、状态栏/手势条适配

### 4. 设置

- 菜鸟/淘宝账号登录状态、通知使用权、自动识别通知/短信开关
- 提醒开关（状态提醒、到站取件、运输/派送、签收）
- 定时刷新与间隔、快递100 公共源开关
- 快递100 企业版（授权 Key + Customer）、快递鸟（EBusinessID + ApiKey）密钥配置
- 深色模式、版本与隐私说明

## 安装与使用

1. 把 `dist/qingyi-express-v1.0.0.apk` 传到手机安装（允许安装未知来源应用）。
2. 首次启动按提示允许**通知**与**短信**权限。
3. 首页点「① 登录菜鸟/淘宝」→ 在内置页面用手机淘宝扫码或账号密码登录 → 点底部「我已完成登录，校验并同步」→ 自动同步名下全部包裹与取件码。
4. 点「② 通知使用权」→ 在系统列表里打开「轻驿」→ 购物 App 的物流通知开始自动入库。
5. 之后无需任何输入；可随时在首页点「再次同步」手动刷新。

> 说明：菜鸟裹裹没有面向个人的开放接口，轻驿通过你登录的淘宝/菜鸟账号调用其 H5 接口（与菜鸟「我的快递」同源）。京东自营、部分拼多多直营件不进菜鸟，但会被通知监听/短信自动捕获。所有 Cookie、包裹、提醒只保存在本机 App 私有目录，不上传任何服务器。

## 构建

```powershell
# 在项目目录执行（release 签名使用 keystore/qingyi-release.jks）
powershell -NoProfile -ExecutionPolicy Bypass -File .\build_release.ps1
# 调试包
powershell -NoProfile -ExecutionPolicy Bypass -File .\build_release.ps1 -Debug
```

脚本会按环境变量（`JAVA_HOME`、`ANDROID_HOME`）或常见安装位置自动定位 JDK 17、Android SDK、Gradle 8.9；产物输出到 `dist\`。

### 核心自测（桌面 JVM，无需设备）

```powershell
# 编译 core + tests 后运行；--online 会额外请求快递100 公共源/菜鸟接口
$out = ".scratch\testclasses"
New-Item -ItemType Directory -Force $out | Out-Null
$src = (Get-ChildItem app\src\main\java\com\qingyi\express\core -Filter *.java) + (Get-ChildItem tests -Filter *.java)
& "$env:JAVA_HOME\bin\javac.exe" -encoding UTF-8 -nowarn -d $out $src.FullName
& "$env:JAVA_HOME\bin\java.exe" -Dfile.encoding=UTF-8 -cp $out com.qingyi.express.tests.CoreSelfTest --online
```

当前结果：`CoreSelfTest PASS, checks=208`（含模拟菜鸟网关端到端、丰巢/小米离线路径、京东/拼多多订单页解析、渠道合并入库）。其中包含本地模拟菜鸟网关的端到端测试（真实 HTTP + 签名校验 + TOKEN_EMPTY 重签 + 分页 + PDS 取件码 + 驿站直投补件 + Store 入库/提醒）。

### 测试钩子（仅 debug 构建）

`app/src/debug/` 里的 `DebugGatewayHook` 与 `src/debug/AndroidManifest.xml`（允许明文 HTTP）只进入 debug 包，用于把同步请求指向宿主机上的模拟网关：

```powershell
# 1) 宿主机启动模拟菜鸟网关（打印端口）
& "$env:JAVA_HOME\bin\java.exe" -cp .scratch\testclasses com.qingyi.express.tests.MockGatewayMain
# 2) 构建并安装 debug 包
powershell -NoProfile -ExecutionPolicy Bypass -File .\build_release.ps1 -Debug
adb install -r dist\qingyi-express-v1.0.0-debug.apk
# 3) 带测试参数启动（模拟器内 10.0.2.2 指向宿主机）
adb shell am start -n com.qingyi.express/.MainActivity --es debug_gateway "http://10.0.2.2:<端口>" --es debug_cookie_parts "2200000001,mockcookie2"
```

正式 release 包不包含 `DebugGatewayHook`，且 `usesCleartextTraffic=false`。

## 目录结构

```
轻驿/
├─ app/
│  ├─ build.gradle / src/main/AndroidManifest.xml
│  └─ src/main/
│     ├─ java/com/qingyi/express/
│     │  ├─ QingYiApp.java          应用单例：Store、线程池、通知通道、同步/捕获调度
│     │  ├─ MainActivity.java       单 Activity 视图栈（首页/详情/提醒/设置/登录）
│     │  ├─ core/                   纯 Java 核心（可桌面 JVM 单测）
│     │  │  ├─ Json / Base64Codec   零依赖 JSON 与 Base64
│     │  │  ├─ Model / Carriers     数据模型、41 家承运商目录
│     │  │  ├─ StatusMapper         状态归一化（文本推断、快递100/快递鸟/菜鸟映射、冲突仲裁）
│     │  │  ├─ Mtop / CainiaoClient 淘宝/菜鸟 H5 mtop 客户端（签名、token 重试、包裹+取件码）
│     │  │  ├─ TrackProviders       快递100 企业版/快递鸟/公共源/演示数据
│     │  │  ├─ Detector             单号识别（本地前缀号段 + 快递100 自动识别）
│     │  │  ├─ TrackAggregator      多数据源聚合与兜底
│     │  │  ├─ TextParser           短信/通知文本解析（单号、取件码、驿站、快递员、商品）
│     │  │  └─ Store                本地 JSON 持久化、状态变化提醒
│     │  ├─ capture/                通知监听、短信接收
│     │  ├─ refresh/                定时刷新（AlarmManager）、开机恢复
│     │  ├─ notify/                 系统通知
│     │  └─ ui/                     HomePage / DetailPage / AlertsPage / SettingsPage / LoginPage
│     └─ res/                       主题、矢量图标（30 个）、启动图标
├─ tests/CoreSelfTest.java          107 项自测（含在线）
├─ keystore/qingyi-release.jks      发布签名（密码见 signing.properties）
├─ build_release.ps1                一键构建
├─ dist/qingyi-express-v1.0.0.apk   发布产物
└─ docs/                            设计、数据源调研、验证记录、screenshots/ 截图
```

## 文档

- [docs/数据源与自动识别调研.md](docs/数据源与自动识别调研.md) — 菜鸟接口、mtop 签名、通知/短信捕获可行性
- [docs/设计说明.md](docs/设计说明.md) — 架构、数据流、状态机、持久化、提醒
- [docs/验证记录.md](docs/验证记录.md) — JVM 自测、模拟器端到端验收、已知限制
