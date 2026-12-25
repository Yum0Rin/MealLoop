# MealLoop 云端部署手册

> 目标：后端常驻在一台公网云服务器上，**所有装了 App 的人都能连到真智能体**；
> 后端源码照常交付给对方看，但**密钥永远不进交付包、也不进代码仓库**。
>
> 本文只讲部署。App 怎么连、改哪些文件，见 `../README.md` 与本文第 10 节。

---

## 1. 整体结构

```
手机上的 App  ──HTTPS──▶  nginx（443，TLS 终止，口令请求头透传）
                               │  X-Forwarded-* / X-Real-IP / X-MealLoop-Token
                               ▼ 127.0.0.1:8010
                        uvicorn（FastAPI，app.main:app）
                               │  ← 在这里校验访问口令（比对服务器 env 的 MEALLOOP_TOKEN）
                               ├─ demo.db（SQLite，落在挂载卷里）
                               ├─ 文本智能体（ARK_API_KEY，只在服务器 env 里）
                               ├─ 食物 VLM（MEALLOOP_FOOD_MODEL / MEALLOOP_FOOD_API_KEY 或 ARK_API_KEY）
                               └─ 收据 OCR（MEALLOOP_RECEIPT_MODEL / MEALLOOP_RECEIPT_API_KEY 或 DEEPSEEK_API_KEY）
```

- 后端只监听 `127.0.0.1:8010`，公网入口只有 nginx。
- 模型密钥只存在于**服务器的环境变量**里；服务器 env 不进 Git、不进交付包。
- App 里只有**后端地址**和**访问口令**，没有模型密钥。

## 2. 服务器要求

| 项 | 最低 | 说明 |
| --- | --- | --- |
| 系统 | Ubuntu 22.04 / Debian 12 | systemd + nginx 的现成文档最多 |
| 配置 | 1 核 1G / 2G 内存 | FastAPI + SQLite 很轻；模型调用在云上，不占本机 |
| 磁盘 | 10G | 主要是镜像与日志 |
| 网络 | 开放 80 / 443 | 80 给 certbot 验证与跳转，443 给 App |
| 域名 | 一个二级域名即可 | 例：`mealloop.example.com` |

安全组/防火墙只放行 22 / 80 / 443，**不要**把 8010 暴露到公网。

```bash
sudo ufw allow OpenSSH && sudo ufw allow 'Nginx Full' && sudo ufw enable
```

## 3. 域名与 HTTPS

Android 9（API 28）以后默认禁止明文 HTTP，所以云端必须用 HTTPS。

```bash
# 1) 域名 A 记录指向服务器公网 IP（例：203.0.113.10）
# 2) 装 nginx + certbot
sudo apt update && sudo apt install -y nginx certbot python3-certbot-nginx
# 3) 签证书
sudo certbot certonly --nginx -d mealloop.example.com
```

反代配置见同目录 `nginx-mealloop.conf`（TLS 终止、转发头、访问口令透传）：

```bash
sudo cp deploy/nginx-mealloop.conf /etc/nginx/conf.d/mealloop.conf
sudo sed -i 's/mealloop.example.com/你的域名/g' /etc/nginx/conf.d/mealloop.conf
sudo nginx -t && sudo systemctl reload nginx
```

**这份 nginx 文件里没有、也不该有口令真值**：它只把 `X-MealLoop-Token` 请求头透传给后端，
校验口令的是后端（比对服务器 env 里的 `MEALLOOP_TOKEN`）。原因很直接——这份文件会原样进交付包，
口令写进去就等于公开。改口令只改服务器 env 并重启后端，nginx 不用动。

### 3.1 没有域名时：直接用公网 IP（Let's Encrypt 的 shortlived 证书）

不想买域名、也不想备案时，可以只用服务器公网 IP 出 HTTPS——但有两个硬条件：

1. **安全组必须放通 80 / 443**（只放 443 不行，ACME 验证走 80）；
2. Let's Encrypt 现在给 **IP 标识符**发证只能用 **shortlived** profile
   （classic / tlsserver 都只允许 DNS 标识符，会被 LE 直接拒单：
   `Default profile does not permit IP address identifiers`）。

shortlived 证书的有效期只有 **160 小时（约 6.6 天）**，所以自动续期不是可选项。

```bash
# 1) 装 acme.sh
curl https://get.acme.sh | sh -s email=你的邮箱

# 2) 给 nginx 开挑战目录（webroot 模式，不用停 nginx）
sudo mkdir -p /var/www/acme/.well-known/acme-challenge
sudo chmod -R 755 /var/www/acme

# 3) 签 IP 证书（--keylength ec-384 是 IP 证书的硬要求）
~/.acme.sh/acme.sh --issue --server letsencrypt --keylength ec-384 \
                   --cert-profile shortlived --webroot /var/www/acme -d <公网IP>

# 4) 装进 nginx 并挂自动重载
~/.acme.sh/acme.sh --install-cert -d <公网IP> --ecc \
                   --key-file /etc/nginx/ssl/mealloop.key \
                   --fullchain-file /etc/nginx/ssl/mealloop.crt \
                   --reloadcmd "systemctl reload nginx"

# 5) 续期：每 12 小时一次（--force 强制重签，失败保留旧证书）
#    systemd timer 单元见 nginx-mealloop.conf 末尾「变体 B」段
```

nginx 侧要用「变体 B」那份 80 端口块（`server_name` 写 IP、挑战目录指向 `/var/www/acme`），
`nginx-mealloop.conf` 末尾已经写好了，直接抄。

> 客户端要连的是 `https://<公网IP>`（不是域名）。HTTPS 证书里写的是 IP 标识符，
> Android 的 TLS 栈认这个，系统信任 LE 根证书即可，不需要额外配置。

## 4. 部署方式 A：Docker Compose（推荐）

```bash
# 1) 拿代码（仓库根目录）
git clone <repo> /opt/mealloop && cd /opt/mealloop

# 2) 真配置：只留在这台服务器上
cp deploy/.env.example deploy/.env
chmod 600 deploy/.env
sudo vi deploy/.env          # 填 ARK_API_KEY / DEEPSEEK_API_KEY 与 MEALLOOP_TOKEN（按需再填两路识别专用 key）

# 3) 起服务
docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml logs -f
```

要点：

- `deploy/docker-compose.yml` 只把 8010 映射到 `127.0.0.1`，公网流量只能走 nginx。
- `MEALLOOP_STRICT_MODEL=1` 在 compose 里写死，避免漏配。
- 镜像里 `app/` 放在 `/srv/mealloop/app`，`demo.db` 因此落在 `/srv/mealloop/demo.db`，
  再用软链指到卷 `/srv/mealloop/data/demo.db`——**后端源码不用改一行**。
- 重建容器不丢数据：卷 `mealloop-data` 才是数据所在。

## 5. 部署方式 B：systemd + venv（不用 Docker）

```bash
sudo useradd -r -s /usr/sbin/nologin mealloop
sudo mkdir -p /opt/mealloop && sudo chown -R mealloop:mealloop /opt/mealloop
# 把仓库内容放进 /opt/mealloop（含 app/ 与 requirements.txt）
sudo -u mealloop python3 -m venv /opt/mealloop/.venv
sudo -u mealloop /opt/mealloop/.venv/bin/pip install -r /opt/mealloop/requirements.txt

sudo install -d -m 700 /etc/mealloop
sudo vi /etc/mealloop/mealloop.env     # 内容同 deploy/.env.example
sudo chmod 600 /etc/mealloop/mealloop.env

sudo cp deploy/meal-loop.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now mealloop
systemctl status mealloop && journalctl -u mealloop -f
```

`meal-loop.service` 已经把 `User=` 设成非 root 的 `mealloop`，`EnvironmentFile` 指向
`/etc/mealloop/mealloop.env`，并加了 `ProtectSystem=strict` 等加固项。

## 6. 密钥与口令怎么放

### 模型密钥（三套独立通道）

| 通道 | 环境变量 | 默认 / 兜底 |
| --- | --- | --- |
| 文本智能体（营养估算 / 下一餐 / 趋势 / 问问） | `ARK_API_KEY` + `MEALLOOP_AGENT_MODEL` | 默认 `doubao-seed-2-1-lite-260915`；无 key 走本地规则 |
| 食物照片 VLM（`POST /api/recognize kind=food`） | `MEALLOOP_FOOD_API_KEY` + `MEALLOOP_FOOD_MODEL` + `MEALLOOP_FOOD_API_URL` | key 不填复用 `ARK_API_KEY`；模型默认 `doubao-seed-2-1-lite-260915`（旧 `doubao-1-5-vision-pro-32k-250115` 已下线） |
| 购买收据 OCR（`POST /api/recognize kind=receipt`） | `MEALLOOP_RECEIPT_API_KEY` + `MEALLOOP_RECEIPT_API_URL`（+ 展示标签 `MEALLOOP_RECEIPT_MODEL`） | key 不填复用 `DEEPSEEK_API_KEY`；URL 默认 `https://api.deepseek.com/v1/tools/ocr`；请求为 multipart 的 `purpose=text_recognition` + `file`，**无 model / prompt 参数**，`MEALLOOP_RECEIPT_MODEL`（默认 `deepseek-ocr`）仅展示不发送 |

- 只写进**服务器**的 env 文件（`deploy/.env` 或 `/etc/mealloop/mealloop.env`），权限 `600`。
- 文本智能体的读取顺序：`ARK_API_KEY` 环境变量 → 包内 `ark_key.txt` → `~/.paseo/volc-ark-apikey.txt`。
  **云端只用第一种**，后两种是本机开发的兜底，不要往服务器上放。
- 交付包、Git 仓库、APK 里都不应该有这些密钥。打包脚本会扫包，出现真值直接判失败。
- 两路图片识别**没有密钥时 `POST /api/recognize` 返回 503 明确报错**，不会返回假结果。
- 验证配置是否就位：`curl https://<域名>/health` 看 `recognition.food.key_present` / `recognition.receipt.key_present`（只报布尔值，不回显密钥）。

### 访问口令 `MEALLOOP_TOKEN`

```bash
openssl rand -hex 24          # 生成一串随机十六进制
```

- 设置后，`/api/*` 需要请求头 `X-MealLoop-Token`；`/health` 免鉴权（给探活用）。
- 客户端把这个口令**编进 APK**（`build-cloud-apk.ps1 -Token`）。
- 口令一旦编进 APK，任何拿到 APK 的人都能反解出来——它防的是随手刷接口和看客，
  **不是**用户级鉴权。真正的兜底是限流（见第 8 节）和网关侧的路由收口（见第 9 节）。
- 口令真值**只存在于服务器 env**（`deploy/.env` 或 `/etc/mealloop/mealloop.env`，权限 600）。
  **不要**把它写进 `nginx-mealloop.conf`——那份文件会进交付包，写进去等于公开。
  nginx 只透传请求头，校验交给后端。
- 换口令：改服务器 env → 重启服务 → 用新口令重编 APK。

## 7. 严格模式 `MEALLOOP_STRICT_MODEL=1` 是什么意思

**宁可报错，也不给规则结果冒充智能体输出。**

- 开启后，模型调用失败（没配 key、超时、报错）时，接口**不会**静默回落到本地规则，
  而是返回明确错误：响应里 `source="error"`，并带 `error` 说明文字。
- 该规则同时覆盖**文本智能体**与**图片识别双通道**：`POST /api/recognize` 在严格模式下模型不可用返回 503；
  非严格模式回落时必须标 `source="rule"` 且 `model` 留空，绝不拿规则结果冒充模型输出。
- 客户端页面上会显示「智能体暂时不可用」，让使用者知道这次不是模型给的结论。
- 记录、统计、趋势这些**非模型**功能不受影响，App 照常可用。

什么时候开、什么时候关：

| 场景 | 建议 |
| --- | --- |
| 公网演示 / 给面试官看 | **开**（`1`）。宁可某一条智能体分析报错，也不要让人以为规则算出来的东西是模型算的 |
| 自己本机调试 | 关（`0` 或不设）。没网、没 key 也能把全流程走一遍 |
| 正式上线前压测 | 看用量再定；开了以后每次模型故障都会变成用户可见的错误 |

## 8. 限流 `MEALLOOP_RATE_LIMIT`

- 每 IP 每分钟请求上限，`0` = 不限。
- 建议值：**30**（演示版）。App 一次刷新会打几个接口，30 够正常用，够挡住随手刷。
- 配了 `MEALLOOP_TOKEN` 之后仍然要限流：口令是共享的，人人都能带着它调接口。
- 再加一道：nginx 侧 `limit_req`（见 `nginx-mealloop.conf` 注释），按 IP 限制请求速率，
  挡住单 IP 的高频请求。

## 9. `demo.db` 的位置、备份与重置

### 位置

| 部署方式 | 库文件位置 |
| --- | --- |
| Docker Compose | 卷 `mealloop-data` 里的 `/srv/mealloop/data/demo.db`（容器内 `/srv/mealloop/demo.db` 是软链） |
| systemd | `/opt/mealloop/demo.db` |

位置由 `app/core/db.py` 决定：`DB_PATH = 项目根目录/demo.db`（可用 `MEALLOOP_DB_PATH` 覆盖，测试用）。

### 备份

```bash
# Docker
docker compose -f deploy/docker-compose.yml exec mealloop \
  python -c "import sqlite3; s=sqlite3.connect('/srv/mealloop/data/demo.db'); d=sqlite3.connect('/tmp/backup.db'); s.backup(d); d.close()"
docker compose -f deploy/docker-compose.yml cp mealloop:/tmp/backup.db ./demo-backup.db

# systemd：停服后直接拷文件更稳
sudo systemctl stop mealloop && sudo cp /opt/mealloop/demo.db ~/demo-$(date +%F).db && sudo systemctl start mealloop
```

**不要在服务运行中直接删 `demo.db`**：当前进程不会自动重建 schema。

### 重置演示数据

```bash
# 需要口令（后端要求 X-MealLoop-Token）
curl -X POST https://mealloop.example.com/api/reset-demo -H "X-MealLoop-Token: $MEALLOOP_TOKEN"
```

**为什么这条路由要口令**：它会清空所有记录并重新灌演示数据，是典型的「被谁调到谁倒霉」的接口。
公网上任何人都能 POST 的话，演示数据和别人的记录会被清空。所以：

1. 后端侧：`/api/*` 一律要 `X-MealLoop-Token`（`/health` 除外）；
2. 网关侧：nginx **默认放行**这条路由（App 的「重置演示」按钮要能用，客户端会带口令），
   校验仍然在后端做。想在网关上彻底关掉它时，用 `nginx-mealloop.conf` 里那段注释掉的
   `location = /api/reset-demo { return 403; }`——**它不需要口令真值**，取消注释即可。

日常重置走 SSH（`docker compose exec` 或停服删库）更稳，不依赖公网入口开着。

## 10. 构建并下发云端版 APK

客户端的地址与口令是**构建期注入**的（`BuildConfig.java` 由构建脚本生成，源码树里不存固定值）。

```powershell
# 在 android-native 目录里，一条命令出云端包
.\build-cloud-apk.ps1 -Base https://mealloop.example.com -Token <服务器上的口令>

# 或者直接调底层脚本
.\build-apk.ps1 -Base https://mealloop.example.com -Token <口令> -Out MealLoop-cloud.apk
```

- `Base` 是 `https://` 开头时，构建脚本会自动把清单里的 `android:usesCleartextTraffic`
  从 `true` 改成 `false`（**只改构建目录里的清单副本，源码树里的 `AndroidManifest.xml` 不动**）。
- 输出：`android-native/MealLoop-cloud.apk`，`adb install -r` 即可。
- 本地演示包照旧：`.\build-apk.ps1`（默认连 `http://127.0.0.1:8010`，不带口令头）。

验证包里的地址确实换了：

```powershell
# 清单里明文开关
& "$env:ANDROID_HOME\build-tools\35.0.0\aapt2.exe" dump xmltree android-native\MealLoop-cloud.apk --file AndroidManifest.xml | Select-String usesCleartextTraffic
# dex 里的后端地址
python -c "import zipfile;print(b'https://mealloop.example.com' in zipfile.ZipFile(r'android-native/MealLoop-cloud.apk').read('classes.dex'))"
```

## 11. 常见故障排查

| 现象 | 多半是 | 怎么查 |
| --- | --- | --- |
| App 一直「网络连接失败」 | 地址写错 / 证书问题 / 端口没放行 | `curl -v https://你的域名/health`；手机上确认能打开 https 页面 |
| App 提示 `服务返回 403` | 网关上把 `/api/reset-demo` 关掉了（可选加固） | 正常现象；按第 9 节取消那段 `return 403`，或走 SSH 重置 |
| App 提示 `服务返回 401` / `403` | 口令没对上 | 服务器 `MEALLOOP_TOKEN` 与 APK 里编进去的 `-Token` 是否一致 |
| App 提示 `服务返回 429` | 触发限流 | 调大 `MEALLOOP_RATE_LIMIT`，或看是不是有人在刷接口 |
| 页面显示「智能体暂时不可用」 | 严格模式下模型不可用 | 查 `ARK_API_KEY` / `MEALLOOP_FOOD_API_KEY` / `DEEPSEEK_API_KEY` 是否配置、是否欠费；`journalctl -u mealloop` 看具体错误 |
| 图片识别返回 503「未配置…密钥」 | 对应通道没 key | 看 `/health` 的 `recognition.food.key_present` / `recognition.receipt.key_present`；按第 6 节补 `MEALLOOP_FOOD_API_KEY` / `MEALLOOP_RECEIPT_API_KEY`（或 `ARK_API_KEY` / `DEEPSEEK_API_KEY`） |
| 图片识别返回 400 | 文件类型 / 大小不合规 | 只支持 JPG / PNG / WebP，单张 ≤ 8MB；`kind` 只能是 `receipt` 或 `food` |
| nginx 502 / 503 | 后端没起来或端口不对 | `systemctl status mealloop`；`curl http://127.0.0.1:8010/health` |
| 容器起来但库是空的 / 写入报只读 | 卷没挂上 | `docker volume ls`；确认 `/srv/mealloop/data` 是卷而不是镜像里的目录 |
| 改了 `.env` 没生效 | 没重启 | `docker compose -f deploy/docker-compose.yml up -d --force-recreate` 或 `systemctl restart mealloop` |

## 12. 安全红线（照着做就不会出事）

1. 密钥只在服务器 env 里，权限 `600`，不进 Git、不进交付包、不进 APK。
2. 交付包里的源码**不含任何密钥**；无密钥时智能体走本地规则（严格模式下是明确报错）。
3. 后端只监听 `127.0.0.1`，公网只开 443。
4. `/api/reset-demo` 由后端口令校验保护；想更严可在网关上关掉该路由（**不需要**在 nginx 里写口令真值）。
5. 一定要配 `MEALLOOP_TOKEN` 与 `MEALLOOP_RATE_LIMIT`——公网上的共享口令挡不住有心人。
6. 交付包里的 APK 是**本机演示版**（连 `127.0.0.1`）；云端包由部署方用真实域名构建，
   不要把指向假域名的包发出去，那只会让人以为连不上。
