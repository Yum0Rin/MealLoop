# MealLoop — 拍一张，自动识别（原生 Android 客户端 + FastAPI 后端）

MealLoop 是一个**原生 Android 客户端**作品：用户拍一张购买收据或食物照片，后端按来源走两套识别通道（收据 OCR / 食物 VLM）返回结构化预览，确认或修正后入餐次，不用逐项填写。只在低置信时，于餐后报告里内联问一次，请用户顺手确认或修正，并把修正记住、写回、用到下一餐建议上。

- 产品代号：MealLoop
- 形态：**Java 手写的原生 Android 客户端**（无 Gradle 模板、无 WebView 壳）+ **FastAPI JSON 后端** + SQLite
- 定位：独立原型，**不冒充 ODYSS**，不使用其品牌、素材、截图、文案、配色或 UI
- 识别来源：`kind=receipt` 购买收据 → 收据 OCR 模型；`kind=food` 食物照片 → 食物 VLM 模型；两路模型、请求协议、解析器互相独立
- 红线：**不要求逐项填写；选图 → 自动识别 → 预览确认**；忽略追问 = 接受当前结果
- 追问形态：仅餐后报告内联卡片，**不推送、不弹模态、不自动聚焦**
- 图片由用户主动提供：拍一张收据或食物照片，自动识别，不用逐项填写

> **仓库范围（公开作品集版）**：包含后端与原生 Android 源码、测试、本机演示 APK、项目文档、UE 稿与节选截图。
> 因体积或安全原因**不包含**：云端版 APK（内含部署地址与访问口令）、演示视频、历史版本快照、早期网页原型、模拟器回归截图与录屏素材；这些仅保留在本地交付包。

---

## 架构

```
原生 Android 客户端 (Java, android-native/)
  │  HttpURLConnection → JSON，BASE 在构建时注入：
  │    本机演示包 = http://127.0.0.1:8010
  │    云端交付包 = https://<部署域名>
  ▼
FastAPI 后端 (app/)  ── SQLite 单文件 demo.db（标准库 sqlite3）
  ├─ core/config.py      环境变量配置（文本模型 / 食物 VLM / 收据 OCR）
  ├─ core/db.py          schema、种子数据、连接、重置
  ├─ routers/            按领域拆分的路由（today / planning / meals / chat / system）
  ├─ services/recognition.py  双通道图片识别（收据 multipart OCR + 食物 VLM，各自协议 / 解析器）
  ├─ services/meal_service.py 目标、餐次视图、反馈闭环、补记
  ├─ services/demo_data.py    历史演示数据
  ├─ schemas/models.py   请求体模型
  ├─ nutrition_agent.py  内置营养估算智能体（火山方舟免费模型 + 离线规则兜底）
  ├─ ask_agent.py        「问问」对话与指令解析（改目标 / 补记一餐 / 粘贴训练计划）
  ├─ fooddb.py           中式菜肴与食材营养库（估算与候选来源）
  └─ qer.py              QER 评分口径单一来源（评分、说明弹窗、问答引用同一份）
```

客户端**只调 `/api/*`**，后端不渲染任何页面；界面全部由 Java 构建 View 与 Canvas 自绘（`RingView`、`TrendLineView`、`MonthRingView`、`QerPillarView`、`ReorderList` 等）。

---

## 界面地图（与 UE 稿、演示视频章节对应）

| 屏 | 内容 | 关键行为 |
| --- | --- | --- |
| 今日 | 页头（日期 / 今天 N 餐 · kcal / 看历史 / 调整顺序）+ 今日摄入同心环 + 今日分析 QER + 下一餐 + 餐次列表 | 整页没有「记录」按钮；碳水超目标显示真实百分比与超出克数 |
| 调整顺序 | 今日四个模块上下拖动排序（抬起即换序，无需长按），右上「恢复默认」 | 顺序存本机 `SharedPreferences`，冷启动保持 |
| 餐次列表 | 「今天吃了什么」逐餐：时间、菜名、来源·热量、置信度%，待确认带徽标 | 点任一餐进餐后详情 |
| 餐后详情 | QER 餐次评分（Q/E/R 三项 + 满分 100）、识别到的食材、分享卡片 | 详情页是修正与撤回的发生地 |
| 单击改宏量 | 详情页单击数值弹「修改碳水」等输入框，取消 / 保存 | 保存走 `POST /api/meal-edit`，改完可撤回 |
| 撤回 | 撤回后 QER 三项随之重算（例：68/62/72 → 49/92/88） | `POST /api/undo`，撤回后保留滚动位置 |
| QER 规则 | 「QER 是什么？」说明弹窗：质量 / 能量 / 节律 + 详细规则 | 打分口径与 `app/qer.py` 一致；弹窗文案是客户端另写的一份硬编码，改规则要两处同步 |
| 添加一餐（图片识别） | 选择来源：购买收据 / 食物照片 → 选图（系统相册 + 内置示例图）→ 上传识别 → 预览 → 确认/修正 → 入餐次 | 走 `POST /api/recognize` 与 `POST /api/meals/from-image`；预览不落库，可反复改 |
| 手动补记 | 吃了什么、在哪吃的、热量 / 蛋白 / 碳水 / 脂肪；可留空由智能体补全 | 识别不准或不想拍照时的手动兜底；提交后 toast「已补上这一餐」并直接跳进该餐详情页 |
| 数据 | 月历 + 趋势图（QER / 摄入 / 时间，近 7 天 / 近 30 天）+ 整体走势文字 | 趋势按实际区间缩放；按住折线看某一天 |
| 问问 | 预设提问、历史、自由输入（改目标 / 补记一餐 / 粘贴一段训练计划） | `POST /api/ask`，解析结果真写库并计入当天 |
| 设置 | 目标与节奏、健康目标、吃饭节奏、高级计划、询问方式、一天最多问几次、清空演示数据 | 改动即存并回「已保存」；清空走 `POST /api/reset-demo` |

### 界面预览

| 今日 | 餐后详情 | 识别预览 |
| --- | --- | --- |
| <img src="docs/screenshots/app-today.png" width="240"> | <img src="docs/screenshots/app-meal4.png" width="240"> | <img src="docs/screenshots/ue-ml-a13.png" width="240"> |

| 趋势 | 设置 | 添加一餐 |
| --- | --- | --- |
| <img src="docs/screenshots/app-metrics.png" width="240"> | <img src="docs/screenshots/app-settings.png" width="240"> | <img src="docs/screenshots/ue-ml-a12.png" width="240"> |

> 图片位于 `docs/screenshots/`，来自客户端整屏截图与 UE 稿示意屏；完整 13 屏见 `MealLoop-App-UE稿.html`。

---

## 已落地状态

> 口径：**已落地** = 客户端与后端代码都能对上，且在真机/模拟器录屏里出现过。

| 功能 | 状态 | 证据 |
| --- | --- | --- |
| 今日模块顺序可调 | 已落地 | 今日页「调整顺序」+ `ReorderList` / `MODULE_LABELS` |
| 营养同心环 + 真实百分比 + 超出克数 | 已落地 | `RingView`、今日摄入卡 |
| QER 三项评分与规则说明 | 已落地 | 打分逻辑单一真源 `app/qer.py`；弹窗文案在 `MainActivity.showQerHelp()` 另写一份，口径一致但**需人工同步**（已知维护风险） |
| 单击编辑食材 / 热量 / 宏量 | 已落地 | 详情页单击数值格弹输入框 → `POST /api/meal-edit`（`macroCell` 用 `setOnClickListener`，全库无 `GestureDetector`/`onDoubleTap`） |
| 修正与撤回 | 已落地 | `POST /api/feedback`、`POST /api/undo`，撤回后重算并保留滚动位置 |
| 低置信内联追问（含饺子馅料形态） | 已落地 | 餐后报告内联卡 + 三选项 |
| 双通道图片识别（收据 OCR / 食物 VLM） | 已落地（真实密钥两路调用已验证；pytest 用 mock） | `POST /api/recognize` + `app/services/recognition.py`；两路独立模型配置 / 请求协议 / 解析器 |
| 图片识别确认落库 + 低置信追问闭环 | 已落地 | `POST /api/meals/from-image` → `GET /api/meal/{id}` show_ask → feedback → undo；pytest 覆盖 |
| 手动补记 + 智能体补全营养 | 已落地 | `POST /api/meals/new` + `nutrition_agent.py` |
| 漏记检查（按时间内联，可点「没有」） | 已落地 | `POST /api/gap` |
| 对话式指令（改目标 / 补记 / 粘贴计划） | 已落地 | `POST /api/ask`、`ask_agent.py` |
| 高级计划（训练日 / 一周排期 / 预设保存） | 已落地 | `/api/plan`、`/api/presets*` |
| 趋势与依从性统计、CSV / JSON 导出 | 已落地 | `TrendLineView`、`/api/metrics`、`/api/export.csv|json` |
| 询问额度 1–3 与「不限制」、永久关闭 | 已落地 | `POST /api/settings`，`ask_daily_limit=0` 按不限处理 |
| 一键重置演示 | 已落地 | `POST /api/reset-demo` |

触发条件（四条件同时满足才开口）：

```
confidence < 0.75
OR uncertainty IN ('texture', 'composition')
AND 影响当天报告
AND 当天未追问过
AND 用户未关闭
```

卡片标题两类：
- 糊状 / 混合类：「我们识别为「XXX」，对吗？」
- 饺子 / 有馅类：「「XXX」的馅料看不出来，会影响蛋白质和脂肪估算。」

---

## 技术栈

- 客户端：**原生 Android / Java**，`aapt + javac + d8 + apksigner` 手搓打包（`build-apk.ps1`），未用 Gradle 模板；中文字体用 `assets/fonts` 内置（衬线中文 + Latin 混排）
- 后端：**Python + FastAPI**、**SQLite**（标准库 `sqlite3`，单文件 `demo.db`）
- 通信：HTTP JSON，客户端 `Api.java` 薄封装（线程池 + 主线程回调）
- 运行依赖：`fastapi`、`uvicorn[standard]`、`python-multipart`（图片上传）；开发 / 测试：`pytest`、`httpx`（见 `requirements-dev.txt`）
- 拖拽排序、同心环、趋势线、月历、QER 柱都是**自绘控件**（`ReorderList` / `RingView` / `TrendLineView` / `MonthRingView` / `QerPillarView`）。源码树里另有一份早期试用的第三方拖拽控件（`com/tsiemens/dynamiclistview`，Apache-2.0），**全库无引用、未参与渲染**，交付包已剔除；界面里的拖拽行为来自自写的 `ReorderList`

---

## 运行方式

```powershell
# 1) 起后端（项目根目录）
pip install -r requirements.txt
python -m uvicorn app.main:app --port 8010
# 或 .\run.ps1

# 2) 装客户端
android-native\build-apk.ps1          # 重新构建 APK（可选，仓库已带 MealLoop-debug.apk）
adb install -r android-native\MealLoop-debug.apk

# 3) 让客户端能访问本机 8010
adb reverse tcp:8010 tcp:8010
```

首次启动后端会自动建库并写入种子用户与四餐数据。健康检查：`GET /health`。

```powershell
# 4) 测试（pytest + FastAPI TestClient，临时 DB，不触网）
pip install -r requirements-dev.txt
python -m pytest -q
```

### 云端形态（部署到服务器，让所有装 app 的人都能用到真智能体）

客户端的服务器地址在**构建时注入**，所以一份源码能出两种包：

```powershell
# 本机演示包（默认，连 127.0.0.1:8010）
android-native\build-apk.ps1 -Out MealLoop-debug.apk

# 云端交付包（连部署方的服务器，地址与访问口令一起注入）
android-native\build-cloud-apk.ps1 -Base https://<部署域名> -Token <访问口令> `
                                  -Out MealLoop-cloud.apk
```

包里两个 APK 的区别（**别装错**）：

| APK | 连哪 | 谁用 |
| --- | --- | --- |
| `MealLoop-cloud.apk` | 部署方服务器（地址与访问口令已内置在包内） | **面试官装这个**：装上就是真智能体，不用配任何东西 |
| `MealLoop-debug.apk` | `http://127.0.0.1:8010`（装机自己的本机） | 只在自己机器上跑源码时用；装到别人手机上必然连不上 |

服务器侧（详见 `deploy/deploy.md`，含 Docker / systemd / Nginx 反代三套）：

```bash
# 服务器上的环境变量（/etc/mealloop/mealloop.env，chmod 600）
ARK_API_KEY=<火山方舟密钥>                # 文本智能体 + 食物 VLM 兜底密钥
MEALLOOP_FOOD_MODEL=<食物 VLM 模型名>     # 可选，默认 doubao-seed-2-1-lite-260915
MEALLOOP_FOOD_API_KEY=<食物 VLM 密钥>     # 可选，不填则复用 ARK_API_KEY
DEEPSEEK_API_KEY=<DeepSeek 密钥>          # 收据 OCR 模型密钥
MEALLOOP_RECEIPT_MODEL=<收据 OCR 展示名>  # 可选，默认 deepseek-ocr（仅展示，不随请求发送）
MEALLOOP_RECEIPT_API_KEY=<收据 OCR 密钥>  # 可选，不填则复用 DEEPSEEK_API_KEY
MEALLOOP_STRICT_MODEL=1                   # 模型不可用时明确报错，不回落规则
MEALLOOP_TOKEN=<访问口令>                 # 客户端请求头 X-MealLoop-Token
MEALLOOP_RATE_LIMIT=60                    # 每 IP 每分钟请求上限
```

`GET /health` 会返回当前形态（`model.mode` = `strict` / `fallback`）与两路识别模型配置摘要（只报模型名 / 密钥是否就位，不回显密钥），部署后一眼可查。

### 智能体与模型密钥

「今日分析 / 下一餐 / 趋势复盘 / 补记估算 / 问问」与「收据 / 食物照片识别」背后是三套可独立配置的模型通道：

- **文本智能体**：`ARK_API_KEY` + `MEALLOOP_AGENT_MODEL`（默认 `doubao-seed-2-1-lite-260915`）；没有密钥时走本地规则，接口不报错。
- **食物照片 VLM**：`MEALLOOP_FOOD_API_KEY`（不填复用 `ARK_API_KEY`）+ `MEALLOOP_FOOD_MODEL`（默认 `doubao-seed-2-1-lite-260915`；旧的 `doubao-1-5-vision-pro-32k-250115` 已下线，真实调用返回 404）+ `MEALLOOP_FOOD_API_URL`；请求为 OpenAI 兼容多模态 messages（含 `FOOD_SYSTEM_PROMPT`）。
- **购买收据 OCR**：`MEALLOOP_RECEIPT_API_KEY`（不填复用 `DEEPSEEK_API_KEY`）+ `MEALLOOP_RECEIPT_API_URL`（默认 `https://api.deepseek.com/v1/tools/ocr`）；真实接口是 multipart/form-data，只发 `purpose=text_recognition` 与 `file`，**没有 model / prompt / response_format 参数**；`MEALLOOP_RECEIPT_MODEL`（默认 `deepseek-ocr`）仅作展示标签，不随请求发送。
- **图片识别没有密钥时明确返回 503**，不会返回假结果；模型失败时：严格模式报错，非严格模式回落并标 `source=rule`（`model` 留空，带 warnings），不拿规则结果冒充模型输出。
- 模型超时 / 报错时文本智能体自动回落规则，不影响页面打开。

> 密钥**不在本资料包里**，由部署方在服务器上配置，避免随包扩散。
> 包内的 `MealLoop-cloud.apk` 是**严格模式**构建：服务器上模型不可用时，接口直接报
> 「智能体暂时不可用」，不会拿规则结果冒充智能体输出。

### 两种运行形态（云端形态：密钥只放服务器，智能体不许静默降级）

| | 本机演示形态（默认） | 云端形态（公网部署） |
| --- | --- | --- |
| 开关 | 不设任何环境变量 | `MEALLOOP_STRICT_MODEL=1` + `MEALLOOP_TOKEN` + `MEALLOOP_RATE_LIMIT` |
| 客户端连哪 | `http://127.0.0.1:8010`（本机后端） | `https://<部署域名>`（服务器上的后端） |
| 模型不可用时 | 回落本地规则，页面照常能开 | **明确报错**：接口返回 `source=error`，页面显示「智能体暂时不可用」，**不给规则结果冒充智能体输出** |
| 访问控制 | 无（只监听本机） | 访问口令 `X-MealLoop-Token`；每 IP 每分钟限流；`/api/reset-demo` 必须带口令 |
| 谁拿得到额度 | 只有本机 | 装了这个 app、且拿到访问口令的人 |

云端形态为什么必须开严格模式：智能体输出一旦悄悄回落规则，页面看起来照样有「分析」，
但那不是模型给的——对方看到的是假智能体，模型故障也被悄悄掩盖了。
本机形态保留兜底，是为了断网/没密钥时演示还能走完。

> 交付给对方的源码里**没有密钥**：对方自己跑起来只能走本地规则；
> 要完整体验请用**云端版 APK** 连部署方的服务器（见 `deploy/deploy.md`）。

### 重置演示

```powershell
Invoke-RestMethod -Method Post http://127.0.0.1:8010/api/reset-demo
```

或停服后删除 `demo.db`（**不要在服务运行中直接删**：当前进程不会自动重建 schema）。

---

## 主要接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | 健康检查 |
| GET | `/api/today` | 今日页一次性数据（user / summary / qer / totals / targets / macro / nutrients / rhythm / gap / meals） |
| GET | `/api/meal/{id}` | 餐后报告与食材行 |
| GET | `/api/metrics?days=` | 趋势与依从性统计 |
| GET | `/api/day/{day}` | 日历某一天 |
| GET | `/api/goals` | 目标怎么定的（说明弹窗与问答共用） |
| GET | `/api/insight`、`/api/trend-insight?days=` | 今日分析、整体走势文字 |
| POST | `/api/onboarding`、`/api/profile`、`/api/training-day` | 画像、健康约束、训练日 |
| GET | `/api/onboarding/plan?sex=` | 新手引导的目标推荐 |
| POST | `/api/feedback` | `{meal_id, action, corrected_title?}`；`action=deny` 必须带非空 `corrected_title`，否则 400 |
| POST | `/api/meal-edit` | `{meal_id, field, value, item_index?}`，改菜名 / 份量 / 热量 / 蛋白 / 碳水 / 脂肪 |
| POST | `/api/undo` | `{meal_id?}`，撤回该餐上一步修正 |
| POST | `/api/recognize` | multipart：`file` 图片 + 表单 `kind=receipt\|food`；返回结构化预览，**不落库** |
| POST | `/api/meals/from-image` | 把图片识别预览（可修正）确认入餐次；字段含 `kind / title / meal_type / eaten_time / items / calories / confidence / uncertainty / recognition_source` |
| POST | `/api/meals/new` | 手动补记（字段可留空，由营养智能体补全；可选 `items / confidence / uncertainty`） |
| POST | `/api/gap` | `{action: none|drink|snack|fruit|other, title?}` 漏记补一点 |
| GET / POST | `/api/settings` | 追问开关、每日额度（`0` = 不限制）、漏记检查开关 |
| GET / POST | `/api/plan`、`/api/presets`、`/api/presets/{id}/apply`、`/api/presets/{id}/delete` | 高级计划与预设 |
| POST | `/api/ask`、`/api/ask/history`、`/api/ask/history/{id}/load` | 「问问」对话与历史 |
| GET | `/api/stats`、`/api/export.csv`、`/api/export.json` | 统计与导出（CSV 带 UTF-8 BOM） |
| POST | `/api/reset-demo` | 重置演示数据 |

---

## 目录结构

```
meal-loop/
├─ app/                      # FastAPI 后端（纯 JSON API，不渲染页面）
│  ├─ main.py                # 应用装配（中间件 / 异常处理 / 挂路由）
│  ├─ core/                  # config.py（环境变量）+ db.py（SQLite）
│  ├─ routers/               # today / planning / meals / chat / system
│  ├─ services/              # recognition.py（双通道识别）+ meal_service.py + demo_data.py
│  ├─ schemas/               # Pydantic 请求模型
│  ├─ fooddb.py  qer.py      # 食物库 / QER 口径
│  ├─ nutrition_agent.py     # 营养估算智能体
│  └─ ask_agent.py           # 问问与指令解析
├─ tests/                    # pytest + TestClient（临时 DB，模型 mock，不触网）
├─ android-native/           # 原生 Android 客户端
│  ├─ java/com/mealloop/app/ # MainActivity + 自绘控件
│  ├─ res/  assets/fonts/  assets/samples/  AndroidManifest.xml
│  ├─ build-apk.ps1  build-cloud-apk.ps1  debug.keystore
│  └─ MealLoop-debug.apk     # 可直接安装（连本机 8010）
├─ deploy/                   # 云端部署件（Dockerfile / compose / systemd / nginx / 环境变量样例）
├─ docs/screenshots/         # README 用界面截图（节选）
├─ 验收/                      # 路由清单与改前改后对比
├─ MealLoop-App-UE稿.html    # UE 设计画布
├─ 项目说明.md / 验证记录.md / 验收记录-去硬件改图片识别与工程化-2026-12-25.md
├─ UI审查-去AI味-2026-12-25.md / 需求清单-2026-12-13.md / 饮食计划导入-产品方案-2026-12-13.md
├─ requirements.txt  requirements-dev.txt  run.ps1  pack_delivery.py
└─ .gitignore
```

---

## 演进说明（不藏）

第一版为了快速验证交互，用 FastAPI + Jinja2 做了一个网页原型；确认闭环成立后，把界面**全部重写为原生 Android 客户端**——网页上那套交互体验不对（改值要双击、拖拽和自绘圆环都别扭），原生版改成**单击弹层改值** + 拖动即抬起排序 + 自绘圆环与趋势线。网页原型的前端源码、截图与旧 UE 稿已整体移入 `隔离-web版/`，后端也已摘掉 9 个 HTML 页面路由，现在只有 JSON API。想回滚看网页版，按 `隔离-web版/README.md` 三步走。

---

## 2026-12-25 改造：图片识别双通道 + 工程化

- 产品入口改为「用户提供图片」：购买收据走收据 OCR，食物照片走食物 VLM，两路模型 / 请求协议 / 解析器独立。
- 后端 `app/main.py` 从 89KB 单文件拆为 `core/`、`routers/`、`services/`、`schemas/`；原有 32 条路由（31 条 `/api/*` + `/health`）全部保留，新增 `POST /api/recognize` 与 `POST /api/meals/from-image`。
- 新增 `tests/`（pytest，51 项全绿）；新增 `UI审查-去AI味-2026-12-25.md` 与 `验收记录-去硬件改图片识别与工程化-2026-12-25.md`。
- 两路真实模型调用已验证：食物 VLM 默认 `doubao-seed-2-1-lite-260915`，收据 OCR 走 DeepSeek `/v1/tools/ocr` multipart；结果见 `验证记录.md` 15.10。
- 线上服务器本轮未改动；部署步骤见 `deploy/deploy.md`。

---

## 边界声明

- **独立原型**：MealLoop 与 ODYSS 无隶属、合作或授权关系；不使用其商标、Logo、截图、文案、配色、图标、代码或非公开素材。
- **不逆向**：不反编译 APK、不脱壳、不抓私有接口；只参考公开产品页与官方支持文档。
- **数据边界**：只使用合成种子数据；上传图片只在内存中校验并送识别模型，不落盘；不接真实用户数据；数据落在本地 `demo.db`。
- **能力边界**：不依赖硬件；图片由用户主动提供，识别走可配置的收据 OCR / 食物 VLM 模型；不做推送、支付、订阅、医疗诊断。
- **演示边界**：单用户、无鉴权、仅监听 127.0.0.1，不要直接暴露到公网。
- **公网部署边界**（云端形态）：服务跑在部署方服务器上，`ARK_API_KEY` 只存在服务器环境变量里，
  交付包内不含密钥；接口带访问口令与每 IP 限流，`/api/reset-demo` 必须带口令；
  演示数据是合成种子数据、不含任何真实用户数据，但云端共享同一份 `demo.db`，
  多个人同时用会看到同一份演示数据（这是 demo 的已知取舍，不是多租户产品）。

---

## 交付材料

交付分两层：**包外**是邮件直接附件、不用解压就能看的成品；**包内**是拿到手要跑代码 / 看实现时才用的素材。下表描述完整交付包；本仓库只收录源码、测试、文档、UE 稿、节选截图与本机演示 APK。

| 文件 / 目录 | 位置 | 用途 |
| --- | --- | --- |
| `杜奕煊-简历.pdf` | 包外附件 | 一页简历，单页、含文字层，可被简历解析系统读取 |
| `项目说明.pdf` | 包外附件 | 本说明的排版版（XeLaTeX 排版，6 页，含文字层） |
| `演示视频-MealLoop-6分07秒.mp4` / `.srt` | 包外附件 | 6 分 07 秒客户端录屏，已降噪 + 烧入中文字幕，附外挂字幕 |
| `MealLoop.zip` | 包内 | 后端与 Android 源码、APK、App 版 UE 稿、README、验证记录、项目说明源文件（md/tex）、运行脚本 |
| `项目说明.md` | 项目内 | 面向面试官与技术负责人：背景、能力对应、演示视频章节、实现范围与边界（PDF 的源文件） |
| `验证记录.md` | 项目内 | 客户端与接口验收结果、本轮已修缺陷、已知边界 |
| `MealLoop-App-UE稿.html` | 项目内 / 包内 | UE 设计画布：11 屏真实客户端画面 + 逐屏布局/入口/规则标注 + 跳转关系，可导出「页面图 / UE 标注图」两类 PNG |
| `android-native/MealLoop-debug.apk` | 原生 Android 客户端安装包（连本机 8010；装到别人手机上连不上） |
| `android-native/MealLoop-cloud.apk` | **云端版客户端安装包（不进本仓库）**：连部署方服务器 = 完整智能体体验，地址与访问口令已内置；需用 `android-native/build-cloud-apk.ps1` 自行构建 |
| `deploy/` | 云端部署件（部署方用）：Dockerfile / compose / systemd 单元 / Nginx 反代 / 部署手册 / 环境变量样例 |
| `android-native/演示录制/` | 11 段分屏录屏，UE 稿的屏源，也是「真机跑过」的证据 |
| `演示视频-MealLoop-6分07秒.mp4` / `.srt` | 6 分 07 秒客户端录屏：今日页、QER、今日分析、手动补餐（香蕉→芒果）、分享卡片、小组件排序、问问、高级计划、新手引导、食物修改；已降噪 + 烧入中文字幕 |
| `任务状态.md` | 实现与验收的进度留痕 |
| `饮食计划导入-产品方案-2026-12-13.md` | 下一阶段：把「饮食计划」导入为待确认餐次的产品与技术方案 |

---

## 相关文档

- 饮食计划导入方案：`./饮食计划导入-产品方案-2026-12-13.md`
- 验收记录：`./验证记录.md`
- UE 稿：`./MealLoop-App-UE稿.html`
