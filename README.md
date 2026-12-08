# 小勤爱学习（QUST Helper）

面向青岛科技大学学生的 **AI 原生 Android 校园助手**：把课表、成绩、考试、图书馆座位、校园服务收进一个 App。

> 个人独立开发，非学校官方应用。所有数据只存本机，不采集上传。

## 下载

- 最新安装包：见 [Releases](https://github.com/Haoranaloha/qust-helper/releases/latest)
- 直链（v9.52）：`https://github.com/Haoranaloha/qust-helper/releases/download/v9.52/xiaoqin-v9.52.apk`
- 支持 Android 8.0+（minSdk 26）

## 功能

### 课表与教务
- 周课表、今日连堂/空档、上下周切换
- 成绩、绩点、加权均分与分布，个人「水课」标签
- 考试自动进课表（按日期换算周次/大节，显示考场座位）
- 课表异动留档（新增/取消/调整，最多 20 次）、课程笔记
- 导出 `.ics`、桌面小部件

### 图书馆座位（原生实现）
- 校区 → 图书馆 → 阅览室 → 座位点阵图，四色状态
- 按开放时段多选预约、可约日期、一键预约预设时段
- 我的预约 / 取消预约
- 会话过期自动重登（用本机保存的账号）
- 官方页面兜底（WebVPN + CAS，可签到/暂离/签退）

### 提醒与服务
- 上课、考试（前一天 21:00 + 考前 60 分钟）、座位（提前 30 分钟）提醒
- 每晚 22:00 夜间同步并推送「明天上什么课」
- 空教室、教室占用、电费台账、待办、校历、扫一扫
- 淘宝身份码（官方 H5）、朋友空档、考研目录

## 技术栈

Kotlin · Jetpack Compose · OkHttp · WorkManager · AlarmManager · Android WebView · Canvas 自绘座位图

AI 参与方式：Claude Code / OpenAI Codex CLI 辅助需求拆解、代码生成与调试；关键逻辑（周次换算、异动比对、备份白名单、解析器）均有单元测试，共 300+ 项。

## 构建

```bash
# 1. 准备签名（可选，不配置则产出未签名包）
#    在仓库根目录放 qust.keystore，并在 gradle.properties 里写：
#    QUST_STORE_FILE=qust.keystore
#    QUST_STORE_PASSWORD=***
#    QUST_KEY_ALIAS=qust
#    QUST_KEY_PASSWORD=***

# 2. 编译
./gradlew assembleRelease

# 3. 单元测试（排除需要真实账号的两组用例）
./gradlew testDebugUnitTest -PexcludeReal="com.shu.qusthelper.RealAcademicDataTest,com.shu.qusthelper.WvpnLiveTest"
```

## 目录

```
app/src/main/java/com/shu/qusthelper/          教务、登录、同步、提醒
app/src/main/java/com/shu/qusthelper/compose/  全部 Compose 界面与座位/身份码逻辑
app/src/test/                                  单元测试
docs/                                          功能清单、进度、验收记录
```

## 说明与边界

- 登录走学校自己的统一身份认证（CAS，RSA 加密）与 WebVPN 隧道；账号密码只保存在本机 SharedPreferences。
- 图书馆座位接口来自学校前端页面的公开接口，仅做个人预约，**不含抢座**。
- 洗衣/饮水/洗浴由不同运营方提供，App 内只有官方入口与本机计时提醒，未接入其订单或蓝牙控制。
- 本项目与青岛科技大学官方无关；使用产生的一切后果由使用者自负。

## License

MIT
