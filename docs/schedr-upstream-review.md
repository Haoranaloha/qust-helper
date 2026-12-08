# SchedR 与上游：小勤移植参考

基准：[SchedR `7bad41c`](https://github.com/Alansmaolt/SchedR/tree/7bad41cbe95d53fef36d3cf6d0bef20ca7a52cc0)。核对 README、第三方声明、vendor README、构建依赖和关键模块目录。以下为已识别的直接来源及源码注释参照，不声称遍历所有依赖的依赖。用户要求 App 内完成业务，外部跳转不算验收。

| 来源 | 对小勤的用途 | 不直接移植 |
|---|---|---|
| [SchedR](https://github.com/Alansmaolt/SchedR) · MIT | 应用内覆盖页、返回来源、课表异动、成绩轮询基线、日程、通知与状态布局；相机 CameraX + ML Kit 可作为现有扫码器升级的对照 | 该项目对接天津工大、梧州职业学院教务，U净和学习通座位与青科大相应服务不通用 |
| [有梧](https://github.com/f3ngka0/youwu) · MIT | SchedR 直接上游。参考课表仓储、小组件、学习通通知去重与呈现 | 不拿梧州的学校或智能设备接口作为青科大接口 |
| [码上取](https://github.com/njpemo/MaShangQu-APP) · MIT | `PlatformAdapter` 模块边界、同一取件页展示多平台状态、待取/运输/签收、按运单号合并、身份码和单件取件码区分 | 平台签名、短信登录、取件码获取只走公开或授权方式；不默认读取整段短信，优先本地粘贴/分享导入，未接到的身份码不伪造 |
| [new-school-sdk](https://github.com/FarmerChillax/new-school-sdk) · MIT | SchedR vendor 内嵌 1.9.0；参考正方数据模型、错误分类 | 避免重写已经可用的 CAS 登录；不移植验证码绕过、批量登录 |
| [life-798](https://github.com/nocookies111/life-798)、[林雨 LinYu](https://github.com/yehu-imei/linyu) · MIT | 参考扫码后的设备确认、订单生命周期及余额与用量展示 | 两者设备平台分别是慧生活798、趣智校园，不等于智慧笑联、一合物联、大白U帮；不照搬签名和蓝牙控制协议 |
| [Xuexitong CLI（原 MCP 链接重定向）](https://github.com/DanMo661/xuexitong-cli) · MIT | README 明确为只读，适合参考课程、通知、作业列表分类。SchedR 的原生作答页另作交互参考 | 不把只读查询说成可写，不代完成签到/作业，也不把其登录实现硬迁进小勤 |
| [ZXing Android Embedded](https://github.com/journeyapps/zxing-android-embedded) · Apache-2.0 | 参考 CameraPreview、扫描权限、失败恢复；区分普通扫码与第三方业务码 | SchedR 当前扫码主链路是 CameraX + ML Kit，不混作同一个实现 |
| [Liquid-Glass-Android](https://github.com/QWEA0/Liquid-Glass-Android) · MIT；[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)、[Shapes](https://github.com/Kyant0/Shapes) · Apache-2.0 | 参考薄覆盖层、弹出/返回一致、统一视觉；后者是构建声明中 `backdrop` Maven POM 对应仓库 | 不为外观而迁移整个构建工具链 |
| `cn.edu.qau.timetable` v3.4.2 | `KaoyanRecommend.kt` 注释提及参考其 `RecommendEngine.kt` | 未核实公开仓库和许可。SchedR 的推荐源注释明确说 `schools.json` 中分数线、名额和报考人数未经官方逐条核实；不拿样本数据给出冲稳保和录取概率 |

建议开发顺序：先做纯 App 内的日程/同步异动、取件工作区与受控本地导入；然后验证四方座位官方入口在 App 内手动登录、选座和提交的完整流程；学习通和实际设备只接已获授权的能力，不能用外跳或手动记录冒充原生接入。复制任何源码时保留对应版权和许可证；文档兼容性不等同于源码授权，也不等于第三方平台授权。此次只调研，不改 App、不发包。

## 本批（9.10）实际移植了什么

| 来源能力 | 小勤实现 | 与上游的差别 |
|---|---|---|
| 课表异动（新增/取消/调整留档） | `ScheduleChangeLog`：同步落地前与旧 `kb_json` 比对，按「课名+星期+起始节」配键，教室/老师/周次/节次变化算调整；最多 20 条 | 上游存库；小勤存 prefs，界面在设置页，不额外建表 |
| 备份与恢复（整包导出/导入、每天自动备份） | `AppBackup`：白名单编码 + 导入二次拦截敏感键，自动备份留 7 份 | 上游用 zip 连账号配置一起；小勤**明确不导出**账号、会话、令牌、AI Key、姓名班级 |
| 更新检测（GitHub Releases / 自定义清单） | `UpdateCheck`：读 `releases/latest` 的 `tag_name`，数字段比较版本 | 上游可配自定义清单与镜像；小勤只用自带仓库的 Releases，失败只提示稍后再试，不自动下载 |
| 应用内官方页面（覆盖页、返回来源、受信域） | `OfficialSeatPage` + `OfficialSeatActivity`：只放行 wvpn/cas/portal 三个校内 HTTPS 域；禁 file/content、混合内容拒绝、外部 scheme 拦截 | 上游用 WebView 盖整页；小勤是独立 Activity，顶部常驻「官方页面 · 域名」提示，登录与选座都由用户在学校页面内完成，不注入凭据、不代点预约 |
| 课程备注 | `CourseNotes` + 课程详情弹窗「我的笔记」 | 上游是课程笔记模块；小勤按课名存一段纯文本，同步不覆盖 |

不采用的：上游 `KaoyanRecommend`（择校推荐）按其源码注释用的是未逐条核实的分数线，用户已明确不要；U净、学习通座位属不同服务商，不照搬。
