# 守望 —— 基于定位的距离围栏守护 App

一个面向老人 / 儿童走失防护场景的 Android 原生应用：在一台手机上完成**定位采集、围栏判定、越界告警与轨迹记录**，不依赖服务器或第二台设备，降低使用门槛与位置隐私风险。

> 课程设计项目（2026 年秋季学期），Android 原生 Java 编写，主代码约 1500 行。仅供学习与交流。

## 功能特性

- **地图选点建围栏**：高德地图长按任意位置，输入名称与半径（默认 200 m）即可创建圆形电子围栏；支持创建多个围栏、统一清除。
- **后台持续守护**：定位、判定、写库全部在 `LocationService` 前台服务中完成，界面退出后仍继续工作；被系统回收后 `START_STICKY` 自动重建。
- **抗抖动的越界判定**：Haversine 球面距离 + **±30 m 迟滞带** + **连续 3 次确认**的状态机，避免定位漂移导致「一脚进一脚出」的重复告警。
- **定位质量过滤**：只接受精度 ≤ 150 m 的定位结果，丢弃明显漂移点；精度过滤限值见 `LocationService.MAX_USABLE_ACCURACY`。
- **双重告警**：确认越界后同时发系统通知（Android 8+ 通知渠道）与短信（`SmsManager` 分段发送，兼容长短信）；同一围栏告警有 **10 分钟冷却**。
- **告警留痕**：告警与短信发送结果写入 SQLite `alert` 表，便于回查。
- **轨迹记录与里程**：每 2 秒采样一次入库（`track_point` 表）；「显示今日轨迹」把当天坐标点转化为高德 `Polyline` 并自动缩放，逐段 Haversine 累加里程，跳过相邻位移超过 100 m 的异常跳变。
- **状态持久化**：围栏确认状态通过 `SharedPreferences`（`fence_state`）保存，进程重建后恢复，避免重启后重复报警或漏报。
- **省电与权限引导**：一键跳转「忽略电池优化」白名单，简化后台运行设置；运行时申请定位、通知、短信等权限。

## 技术栈

| 类别 | 选型 |
|---|---|
| 语言 / 平台 | Android 原生 Java，minSdk 26，targetSdk 37，Java 11 兼容级别 |
| 构建 | Gradle 9.5.0（wrapper）+ Android Gradle Plugin 9.3.0 |
| 地图与定位 | 高德地图 Android SDK（本地 `app/libs/amap.aar`，3D 地图 / 定位 / 搜索） |
| 本地存储 | SQLite（手写 `SQLiteOpenHelper` + DAO）、`SharedPreferences` |
| 后台能力 | `Service` 前台服务、`NotificationChannel`、`NotificationManager`、`SmsManager` |
| 界面 | AppCompat + 以代码配置为主的单 Activity 界面 |

## 越界判定逻辑

```
每个采样点（约每 2 秒）
   │
   ├─ accuracy > 150 m ──▶ 丢弃，不参与判定
   │
   ├─ d = Haversine(当前位置, 围栏圆心)      R = 6371000 m
   │
   ├─ 已确认在界内： d > radius + 30 m 才认为「疑似出界」
   ├─ 已确认在界外： d < radius - 30 m 才认为「疑似回到界内」
   │      （迟滞带，防止边界抖动）
   │
   ├─ 连续 3 次候选状态一致 ──▶ 确认状态翻转并持久化
   │
   └─ 在界内 → 在界外：距上次告警 ≥ 10 分钟 ──▶ 发送通知 + 短信，记录 alert
```

- 圆心距离计算见 `location/FenceEvaluator.java`，状态持久化键为 `fence_state`。
- 里程累积见 `util/TrackUtil.java`，相邻两点距离 > 100 m 视为定位跳变，不计入里程。

## 项目结构

```
shouwang/
├── app/
│   ├── build.gradle
│   ├── libs/amap.aar                     # 高德地图 SDK（大文件，随仓库提交以便直接构建）
│   └── src/main/
│       ├── AndroidManifest.xml           # 定位/短信/通知/前台服务权限与组件声明
│       ├── java/com/example/shouwang/
│       │   ├── MainActivity.java         # 地图页面、建围栏、设置弹窗、轨迹展示
│       │   ├── location/FenceEvaluator.java  # Haversine、迟滞带、连续确认状态机
│       │   ├── service/LocationService.java  # 前台定位服务、精度过滤、告警冷却
│       │   ├── sms/SmsSender.java        # 短信分段发送与权限降级
│       │   ├── notify/NotificationHelper.java # 通知渠道与告警通知
│       │   ├── util/TrackUtil.java       # 里程计算与跳变过滤
│       │   ├── db/                       # DbHelper 与 Fence/Track/Alert/Contact 四张表的 DAO
│       │   └── model/                    # Fence、TrackPoint 数据模型
│       └── res/                          # 图标、主题、极简布局等资源
├── build.gradle
├── settings.gradle
└── gradle/                               # wrapper 与版本目录
```

数据表：`fence`（围栏）、`track_point`（轨迹点）、`alert`（告警记录）、`contact`（紧急联系人）。

## 快速开始

### 环境

- 最新版 Android Studio（自带 JDK 25 与 Android SDK；工程使用 AGP 9.3.0 / Gradle 9.5.0，`compileSdk 37`）
- 能访问 Google Maven 与 Maven Central 的网络环境（首次同步需下载依赖）
- 一台 Android 8.0（API 26）及以上的真机（建议），需要开启定位、短信与通知权限

### 构建

1. 用 Android Studio 打开本仓库根目录，等待 Gradle 同步完成。
2. 连接真机或启动模拟器，点击 Run 运行 `app`。
3. 命令行可执行：`./gradlew assembleDebug`（Windows 为 `gradlew.bat assembleDebug`），APK 输出到 `app/build/outputs/apk/debug/`。

### 高德地图 Key 说明

`AndroidManifest.xml` 中的 `com.amap.api.v2.apikey` 为课程设计时申请的测试 Key，已随 APK 公开。若 fork 后自行编译或发布，请到[高德开放平台](https://lbs.amap.com/)申请自己的 Android Key，并按其文档绑定包名 `com.example.shouwang` 与签名 SHA1，替换该值。首次启动会先弹出高德隐私合规提示，同意后才会创建地图。

## 使用方式

1. 首次启动同意隐私政策，授予定位、通知、短信权限；建议在「设置」里点击「允许后台运行（关掉电池优化）」并允许自启动 / 后台定位（部分国产 ROM 需在系统设置中额外放行）。
2. 在地图上长按要守护的地点，输入围栏名称与半径，保存后会看到圆形围栏。
3. 打开右下角「设置」按钮：
   - 填写紧急联系人手机号并保存；
   - 「发送一条测试短信」用于先验证短信链路；
   - 「显示今日轨迹」查看当天轨迹与累计里程，「回到当前位置」退出轨迹视角；
   - 「清除全部围栏」会同时清空已确认状态；
   - 「停止守护（调试用）」仅用于测试，正常使用无需点击。
4. 之后保持定位服务运行即可：带机人走出围栏并满足连续确认条件时，手机弹出通知并向紧急联系人发送短信。

## 实测情况（课程报告记录）

- 退到后台 30 秒内，轨迹表新增 6 个定位点，符合 2 秒采样预期。
- 单次守护记录 744 个轨迹点；基本静止状态下累计里程约 101 m，属于定位漂移，已通过精度过滤与跳变过滤抑制，不触发真实位移告警。
- 定位、判定、短信与轨迹链路均在真机验证通过。

## 已知限制与可改进方向

- **仅支持单机、单个紧急联系人**：短信依赖本机 SIM 卡与运营商信号，无 SIM 时只能弹通知；后续可增加多联系人、网络推送（如配套服务端）与失败重试。
- **无云端同步**：轨迹与围栏只存在本机 SQLite，卸载或清数据即丢失。
- **后台保活受系统策略影响**：已使用前台服务与电池优化白名单，但不同 ROM 的省电策略仍可能限制后台定位，首次使用需按机型手动放行。
- **地图 Key 为测试用途**：正式发布前应更换并限制；当前也未做界面主题与多语言适配。
- **围栏为圆形**：暂不支持多边形围栏与按时间段生效的围栏规则。
- **缺少自动化测试**：仅保留模板测试类，后续可把状态机、Haversine 与里程计算抽为纯 Java 单元测试，并用模拟轨迹序列验证。

## 说明

本项目为软件工程专业课程设计成果，核心围栏判定、后台守护、短信告警与轨迹里程功能均在本仓库源码中。欢迎提 Issue 交流。
