# Geekgram 工程状态

当前交付：v13（output/Geekgram-13.2.7-arm64-v13.apk）
versionCode 73149 / versionName 13.2.7 / 包名 com.geekrem.messenger
签名 SHA256 d221217b…526fd4（v2 起未变，可覆盖安装）

## v13 修复（用户反馈两条 + 上一轮未完成的收尾）

### 1. 内置内核启动不了 / 面板打开白屏
- **根因 A（内核）**：v11 把 `useLegacyPackaging` 改成 false（原生库不压缩、直接从 APK 映射），
  启动崩溃是修好了，但 nativeLibraryDir 里就没有真实文件了 —— 内核是要 exec 的独立可执行文件，
  映射进来的 .so 没有执行权限，所以「内核启动不了 / 内核没解出来」。
- **根因 B（面板）**：面板整页是网页渲染，网络一断就一片白；拉订阅那步被掐（connection abort）。
- 修复：
  - `useLegacyPackaging` 改回 true（内核要被解压成可执行文件）；
  - `ClashCoreManager` 重写：订阅下载接 DoH 兜底（GeekgramNet）、本地缓存兜底（刷新失败用旧缓存照跑）、
    内核二进制多路径查找、日志落 core.log 并在面板里可看；
  - 订阅支持离线导入：节点链接（ss/vmess/vless/trojan/hysteria2）、整份 YAML、剪贴板一键（NodeLinkParser）；
  - 面板换成原生界面 `CorePanelActivity`（不再依赖网页），已补 AndroidManifest 注册（v8 闪退教训）。

### 2. 撤回消息在时间旁边显示「已删除」
- 新增 `GeekgramRevokeMarks`：撤回标记集合，持久化在全局设置（`geekgram_revoked_marks`），重启还在；
- `GeekgramRevokeCache.filterDeletable / filterForUi` 在拦下删除时打标记；
- `ChatActivity` 收到 messagesDeleted 后把保留下来的消息 `deleted` 状态清掉（否则不绘制），
  并排一次 UI 队列把删除流程后置的 `deleted=true` 再压回去；
- `ChatMessageCell` 在时间字符串前拼「已删除 」（红色/灰色时间样式不变），
  `drawTimeInternal` 对打了标记的消息照常绘制时间。

## v13 已验证
- aapt2 badging：versionCode 73149 / versionName 13.2.7 / arm64-v8a
- apksigner：SHA-256 d221217b…526fd4，与 v12 一致，可覆盖安装
- dex 实测含 `geekgram_revoked_marks`、`已删除`（classes3.dex）、`CorePanelActivity`（清单已注册）
- 包体 63MB（原生库恢复压缩，v12 是 121MB）
- 未在真机运行（沙箱无设备）：内核/面板/撤回标记都只做了静态验证

## v12 修复（继承）

### 1. 后台删了版本，App 仍弹「必须更新」
- **根因**：启动时 `checkOnStart()` 先读本地 `PREF_INFO` 缓存，缓存里的 `force/hasUpdate`
  是上一次的记录，直接拿去弹强制框；后台删版本不会通知手机，所以删了照样拦人。
  实测云端正返回 `hasUpdate:false`（最新 73109），手机还在弹 = 纯粹本地缓存。
- 修复：
  - 启动时缓存只用于横幅，强制更新必须等这次联网校验回来再弹；
  - 检查间隔 10 分钟 → 60 秒（重开 App 基本都会重新问一次）；
  - 云端返回 `hasUpdate=false` / 版本 <= 当前 → 清缓存 + 清 force 标记 + 关掉正在挡路的弹窗；
  - 缓存加时间戳 `PREF_INFO_AT`，超过 24h 或没有时间戳（旧版遗留）一律作废；
  - 强制弹窗加「重新检查」按钮。

### 2. 防撤回无效
- **根因**：撤回走 `updateDeleteMessages` → `markMessagesAsDeleted(dialogId=0, ...)`，
  而 `capture()` 里 `if (dialogId == 0) return;` 直接跳过 → 既没记录，消息也照删。
- 修复：
  - `capture()` 支持 dialogId=0（按 mid 全局查，uid 从行里取）；
  - 新增 `filterDeletable`：存储层把「对方发来的」(out=0) 消息从待删列表剔除，不删库；
  - 就地过滤 messages 列表，让调用方的删除通知也拿不到这些 id；
  - `ChatActivity` 收到 `messagesDeleted` 时再过滤一遍（`filterForUi`），界面上的消息原地保留；
  - 自己发的不受保护（out=1 照删），超过 300 条的大批量（清空记录）不拦。

## v12 已验证
- aapt2 badging：versionCode 73139 / versionName 13.2.6 / arm64-v8a
- 签名 SHA256 D2:21:21:7B…52:6F:D4，与 v11 一致
- 原生库 Stored（不压缩），libtmessages.49.so / libclashcore.so 都在
- dex 实测含 `geekgram_update_info_at`、「重新检查」等新串
- 云端实测：vc=73119 → hasUpdate=false；vc=73139 → hasUpdate=false

## v11 说明（继承）
- 原生库改「不压缩 + 直接从安装包映射」，绕开覆盖安装后解压副本不完整导致的启动崩
- 包体 121MB（库不压缩的代价）；后台最新版本号小于 73119，不会反向提示更新

## v10 修复（继承）
- 后台接口统一 `{code,data}`，客户端 parse 先取 data 层，否则 hasUpdate 恒 false
- 升级安装后（versionCode 变了）绕过检查间隔，立刻查一次
- 服务器地址固定 `https://geekgram-update.pages.dev`

## 构建注意（踩过的坑）
- NDK 27.2.12479018 的 build/ 目录缺失会导致 cmake 找不到 android.toolchain.cmake，
  从 work/ndk27c.zip 里解出 `android-ndk-r27c/build/*` 补回即可
- 必须用完整 JDK（jdk-17.0.21+9 Temurin），jdk17local 那份加密组件被裁，buildSrc 会挂
- 编 App 用 `:TMessagesProj_App:assembleAfatRelease`，全量 assemble 会撞 HockeyApp 的 google-services
- gradle 离线模式会缺 AGP 缓存，直接联网编

## Geekgram 测试版 v19（2026-11-21）
- 13.3.3-beta / 73209，包名 com.geekrem.messenger.beta，分支 geekgram-beta（提交 a4387a36）
- 修：登录页「用账号文件登录」看得见但点不动（v18 只抬了位置，没解决层级）
  根因：importAccountView 在 ScrollView 之前 addView，全屏 ScrollView 盖在其上，
       dispatchTouchEvent 从后往前命中 children，触摸全被 ScrollView 拿走
  改法：构造末尾（radialProgressView addView 之后）importAccountView.bringToFront()；
       setClickable/setFocusable(true)，GradientDrawable 圆角底+描边，文字用蓝色 BlueText4
  验证：apktool 解包 → smali_classes3/org/telegram/ui/wf0.smali（LoginActivity）
       14009 行 setClickable、15897 行 bringToFront（iget wf0->d:TextView 之后）
  APK：output/Geekgram-13.3.3-beta-73209.apk，签名 Geekrem 同前，可覆盖安装
- 构建环境恢复（本轮从「之前的文件」取回）：
  ws/geekrem-13、ws/home（SDK+gradle 缓存）；NDK 从 work/ndk27c.zip 解到
  ws/home/sdk/ndk/27.2.12479018（含 build/ 目录，cmake 3.22.1）
  gradle wrapper distributionUrl 指向 ws/gradle-8.13-bin.zip（需放在该路径）
  构建：JAVA_HOME=/opt/deepbot-toolchain/jdk-17.0.21+9 GRADLE_USER_HOME=ws/home
        ANDROID_SDK_ROOT=ws/home/sdk ./gradlew :TMessagesProj_App:assembleAfatRelease

## Geekgram 测试版 v20(2026-11-21)
- 13.3.4-beta / 73219(APP_VERSION_CODE=7321,输出码 *10+9),包名 com.geekrem.messenger.beta,分支 geekgram-beta
- 修1 账号数据导入无效:importUserConfig 原对所有标签调 nextText(),Android prefs 的 int/long/float/boolean
  是 <long name="x" value="0"/> 属性写法 -> END_TAG expected -> 整份解析中断、commit 未执行、一项未写(只写了 .dat)
  改:优先读 value 属性,string/set 才 nextText();<set> 支持 putStringSet;单项失败只 bad++ 不中断;commit 失败提示清数据重导
- 修2 内核端口冲突(7899/9090 bind address already in use):
  ClashApi.API_PORT 保留默认值 + apiPort 可写;ClashCoreManager 加 PORT_FILE("mixed.port")、mixedPort、
  activePort()/portFree()/pickPort()/killStaleCore()(读 /proc/<pid>/cmdline 含 libclashcore 才杀,防误杀)/
  preparePorts();启动前清残留 + 动态挑端口,writeConfig/probe/getStatus/applyPort 全走 activePort()
- 修3 UI 统一 Telegram 原生风格:新增 GeekgramUi.java(Theme 取色 / ActionBar 高 54dp+16sp 标题 / 圆角卡片 12dp /
  16dp 分节 / 蓝色文字按钮),AccountDataImport、AccountDataExport、CorePanel 三页重搭;LoginActivity 入口改文字按钮
- 重启按钮改真重启:AlarmManager(RTC, +800ms)+PendingIntent 拉 LaunchActivity -> finishAffinity()+killProcess
- 构建:NDK 27.2.12479018 缺 build/ 目录,从 /opt/deepbot-toolchain/android-sdk 补回(NDK 完整副本在那里)
- 编译命令同前;BUILD SUCCESSFUL 6m34s;APK 63251114 字节
- 验证:aapt2 badging versionCode 73219 / versionName 13.3.4-beta / arm64-v8a;apksigner 证书 SHA-256
  d221217b39893021519b4efdd7e56c859ac541e80f1629a848543e8286526fd4(与 v19 一致,可覆盖安装)
  dex 内字符串核对:账号配置已写入 / 已选 / 内核 / 订阅 / mixed.port / libclashcore / 先清除应用数据再导入 全部命中
- APK:output/Geekgram-13.3.4-beta-73219.apk + 安装说明

## Geekgram 测试版 v21(2026-11-21)
- 13.3.6-beta / 73239(APP_VERSION_CODE=7323),包名 com.geekrem.messenger.beta,分支 geekgram-beta
- 用户要求:登录页直接显示「用账号文件登录」即可,验证码那几页不用管
- 问题:旧入口是贴在 sizeNotifierFrameLayout 底部的悬浮 TextView(BOTTOM|CENTER,bottomMargin 28+键盘高),
  在代码页与该页文字重叠渲染成一团乱码,且与页面内容抢位置
- 改法:删掉悬浮 TextView 及其 onMeasure 抬升、bringToFront 逻辑;
  在 PhoneView 构造里(手机号输入框之后、同步联系人之前)加实体按钮 fileLoginButton
  (MATCH_PARENT × 48dp、圆角 10dp、windowBackgroundGray 底 + divider 描边、BlueText4 加粗文字)
  + 一行提示 fileLoginHint(「选手机导出的账号文件，直接恢复到已登录」);
  点击统一走新增的 openAccountFileImport();updateColors() 里同步刷新按钮配色(夜间模式不冒白底)
- 构建环境(本轮重建,ws/home 缓存为空):
  local.properties sdk.dir=/opt/deepbot-toolchain/android-sdk + ndk.dir=.../ndk/27.2.12479018(含 build/)
  JAVA_HOME=/opt/deepbot-toolchain/jdk-17.0.21+9 GRADLE_USER_HOME=ws/home
  ANDROID_SDK_ROOT=/opt/deepbot-toolchain/android-sdk ./gradlew :TMessagesProj_App:assembleAfatRelease
  BUILD SUCCESSFUL 17m03s
- 验证:aapt2 badging versionCode 73239 / versionName 13.3.6-beta / arm64-v8a;
  apksigner SHA-256 d221217b39893021519b4efdd7e56c859ac541e80f1629a848543e8286526fd4(同前,可覆盖安装);
  dex 内命中「用账号文件登录」「选手机导出的账号文件，直接恢复到已登录」「打不开导入界面」
- APK:output/Geekgram-13.3.6-beta-73239.apk + 安装说明
- 未在真机运行(沙箱无设备)

## Geekgram 正式版 13.3.6（2026-11-22，v22）
- 13.3.6 / versionCode 73249 / 包名 com.geekrem.messenger（正式通道，从 beta 线转正）
- 分支 master（geekgram-beta 已快进合并）；APK：output/Geekgram-13.3.6-73249.apk
- 1) 测试版转正式版：beta 线全部功能并入正式包；release 构建 DEBUG_VERSION=false → 云更新走 stable 通道
- 2) 登录账号无上限限制：
  - UserConfig.MAX_ACCOUNT_COUNT 4 → 20（数组/缓存槽位随之扩大）
  - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT 3 → MAX_ACCOUNT_COUNT，
    UserInfoActivity / MainTabsActivity / LogoutActivity 里
    `freeAccounts -= (MAX_ACCOUNT_COUNT - MAX_ACCOUNT_DEFAULT_COUNT)` 变成减 0 →
    普通账号不再卡 3 个、不再弹 LimitReachedBottomSheet
  - getMaxAccountCount() 固定返回 MAX_ACCOUNT_COUNT（不再是 premium?5:3）
  - javap 实测：MAX_ACCOUNT_COUNT=20 / MAX_ACCOUNT_DEFAULT_COUNT=20 / getMaxAccountCount bipush 20
- 3) 多账号启动优化（20 槽位后才需要）：ApplicationLoader 三个启动期循环
  （MessagesController/ConnectionsManager、ContactsController/DownloadController、网络变化广播）
  加 isClientActivated() 判断，空槽位不再提前实例化控制器
- 验证：aapt2 badging → com.geekrem.messenger / 73249 / 13.3.6 / arm64-v8a；
  apksigner SHA-256 d221217b…526fd4（与 13.2.7 正式版一致，可覆盖安装升级）；
  dex 内命中「用账号文件登录」「直接恢复到已登录」「选手机导出的账号文件」
- 未在真机运行（沙箱无设备）

## Geekgram 正式版 13.3.7（2026-11-22，v23 · 修应用名 + 启动闪退诊断）
- 13.3.7 / versionCode 73259 / 包名 com.geekrem.messenger（正式通道）
- APK：output/Geekgram-13.3.7-73259.apk

### 用户反馈（针对 13.3.6 / 73249）
1. 装完应用名还是「Geekgram 测试版」
2. 打开一两秒闪退

### 根因与改法
1) 应用名：切 beta 线时把 `TMessagesProj/src/main/res/values/strings.xml` 的
   `AppName` 改成了「Geekgram 测试版」，转正式版只改了 APP_PACKAGE，没改回来。
   → `AppName` 改回 `Geekgram`（清单 android:label="@string/AppName"，桌面/关于页同步生效）。
   核对：aapt2 badging → application-label:'Geekgram'，全工程 res 已无「测试版」字样。

2) 闪退：`ApplicationLoader.postInitApplication()` 在 `LaunchActivity.onCreate`
   里同步执行（原生库加载 + 全部账号槽位初始化），正是「点开后一两秒」这段。
   两个包 dex 体积只差几百字节、原生库完全一致，说明不是打包问题，是启动这段抛异常。
   → 新增 `GeekgramDiag`：未捕获异常 + 启动分阶段打点，写
     `Download/geekgram-startup-log.txt`（API29+ 走 MediaStore，低版本走公共下载目录），
     另一份写 app 外部私有目录；主线程崩溃时先落盘再交给原 handler。
   → `postInitApplication` 拆成 wrapper + `postInitApplicationInternal()`：
     整体 try/catch(Throwable)，失败先记录不再直接退出；
     两个账号循环内部逐项 try/catch（某个槽位失败只跳过该槽位）；
     initPushServices / MediaController / BillingController / 图标修正 /
     代理轮换初始化 / Clash 自动接管 / 内核自启 全部加保护并打点。
   → LaunchActivity 进入与 postInit 返回各打一个点，用于区分「挂在启动初始化」
     还是「挂在建界面」。

### 未改动
- 账号上限逻辑（MAX_ACCOUNT_COUNT=20、getMaxAccountCount、空槽位不建控制器）保持 13.3.6 的做法

### 验证
- BUILD SUCCESSFUL 8m40s（:TMessagesProj_App:assembleAfatRelease）
- aapt2：com.geekrem.messenger / 73259 / 13.3.7 / arm64-v8a / label=Geekgram
- apksigner：SHA-256 d221217b…526fd4（与 13.3.6 一致，可覆盖安装）
- dex 内命中 `geekgram-startup-log.txt`（诊断类已进包）
- 未在真机运行（沙箱无设备）

## Geekgram 正式版 13.3.8（2026-11-27，v24 · 启动闪退定位 v2 + 自动降级启动）
- 13.3.8 / versionCode 73269 / 包名 com.geekrem.messenger；APK：output/Geekgram-13.3.8-73269.apk
- 用户回传 13.3.7 的 geekgram-startup-log.txt（11-22 14:52）分析结论：
  1) 日志完整走完 onCreate → postInit 完成（账号 0~19 全部 ok，activated=0/3），
     但整份日志里没有「LaunchActivity.onCreate 进入」，也没有任何崩溃堆栈 →
     这份日志很可能被其它进程（组件沙箱/推送）覆盖，或那次进程不是从界面启动的，
     说明单文件日志不可靠，必须按进程拆文件。
  2) 日志停在 postInit 完成之后没有任何异常 → 要么是原生层崩溃（Java 抓不到），
     要么是主线程卡死被系统杀掉。
- 本轮改法：
  - GeekgramDiag 重写：主进程写 geekgram-startup-log.txt，其它进程写 geekgram-log-<进程名>.txt，
    不再互相覆盖；加心跳线程（前 20s 每 2s 一条），8s 未出界面 dump 主线程调用栈；
    新增 start_attempts 计数（LaunchActivity.onCreate +1，首帧绘制清零）。
  - 自动降级启动：上次没走进界面 → 本次 L1/L2/L3 逐级收窄
    （L1 关代理接管/内核自启/组件预热/推送/云更新/计费；L2 槽位收到前 5；L3 只处理槽位 0）。
  - LaunchActivity 全流程打点（displaySize / 当前账号 / 基类 onCreate / Theme×2 /
    setContentView / MainTabsActivity / handleIntent / onResume / 首帧 preDraw）。
- 验证：BUILD SUCCESSFUL 6m34s；aapt2 → com.geekrem.messenger / 73269 / 13.3.8 / label=Geekgram；
  apksigner SHA-256 d221217b…526fd4（可覆盖安装）；
  dex 实测命中 geekgram-log- / 安全模式 / 心跳 / 首帧已绘制 / LaunchActivity.onCreate 进入
- 仍未在真机运行（沙箱无设备）
- 已知未修：原生层 tgnet/Defines.h MAX_ACCOUNT_COUNT=5 与 Java 的 20 槽位不一致，
  连接实例索引 ≥5 会越界；账号数 ≤5 时不受影响。下轮若确认与槽位有关，
  同步把原生 MAX_ACCOUNT_COUNT 放开并全量重编原生库。

## Geekgram 正式版 13.3.9（2026-11-27，v25 · 启动闪退定位 v3）

- 13.3.9 / versionCode 73279 / 包名 com.geekrem.messenger；APK：output/Geekgram-13.3.9-73279.apk

### 用户回传 13.3.8 的日志（11-27 18:36:26）分析
```
18:36:26.150 diag installed ... version=13.3.8/73269 上次未走完启动=0
18:36:26.331 postInit 开始 → 26.868 postInit 完成（账号 0~19 全 ok，activated=0/3）
18:36:27.263 首帧已绘制（1.115s）
18:36:28.238 心跳 2s 主线程=RUNNABLE 界面就绪=true
18:36:29.379 Clash 自动接管 开始 → 完成
（之后什么都没有：没有 4s 心跳，也没有 1.5s 后该出现的「内置内核自启 开始」）
```
结论：启动初始化这关已经过了（界面 1.1s 出来、UI 线程正常），
断点在启动后约 3.1 秒、Clash 自动接管返回后 ~0.8 秒内。

### 上一版的设计缺陷（这轮修的就是它）
`markUiReady()` 在首帧回调里直接把 `start_attempts` 清零。
而这次崩溃发生在首帧之后 2 秒 → 计数永远清不到 0 → 下次启动还是 L0 → 再崩 →
安全模式一次都进不去。也就是说「自动降级启动」写了但没生效。

### 本轮改动
1. GeekgramDiag
   - `markUiReady()` 不再清零：只置 uiReady + `markStage`，等首帧后 20 秒（STABLE_WINDOW_MS）
     才清 `start_attempts`；中途挂了，下次启动就按 L1 跑。
   - 降级计数改成**每进程启动记一次**（install 里 +1），不再是每次 LaunchActivity.onCreate 都 +1
     （避免用户开合几次就被误判成崩溃）。
   - 新增 `markStage()`：每走一步都 `mark` + 写 prefs（KEY_LAST_STAGE）。
     原生崩溃 Java 抓不到堆栈，但下次启动第一行会打印「上次启动中断于：XXX」，
     配合心跳写入的 KEY_LAST_HB（进程最后一次心跳第几秒）能锁死断点。
   - 新增 `isProxyQuarantined / clearProxyQuarantine`：上次崩在「接管/代理/内核」这段，
     本次直接跳过自动接管（App 先能用），用户重新打开代理开关即解除。
   - 落盘加固：下载目录写失败不再静默（重开文件记录、下次重试），
     另写 `geekgram-state.txt`（一行：存活秒数/当前步骤/界面就绪）与主日志交叉验证
     —— 主日志停但 state 在更新 = 进程没死，只是主日志没写下去。
2. ApplicationLoader
   - Clash 自动接管 2500ms → 8000ms，内置内核自启 +1500ms → +4000ms（即 12s），
     全部改用 markStage，隔离时跳过并写日志。
   - 注意：接管/内核不再受 safeMode 控制，只受隔离控制（避免用户快速开合几次就丢了代理）。
3. ClashProxyHelper
   - applyAsync 探测前后、applyPort 应用代理前后加打点；
   - `setAutoEnabled(true)` 时解除隔离。
4. ConnectionsManager（发现的一处真隐患）
   - 原生 `tgnet/Defines.h MAX_ACCOUNT_COUNT=5`，`getInstance(5..19)` 全部映射到第 5 个实例；
     而 `setProxySettings` 按 Java 的 20 个槽位循环，等于对同一个原生实例连续十几次「断开重连」。
   - 改成只对原生真实存在的 5 个实例下发（`NATIVE_MAX_CONNECTION_INSTANCES`），
     5 以上的账号本来也是共用第 5 个实例，行为等价。
5. GeekgramUpdateChecker 加一条「云更新检查返回」打点，排除它。

### 验证
- BUILD SUCCESSFUL 7m30s（:TMessagesProj_App:assembleAfatRelease）
- 二次构建 compile/minify/package 全部 UP-TO-DATE（确认产物=当前源码）
- aapt2：com.geekrem.messenger / 73279 / 13.3.9
- apksigner：SHA-256 d221217b…526fd4（与 13.3.8 一致，可覆盖安装）
- dex 实测命中 `geekgram-state.txt`、`上次启动中断于：`、`代理探测 开始（本机 Clash）`、
  `应用代理设置 开始（127.0.0.1:`、`已隔离`
- 未在真机运行（沙箱无设备）

### 下轮待办
- 若日志显示仍断在「应用代理设置」→ 基本可确认是原生 tgnet 代理链路，
  下一步放开原生 MAX_ACCOUNT_COUNT 并全量重编原生库
- 若两个日志文件一起停在「启动稳定」→ 崩溃与启动无关，转查运行期

## Geekgram 13.3.10（2026-11-27，v23）
- 需求：把 13.3.6 那版 APP 源码覆盖回正式版，应用名去掉「测试版」
- 做法：源码退回 tag v13.3.6 (c64d72a) 基线
  - `git checkout c64d72a --` ApplicationLoader / ClashProxyHelper / GeekgramUpdateChecker /
    ConnectionsManager / LaunchActivity
  - 删除 13.3.8 引入的 `GeekgramDiag.java`（无残留引用）
  - 13.3.7~13.3.9 的启动诊断 / 安全模式 / 分进程日志全部撤掉
- 应用名：`strings.xml` AppName = `Geekgram`（桌面标签已无「测试版」）；
  `AccountDataExportActivity` 注释里的「测试版」一并清掉
- 版本：APP_VERSION_NAME=13.3.10 / APP_VERSION_CODE=7329 → versionCode 73299（> 13.3.9 的 73279，可覆盖升级）
- 包名 com.geekrem.messenger 不变；签名 SHA-256 d221217b…526fd4 与前几版一致
- 保留：账号上限 20（UserConfig.MAX_ACCOUNT_COUNT=20）、账号文件登录、内核面板、防撤回、翻译设置

### 验证
- BUILD SUCCESSFUL 13m49s（:TMessagesProj_App:assembleAfatRelease）
- aapt2：com.geekrem.messenger / 73299 / 13.3.10 / 61MB
- application-label: `Geekgram`
- apksigner：SHA-256 d221217b…526fd4
- dex 实测：`GeekgramDiag` / `geekgram-state.txt` / `上次启动中断于` 命中 0（诊断代码已清干净）；
  `geekgram_revoked_marks`、账号文件登录串仍在
- APK：output/Geekgram-13.3.10-73299.apk + 安装说明
- 未在真机运行（沙箱无设备）

## Geekgram 13.3.6 正式版（2026-12-04，v24）
- 需求：用户要「13.3.6-beta 那版」直接转正式版，其他代码全部不要动，只改应用名和包名
- 底版：`git checkout d193a61 -- .`（13.3.6-beta / 73239，用户手机上能正常运行的测试版源码）
- 只改两处：
  - `gradle.properties`：APP_PACKAGE `com.geekrem.messenger.beta` → `com.geekrem.messenger`；
    APP_VERSION_CODE 7323 → 7330（输出 73309）；APP_VERSION_NAME `13.3.6-beta` → `13.3.6`
  - `values/strings.xml`：AppName `Geekgram 测试版` → `Geekgram`
- 相对 13.3.10 退回的改动：账号槽位 20 → 4（e0513f8 未包含）、启动诊断/安全模式已无
- 构建：assembleAfatRelease，BUILD SUCCESSFUL 8m20s
- 验证：包名 com.geekrem.messenger / 73309 / 13.3.6 / label Geekgram / arm64-v8a；
  资源内「测试版」命中 0；dex 命中「用账号文件登录」、libclashcore；
  apksigner SHA-256 d221217b…526fd4（同前，可覆盖 13.3.10）
- 诊断判断：beta 与正式版同为 release+R8 构建，beta 能跑 → 崩溃原因不在 R8；
  差异只剩包名/旧安装数据/账号槽位，本版为对照实验：只换包名，槽位回到 4
- APK：output/Geekgram-13.3.6-73309.apk + 安装说明
- 未在真机运行（沙箱无设备）

## Geekgram 13.3.11（2026-12-04，v25 · 热重启 + 去掉导入说明）
- 需求：①能不能热重启 ②把导入文件那里的说明去掉
- 底版：13.3.6 正式版（73309）继续往上，未动 13.3.6 基线的其它逻辑
- 新增 `org.telegram.messenger.GeekgramRestart`
  - `hot(Activity)`：进程内重建界面栈（`FLAG_ACTIVITY_NEW_TASK|CLEAR_TASK` 重新拉 LaunchActivity），
    不退出进程、不重载账号；`GeekgramAccountImport.hasPending()` 为真时返回 false（导入未生效不能热重启）
  - `cold(Activity)`：原 killProcess + AlarmManager 拉起，延迟 800ms → 600ms
- `AccountDataImportActivity`
  - 删掉整个「说明」section（需要的文件/路径/成对存在那一段）
  - 「其他」区改为「热重启（不退出应用）」+「完整重启（重载账号数据）」；
    热重启返回 false 时提示「有一份导入还没生效，得完整重启一次」并走 cold
  - 导入完成仍走 cold（原生层只在进程启动时读账号文件，绕不过）
- `LoginActivity`：删掉 `fileLoginHint`（「选手机导出的账号文件，直接恢复到已登录」）及 updateColors 里的相关刷新
- 版本：APP_VERSION_NAME=13.3.11 / APP_VERSION_CODE=7331 → versionCode 73319（> 73309）
- 验证：BUILD SUCCESSFUL 6m20s；aapt2 → com.geekrem.messenger / 73319 / 13.3.11 / label Geekgram / arm64-v8a；
  apksigner SHA-256 d221217b…526fd4（同前，可覆盖安装）；
  dex 命中「热重启（不退出应用）」「完整重启（重载账号数据）」「有一份导入还没生效」，
  旧说明串（选账号数据文件导进来 / 选手机导出的账号文件，直接恢复到已登录）命中 0
- APK：output/Geekgram-13.3.11-73319.apk + 安装说明
- 未在真机运行（沙箱无设备）

## Geekgram 13.3.12（2026-12-04，v26 · 只留热重启）
- 需求：直接热重启，把冷重启（完整重启）去掉
- `AccountDataImportActivity`「其他」区
  - 删除「完整重启（重载账号数据）」按钮（`GeekgramRestart.cold` 的唯一 UI 入口）
  - 热重启按钮文案改为「热重启」；`hot()` 返回 false 时只弹提示
    「有一份导入还没生效，退出应用重新打开后才生效」，不再自动转 cold
- `GeekgramRestart.hot()` 的 javadoc 去掉「改走 cold」的说明；cold() 本体保留
  （仍被导入完成流程调用，见下）
- 保留：导入完成后自动重启一次（原生层只在进程启动时读账号文件，绕不过，
  属于导入流程的一部分，不是 UI 上的冷重启入口）
- 版本：APP_VERSION_NAME=13.3.12 / APP_VERSION_CODE=7332 → versionCode 73329（> 73319）
- 验证：BUILD SUCCESSFUL 9m18s（:TMessagesProj_App:assembleAfatRelease）
  - aapt2 → com.geekrem.messenger / 73329 / 13.3.12 / label Geekgram / arm64-v8a
  - apksigner SHA-256 d221217b…526fd4（同前，可覆盖安装）
  - dex 字符串实测：「热重启」1 处、「退出应用重新打开后才生效」1 处、
    「有一份导入还没生效」1 处；「完整重启」0 处（按钮确实已从包内消失）
- APK：output/Geekgram-13.3.12-73329.apk + 安装说明
- 未在真机运行（沙箱无设备）

## Geekgram 13.3.13（2026-12-04，v27 · 公告系统 + 每日 8 点心跳）
- 需求：①云更新网页里加公告系统，APP 显示公告 ②每天早上 8 点 APP 向云更新发心跳
- 后台（Cloudflare Pages `geekgram-update`，工程 `geekgram-cloud/`）升到 1.1.0：
  - 新增 `GET /api/v1/announce?app=&vc=`（按启用/时间窗/版本区间过滤，置顶优先）
  - 新增 `POST /api/v1/heartbeat`（记录版本/机型/系统/账号数/设备哈希，KV `hb:<hash>`，TTL 120 天）
  - 新增管理端 `/api/admin/announces`（GET/POST/DELETE）、`/api/admin/heartbeats`
  - 公告数据存在 app doc 的 `announcements[]`；字段 id/title/body/level/pinned/enabled/repeat/minVersionCode/maxVersionCode/startAt/endAt
  - 管理页加「版本发布 / 公告 / 心跳」三个标签；公告新建/编辑/删除、心跳统计与设备列表
- APP：
  - 新增 `GeekgramAnnounce`：启动拉公告，已读记录在 `geekgram_announce_read`；紧急级别不可关闭；`repeat=false` 只弹一次
  - 新增 `GeekgramHeartbeat` + `GeekgramHeartbeatReceiver`：`AlarmManager.setAndAllowWhileIdle` 每天 8:00（本地时间），
    开机由 `AppStartReceiver` 重排；启动时距上次 >6h 补报（`geekgram_heartbeat_last`）
  - 接线：Manifest 注册接收器、`LaunchActivity` 调公告、`ApplicationLoader` 调心跳、设置页加「公告」入口
  - 版本：APP_VERSION_NAME=13.3.13 / APP_VERSION_CODE=7333 → versionCode 73339（> 73329）
- 验证：
  - worker：本地 KV mock 全用例通过（登录、建公告、版本区间过滤、停用、时间窗、心跳累加、心跳列表、未授权 401、缺参 400）
  - BUILD SUCCESSFUL 10m34s；aapt2 → com.geekrem.messenger / 73339 / 13.3.13 / label Geekgram / arm64-v8a
  - 签名 SHA-256 d221217b…526fd4（同前，可覆盖安装）
  - dex 实测：`/api/v1/announce`、`/api/v1/heartbeat`、`geekgram_announce_read`、`geekgram_heartbeat_last`、
    「后台发布的通知，点开查看」「公告（」「知道了」均在包内；Manifest 内 `GeekgramHeartbeatReceiver` 已注册
  - 未在真机运行（沙箱无设备）
- 待办：后台需部署（线上仍是 1.1.0 之前的版本，部署要 Cloudflare API Token）
- APK：output/Geekgram-13.3.13-73339.apk + 安装说明

## 2026-12-05 05:00 后台部署上线（1.1.0）
- 线上 geekgram-update.pages.dev 已从 1.0.0 部署到 1.1.0（公告 + 心跳）
  - 部署 deployment id：0592e8cd（wrangler pages deploy public --project-name geekgram-update --branch main）
  - 线上记录：cbe7c1e9（首次 1.1.0）、0592e8cd（重部署，使 secrets 生效后保留的那次）
- 发现并修复：线上原本**没有** ADMIN_PASSWORD，管理后台登录返回 500「服务端未设置 ADMIN_PASSWORD」
  - 已 `wrangler pages secret put ADMIN_PASSWORD`（16 位随机）
  - 已 `wrangler pages secret put SECRET`（48 位 hex，用作用户态签名）
  - 注意：Pages secrets 需要**再部署一次**才会注入到运行中的 deployment，只上传 secret 不重部署无效
- 线上实测（全部通过）：
  - `/api/v1/health` → version 1.1.0
  - `/admin` → 200，页面含「版本发布/公告/心跳」三标签
  - `/api/admin/login` 正确密码 200 发 token；错误密码 500→（未设密码时的历史表现）；未授权 `/api/admin/*` → 401
  - 公告端到端：后台 POST 建公告 → `/api/v1/announce` 客户端立即拉到 → 版本区间过滤（minVersionCode=99999，vc=73339 看不到 / vc=100000 看到）→ DELETE 清理，客户端回空数组
  - 心跳端到端：POST `/api/v1/heartbeat` → recorded:true → KV 最终一致性约 45s 后 `/api/admin/heartbeats` 可见 → 统计 devices/active24h/totalBeats/byVersion 正确
  - 真实设备自动上报成功：Xiaomi 23013RK75C / Android 15 / 13.3.13（自检假设备已从 KV 删除）
- 待办：无（APP 端 13.3.13 已在真机跑，心跳已通）

## 2026-12-05 21:15 Geekgram 设置页 UI 重做（13.3.14 / 73349）

- 问题：设置 → Geekgram 是手搓的普通 Activity（自己画 ‹ 返回、平铺文字行、纯文字说明），
  和 Telegram 原生设置页完全两个风格
- 改法：整个页面重写为 `BaseFragment`，走 Telegram 原生设置页那一套
  - 原生标题栏（useSimpleActionBar + ic_ab_back + 玻璃效果 getListViewForSimpleGlass）
  - `RecyclerListView.setSections()` 分组圆角卡片 + 分隔线
  - 行控件：HeaderCell / TextSettingsCell / TextCheckCell / TextInfoPrivacyCell
  - 分组：关于（版本/检查更新/公告）、消息与隐私（防撤回/撤回记录）、会员、网络（节点/隐藏内核面板）、账号（导出）
  - 跟随主题与深色模式，onResume 自动刷新副标题
- 入口：`SettingsActivity` case 31 由 `startActivity` 改为 `presentSettingFragment(new GeekgramSettingsActivity())`
  （页内跳转与返回动画与官方设置页一致）
- Manifest：删掉 `org.telegram.ui.GeekgramSettingsActivity` 的 `<activity>` 声明（现在是 Fragment，不是 Activity）
- 版本：APP_VERSION_NAME=13.3.14 / APP_VERSION_CODE=7334 → 73349
- 验证：
  - BUILD SUCCESSFUL 3m39s
  - aapt2：com.geekrem.messenger / 73349 / 13.3.14 / label Geekgram / arm64-v8a
  - keytool：SHA256 D221217B…86526FD4（与前版一致，可覆盖）
  - Manifest 内已无 GeekgramSettingsActivity 条目（0 处）
  - dex 实测含新文案「关于」「消息与隐私」「已是最新」「本地会员（Premium）」「隐藏内核面板入口」；
    旧手搓页文案「更新走固定的云更新服务器」「点击检查是否有新版本」= 0 处
  - 未在真机运行（沙箱无设备）
- 遗留：GeekgramRevokeActivity / AccountDataExportActivity 仍是旧手搓样式，未统一
- APK：output/Geekgram-13.3.14-73349.apk

## 2026-12-05 Geekgram 13.3.15（73359）：云端账号备份 + 资料页账号检测 + 自有后台

需求（用户）：
 ① 新仓库只放 APK ② 私有仓库存云端账号文件，APP 邮箱注册登录后取回 ③ 更新后台装到自有服务器并绑定 admintg.geeksv.cn ④ 个人资料页加注册时间、双向限制检测

实现：
- 服务端（新工程 `geekgram-server/`，Python 单文件 + SQLite，零第三方依赖）
  · 云更新：/api/v1/update/check、/latest、/report（灰度 rollout、强制更新、镜像字段）
  · 公告：/api/v1/announce（级别/置顶/只弹一次/时间窗/版本区间）
  · 心跳：/api/v1/heartbeat（设备去重、累计次数、24h 活跃）
  · 云端备份：/api/auth/register|login|password、/api/vault/list|upload|file/<id>|delete/<id>
    - 密码 PBKDF2-SHA256 20 万次；token 为 HMAC-SHA256 无状态签名（用户 30 天、管理 3 天）
    - 备份落盘 0600；配置了 GITHUB_TOKEN/GITHUB_REPO 时同步推送到私有仓库 Geekgram-Vault
  · 管理页：/admin（云更新/公告/心跳，沿用原控制台页面）、/admin/vault（备份用户与文件）、/（下载门户）
  · 部署：install.sh 一键（python3/nginx/certbot + systemd + nginx 反代 + 可选 certbot + 自动登记首版）
  · 本地自测：登录/发版/版本检查/公告过滤/心跳/注册/上传/下载/删除/未授权 全部通过
- APP（13.3.15 / 73359）
  · 新增 GeekgramCloud（云端 API 客户端）、GeekgramBackupZip（打包/解包账号数据，导出页与云端页共用）
  · 新增 GeekgramCloudActivity（原生设置页风格）：注册/登录、上传、列表、下载并导入、删除、改密码、退出
  · 设置 → Geekgram → 账号 分组新增「云端备份」入口
  · 新增 GeekgramAccountCheck：按 ID 号段估算注册时间、读 restricted/restriction_reason 判定双向限制、
    users.getUsers 重新拉取资料做「重新检测」
  · ProfileActivity 新增两行「注册时间」「双向限制」（自己与别人的资料页都有），点击弹详情 + 重新检测
  · 云更新/公告/心跳基址改为 https://admintg.geeksv.cn，旧 CF 后台作为候选自动回退
  · 更新弹窗下载优先走 mirror（国内镜像）
- 仓库：
  · 新建公开仓库 yao-mong/Geekgram-APK（只有 APK：13.3.6 / 13.3.12 / 13.3.15）+ Release v13.3.15
  · 新建私有仓库 yao-mong/Geekgram-Vault（云端备份镜像用）
- 验证：BUILD SUCCESSFUL；aapt2 com.geekrem.messenger / 73359 / 13.3.15 / label Geekgram / arm64-v8a；
  签名 d221217b…526fd4 同前；dex 实测含「云端账号备份」「打包本机账号并上传」「双向限制」「注册时间」
  「下载并导入」「改云端密码」「admintg.geeksv.cn」；未在真机运行（沙箱无设备）
- 阻塞：服务器 39.109.101.111 只开公钥登录（Permission denied (publickey)），本平台远程通道只支持密码，
  故后台未上线；需用户设置 root 密码后由我部署，或用户自己执行 install.sh

## 2026-12-05 Geekgram 13.3.20（73409）：资料页两项状态显示修正

用户反馈（截图为自己资料页）：
  ① 「注册时间」查询成功后，那一行还是显示「未查询」
  ② 「双向限制」那行不要「已检测，详情点开看」，要直接说有没有双向限制

根因：
- **注册时间**：`checkCreationDate` 的回调里用 `extractDate(text)` 抽日期，但 `text` 是格式化后的
  「注册时间：2019 年 3 月 12 日」，而 `P_YMD` 正则 `(20\d{2})[.\-/年](\d{1,2})[.\-/月](\d{1,2})`
  不接受原文里的空格 → 匹配失败 → `regDateCache` 一直空 → 资料页读不到，只能显示「未查询」
- **双向限制**：`summarizeSpam` 只认英文结论，中文/新格式回复（如「正常：账号没有被限制」）落到兜底
  → 返回「已检测，详情点开看」；另外旧解析里 `low.contains("spam")` 会把 SpamBot 欢迎语
  （含 "Anti-Spam Bot"）误判成受限

改法（都在 `GeekgramBotCheck.java`）：
- 日期正则允许空格：`(20\d{2})\s*[.\-/年]\s*(\d{1,2})\s*[.\-/月]\s*(\d{1,2})`（P_DMY 同步）
- `checkCreationDate`：拿到机器人回复的那一刻就把原文累积进 `regRawCache`、算出日期立刻写 `regDateCache`；
  回调里再用原文兜底抽一次
- `registerDateText`：缓存没日期就从 `regRawCache` 现抽；有原文但抽不出 → 「未查到」，没查过 → 「未查询」
- `checkSpamStatus`：开头清旧结论，解析时累积 `spamDetailCache`，用新 `verdictSpam(all)` 判定
  → 明确无限制「没有双向限制」；明确受限「有双向限制」；给了回复但判不出 → 「未能判断」
- `verdictSpam`：逐句判定并跳过含 "whether" 的介绍/疑问句，避免欢迎语误判；
  删掉 `summarizeSpam` / `firstSentence`
- 详情弹窗内容不变（仍只放两个机器人的原文）

验证：
- BUILD SUCCESSFUL 21m01s
- aapt2 badging：com.geekrem.messenger / 73409 / 13.3.20 / label Geekgram / arm64-v8a
- keytool：SHA256 D2:21:21:7B…52:6F:D4（同前，可覆盖安装）
- dex 实测：classes.dex 含「有双向限制」「没有双向限制」「未能判断」「未查到」，旧文案「已检测」「详情点开看」= 0 处
- 判定逻辑用等价正则跑了 8 条 SpamBot 真实文案（无限制 / 受限 / 欢迎语 / whether 疑问句 / 请你确认）
  + 5 种日期格式，全部判对
- 未在真机运行（沙箱无设备）
- 发布：output/Geekgram-13.3.20-73409.apk；仓库 yao-mong/Geekgram-APK Release v13.3.20-73409；
  云端后台 stable 通道已登记 73409（/api/v1/update/check 实测 hasUpdate:true）
