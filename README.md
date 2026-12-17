# Cheers

一个基于 **Kotlin + Jetpack Compose** 的第三方哔哩哔哩 / 抖音 / 红果短剧 Android 客户端，采用液态玻璃视觉风格，支持 Android 13 及以上（minSdk 31，targetSdk 37）。

> 本项目为非官方客户端，仅供学习与技术交流使用。所有内容、接口与数据版权归原平台及原作者所有。

## 功能概览

### 哔哩哔哩
- 首页推荐、热门、动态、分区内容浏览
- 搜索、视频详情、分 P / 合集、番剧 / 影视 / 直播等分区
- 视频播放：Media3 ExoPlayer、倍速、字幕、画中画、后台播放、投屏、离线缓存
- 弹幕：滚动 / 顶部 / 底部弹幕，支持字号、透明度、速度、密度、屏蔽词以及上中下三段区域独立开关
- 收藏、历史记录、稍后再看、关注、私信与评论浏览
- 液态玻璃底栏、主题色、深色模式、护眼暖色、字体缩放等外观设置

### 抖音
- 精选 / 推荐信息流、搜索、直播、评论、用户主页
- 视频播放、下载、点赞 / 关注等互动能力
- 登录态持久化与 Cookie 续期处理，减少频繁掉登录
- 抖音接口签名由内置 WebView 完成（`douyin_sign.js`）

### 红果短剧
- 集成「红果剧」「红果漫剧」两大分区，剧集、榜单与播放数据来自红果短剧
- 推荐榜 / 热播榜 / 新剧榜 / 预约榜，支持红果全库搜索、搜索联想、热搜与话题榜
- 剧集详情、系列分季切换、选集播放，支持上下滑刷剧与自动连播下一集
- 本地收藏、观看历史、预约与「预约已上新」管理，支持多选删除，无需红果账号
- 分集采用 CENC-AES-CTR 解密播放，支持边下边解与本地播放缓存

### 其他
- 播放手势：单击显隐控制条、双击快进 / 快退、滑动调音量 / 亮度、长按倍速
- 扫一扫、设置中心、睡眠定时、观看统计、应用内更新（`version.json`）
- 支持「我的」页入口顺序与隐藏项自定义

## 技术栈

| 模块 | 说明 |
| --- | --- |
| 语言 | Kotlin 2.4.20 |
| UI | Jetpack Compose 1.13.0 + Material Icons |
| 视觉 | Coui、Kyant Backdrop 液态玻璃组件 |
| 播放器 | AndroidX Media3 / ExoPlayer 1.9.0 |
| 网络 | OkHttp 4.12.0 + kotlinx.serialization |
| 图片 | Coil Compose 2.7.0 |
| 构建 | AGP 9.5.2 / Gradle 9.6.x / JDK 21 / compileSdk 37 |
| 抖音接口 | 内置 `dycore` Kotlin 模块 |

## 工程结构

```
CheersApp/
├── app/                 # Android 应用模块（界面、播放器、B 站 / 抖音 / 红果业务）
│   ├── src/main/        # Kotlin 源码、资源、assets（含 douyin_sign.js）
│   └── libs/            # 本地依赖（含 openhongguo 修补版 AAR）
├── dycore/              # 抖音 Web 接口 Kotlin 客户端模块（签名、分页、去重）
├── gradle/              # Gradle Wrapper 配置
├── build.gradle.kts     # 根构建脚本
├── settings.gradle.kts  # 模块声明
└── version.json         # 应用内更新清单（发布时更新）
```

## 本地构建

### 环境要求
- JDK 21
- Android SDK Platform 37（Android 17）与 Build-Tools
- Gradle 可直接使用工程自带 Wrapper

### 配置 SDK 路径
在工程根目录新建 `local.properties`：

```properties
sdk.dir=D\:\\Android\\Sdk
```

### 配置签名（可选）
仓库不包含签名证书。需要打 release 包时，在 `keystore/` 下放置自己的 `.jks`，并新建 `keystore/keystore.properties`：

```properties
storeFile=keystore/your-release.jks
storePassword=你的密码
keyAlias=你的别名
keyPassword=你的密码
```

没有该文件时，release 构建将不签名。

### 构建命令

```bash
# Windows
gradlew.bat :app:assembleRelease

# macOS / Linux
./gradlew :app:assembleRelease
```

产物路径：`app/build/outputs/apk/release/app-release.apk`

## 版本与发布

- 当前版本：`25.63.110.4`（versionCode `2774`）
- Releases 页面提供历史 APK 下载
- 应用内更新读取仓库根目录的 `version.json`

## 致谢

- 感谢 [beilunyang/openhongguo](https://github.com/beilunyang/openhongguo) 开源项目：这是一个红果短剧非官方匿名 SDK（Apache-2.0 协议），提供多语言绑定与匿名浏览、搜索、播放能力。本项目的红果剧 / 红果漫剧分区基于该项目及 Android 修补版 `openhongguo-0.4.1-patched.aar` 实现，感谢作者的分享。
- 感谢所有为本项目提供灵感与技术基础的开源项目与开发者。

## 说明与声明

- 本项目与哔哩哔哩、抖音、红果短剧官方无关，未获得官方授权。
- 项目中的接口、签名脚本、第三方 AAR 及平台内容仅用于学习研究，请勿用于商业用途或违规用途。
- 请遵守目标平台的服务条款与当地法律法规；因使用本项目产生的任何问题由使用者自行承担。