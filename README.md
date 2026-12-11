# 戒刷 · JieShua

一个只做一件事的安卓小工具：**让你刷不了**。37 KB，没有联网权限、没有广告、没有账号、没有额度。

## 为什么做这个

我讨厌刷视频，但我打不过他。

**抖音、B 站不看可以直接卸载，但微信卸载不了**——聊天、支付、工作全在里面，而视频号就塞在同一个 App 里。所以没法"卸载解决"，只能卡在**页面**这一层拦：同一个包名，聊天放行，视频号完全禁止。

我的作息是被视频号打乱的：本来只想看两眼，一抬头就是两三点，严重的时候到三四点，第二天十一点才醒，中午也补不回来，一整天都是废的。

想戒，先找现成方案，找到了 [keqian9/jieshua](https://github.com/keqian9/jieshua)（它是 chayanforyou/fGuard 的二次开发）。装上之后两个问题很致命：

1. **微信视频号完全识别不出来** —— 它靠无障碍节点里的 contentDescription 认"视频号"这几个字，微信改版后这条路就断了；
2. **计时严重偏慢** —— 看小红书 10 分钟只记 5 分钟。原因是它只在界面切换、滚动这类无障碍事件发生时才补记时间，你不操作它就不计时。

额度也用不了：30 分钟硬编码在代码里，所有 App 共用一个池子，界面上改不了。于是干脆自己写了一个，先做了个能用的版本，后来又迭代了一版，就是现在这个。

## 功能

- **黑名单 App 直接禁止**：没有每日额度、没有"再看 5 分钟"。打开就立刻退回桌面。
- **视频号按页面类名识别**：不看文案、不读 contentDescription，只看页面类名（视频号页面统一在 `com.tencent.mm.plugin.finder` 包下），微信换文案也不影响。
- **自己的主页和作品能看，别人的视频一律拦**：推荐流、全屏播放、单条详情、直播全部拦；自己的主页、我的作品、发布/拍摄/编辑/草稿箱这些页面放行。
- **昵称只填一次且锁定**：填上自己视频号的作者昵称，之后你自己发的视频全屏播放时会放行；填完输入框变灰只读，界面不提供修改入口。
- **页面探针**：每次拦截都会记下"包名 + 当时页面的类名 + 时间"，App 里点一下就能复制。微信改版导致误拦/漏拦时，把这一行发出来就能补规则。

## 安装与使用

1. 从 [Releases](https://github.com/yukhughkui/jieshua-lite/releases/latest) 下载最新 APK 装到手机（首次需要在文件管理里允许"安装未知应用"）。
2. 打开「戒刷」，点「去开启」，在系统的无障碍设置里打开「戒刷 · 拦截服务」。
3. **鸿蒙必做**：设置 → 应用和服务 → 应用启动管理 → 找到「戒刷」→ 关掉「自动管理」，改为手动管理，把「允许自启动」「允许关联启动」「允许后台活动」三项都打开；再把最近任务里的「戒刷」卡片下拉锁定。
4. 点「加入电池白名单」，在系统弹窗里选「允许」。
5. 回到「戒刷」，打开要禁用的 App 开关；视频号开关默认已开。
6. 想放行自己发的视频：在「微信 · 视频号」卡片里填一次自己的作者昵称。**注意：只能填一次，保存后不能改**（要重置只能清除应用数据或重装）。

## 原理简述

注册一个无障碍服务（AccessibilityService），系统会把"哪个 App 的哪个页面到了前台"这类事件实时推过来。收到事件后分两条路：

- 包名在黑名单里 → 立刻 `performGlobalAction(GLOBAL_ACTION_HOME)`，相当于替你按了 Home 键；
- 包名是微信 → 看页面类名：以 `com.tencent.mm.plugin.finder` 开头说明进了视频号，再按"页面白名单/强制拦截表"判断是放行还是踢回桌面。

它不统计时长、不算额度，所以不存在"计时偏慢"这回事；只在无障碍服务进程里挂了一个 1 秒的心跳兜底，用于完全没有事件推送的空档。

细节、每个文件的作用、以及为什么某些写法是那样，都在 [docs/源码讲解.md](docs/源码讲解.md)。

## 已知限制

- **昵称锁可以被绕过**：清除应用数据或卸载重装就会重置，属"防手滑"不属"防决心"。
- **微信改版可能让规则失效**：白名单和拦截表是按类名片段匹配的，微信调整类名后可能误拦或漏拦。这时用页面探针把类名捞出来，改 `BlockerService` 顶部的常量即可。
- **只在一台鸿蒙 4.2（Android 12 / API 31）上验证过安装与使用**，没有覆盖其他机型、其他 ROM、其他微信版本。理论上 Android 8.0+ 都能装（minSdk 26），但没测过。

## 构建

环境：JDK 17、Android SDK Platform 34、Build-Tools 34.0.0（用 Android Studio 打开工程会自动提示安装）。

```bash
./gradlew assembleRelease        # Windows: gradlew.bat assembleRelease
```

产物在 `app/build/outputs/apk/release/`。

仓库**不包含签名私钥**。要出可直接安装的包，自己生成一份：

```bash
keytool -genkeypair -v -keystore keystore/release.jks -storetype JKS \
  -alias jieshua -keyalg RSA -keysize 2048 -validity 10950 \
  -storepass 你的密码 -keypass 你的密码 \
  -dname "CN=YourName, O=Personal, C=CN"
```

密码和别名可以用环境变量覆盖（不写就是上面命令里的默认值）：

```bash
export RELEASE_STORE_PASSWORD=你的密码
export RELEASE_KEY_ALIAS=jieshua
export RELEASE_KEY_PASSWORD=你的密码
```

没有签名文件时 `assembleRelease` 会产出未签名的 APK，不影响编译验证。

跑测试：`./gradlew testDebugUnitTest`

## 目录结构

```
jieshua-lite/
├── app/
│   ├── build.gradle                    构建配置（R8、资源压缩、可选签名）
│   ├── proguard-rules.pro              R8 规则
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml     只登记一个 Activity + 一个无障碍 Service
│       │   ├── java/com/jieshua/blocker/
│       │   │   ├── MainActivity.java   唯一的界面
│       │   │   ├── BlockerService.java 核心：识别与拦截（白名单/黑名单常量都在这里）
│       │   │   ├── Prefs.java          配置与探针记录
│       │   │   ├── AppEntry.java       一条应用数据
│       │   │   └── AppAdapter.java     列表适配器
│       │   └── res/                    布局、文案、配色、图标
│       └── test/                       Robolectric 单测（页面判定、昵称匹配、状态持久化）
├── docs/源码讲解.md                     逐段讲解这份代码是怎么写的
├── gradle/wrapper/                     Gradle Wrapper
└── README.md
```

## 许可证

[MIT](LICENSE)
