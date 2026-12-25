"""打资料包：只放对外可看的文件，演示数据与本机凭据一律不进。

交付分层（2026-12-15 v5）：
  包外（邮件直接附件，不用解压就能看）：简历 PDF、项目说明 PDF、演示视频 + 字幕
  包内（要看代码 / 跑起来才用）：后端与 Android 源码、APK、README、验证记录、UE 稿、说明源文件

v6（2026-12-16，云端部署）：
  包内新增 deploy/（Docker/compose/systemd/nginx/.env.example/deploy.md）与《部署与连接说明.md》，
  以及 android-native/build-cloud-apk.ps1（拿到域名后一条命令重编云端 APK）。
  后端源码照旧进包（对方要能看实现），但**包里一个密钥都不能有**：
  ARK_API_KEY 真值、sk- 形态的密钥、ark_key.txt / volc-ark-apikey.txt 这类密钥文件、
  demo.db、内网 IP 一律拦下。

v7（2026-12-16，云端 APK 进包口径）：
  之前「非演示版 APK 一律不进包」把**真实域名的云端 APK** 也挡在外面了——可交付时
  恰恰需要它（面试官装上就连真智能体）。现在改成只拦**假占位域名**的包：
  指向 example.com / 127.0.0.1 之类假地址的 APK 装上只会连不上，不如不给；
  指向真实域名的 `MealLoop-cloud.apk` 可以进包。
"""

import io
import os
import re
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
NAME = "MealLoop.zip"
TOP = "MealLoop"
OUT = os.path.join(ROOT, NAME)

# v5（2026-12-15）：项目说明改由 XeLaTeX 排版，PDF 与视频、简历一起放包外；包内保留 .tex / .md 源文件
DOCS = ["README.md", "项目说明.md", "项目说明.tex", "验证记录.md",
        "requirements.txt", "run.ps1", "MealLoop-App-UE稿.html"]
# 简历 PDF 不进包：与项目说明、演示视频一起作为包外直接附件，避免两处版本漂移

SKIP_DIRS = {"__pycache__", "build", "build2", ".git", "历史版本", "验收", "截图",
             "隔离-web版", "演示录制", "shots-v22", "shots-v23", "shots-v24", "shots-v25", "shots-v26"}
SKIP_EXT = {".log", ".db", ".json", ".keystore", ".idsig", ".pyc"}
# 早期试过第三方拖拽控件，最终用的是自写 ReorderList，这两个文件全库无引用，不进包
SKIP_REL = ("com/tsiemens/",)
# 真配置不进包：deploy/.env 这类文件只留在服务器上
SKIP_NAMES = {".env"}

# 模型密钥绝不进包：服务常驻在云服务器上，密钥由部署方在该服务器的环境变量 ARK_API_KEY 提供
# 下面这些是「包内禁止出现」的形态，靠 leak_scan() 逐个条目核对

# 文件名级禁止项：密钥文件、演示库都不许进包
BANNED_ENTRY_NAMES = {"ark_key.txt", "volc-ark-apikey.txt", "demo.db"}

# 文本级禁止项
BANNED_TEXT = ["39007", "C:" + chr(92) + "Users", "Users" + chr(92), "0240770", "2202400770",
               "智能量化与价值投资", "41 个接口", "资料包-2026"]

# 文本里提到密钥文件名本身也算可疑。这几处是后端/文档在说明「密钥从哪读」的路径常量，
# 不是密钥；其余任何文件里出现 ark_key.txt 一律判失败。
KEY_FILE_NAME = "ark_key.txt"
KEY_FILE_NAME_ALLOWED = ("app/nutrition_agent.py", "README.md", "验证记录.md", "deploy/deploy.md")

# ARK_API_KEY= 后跟真值（空值或占位符不算）
# 只认行内的空格与制表符：\s 会跨行，把下一行注释当成值
ARK_KEY_RE = re.compile(r"ARK_API_KEY[ \t]*=[ \t]*(\S*)")
# sk- 开头的疑似密钥
SK_KEY_RE = re.compile(r"sk-[A-Za-z0-9]{16,}")
# 内网 IP（127.0.0.1 是回环，不算泄漏）
PRIVATE_IP_RE = re.compile(
    r"\b(?:10\.\d{1,3}\.\d{1,3}\.\d{1,3}"
    r"|192\.168\.\d{1,3}\.\d{1,3}"
    r"|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})\b")

# ---- APK 进包口径（v7）----
# 只允许两种 APK：本机演示版 + 真实域名的云端版。别的名字一律不进包。
APK_DEMO_ENTRY = "android-native/MealLoop-debug.apk"
APK_CLOUD_ENTRY = "android-native/MealLoop-cloud.apk"

# 从 APK 里扒地址用（dex 里的字符串是明文，URL_RE 抓 http(s) 开头的一段）
URL_RE = re.compile(rb"https?://[A-Za-z0-9._:\-]{3,}")

# 假域名判定：占位域名、回环、本机名
PLACEHOLDER_HOSTS = {"localhost", "0.0.0.0", "::1"}
PLACEHOLDER_SUFFIX = (".example.com", ".example.org", ".example.net", ".example", ".invalid", ".test")
PLACEHOLDER_SUB = ("yourdomain", "your-domain", "your.domain", "your-site", "yoursite",
                   "mydomain", "my-domain", "placeholder", "changeme", "replace-me")


def _apk_urls(data: bytes) -> set:
    """从 APK 字节里抽出所有 http(s) 地址（解 dex / 资源后再找）。"""
    urls = set()
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as ap:
            for info in ap.infolist():
                if not info.filename.endswith((".dex", ".xml", ".txt", ".json", ".properties")):
                    continue
                for m in URL_RE.finditer(ap.read(info)):
                    urls.add(m.group(0).decode("ascii", "replace"))
    except Exception:
        pass
    return urls


def _host_of(url: str) -> str:
    h = re.sub(r"^https?://", "", url.strip())
    h = h.split("/")[0].split("@")[-1]
    h = h.split(":")[0]
    return h.lower()


def _is_placeholder_host(url: str) -> bool:
    """这个地址是不是「装上也连不上」的假域名 / 回环。"""
    host = _host_of(url)
    if not host:
        return True
    if host in PLACEHOLDER_HOSTS or host.startswith("127.") or host.startswith("192.168."):
        return True
    for s in PLACEHOLDER_SUFFIX:
        if host.endswith(s):
            return True
    for s in PLACEHOLDER_SUB:
        if s in host:
            return True
    if "." not in host:
        return True
    return False

# 文本类扩展名：这些条目逐行扫内容
TEXT_EXT = (".md", ".py", ".java", ".txt", ".ps1", ".xml", ".tex", ".html", ".srt", ".json",
            ".conf", ".yml", ".yaml", ".example", ".service", ".sh", ".ini", ".cfg")


def add_dir(z, base, rel):
    for dirpath, dirnames, filenames in os.walk(os.path.join(ROOT, base)):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for f in filenames:
            if os.path.splitext(f)[1].lower() in SKIP_EXT:
                continue
            if f.lower() in SKIP_NAMES:
                continue
            full = os.path.join(dirpath, f)
            arc = os.path.relpath(full, os.path.join(ROOT, base)).replace("\\", "/")
            if any(s in arc for s in SKIP_REL):
                continue
            z.write(full, os.path.join(TOP, rel, arc).replace("\\", "/"))


def main():
    n = 0
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as z:
        for f in DOCS:
            src = os.path.join(ROOT, f)
            if os.path.exists(src):
                z.write(src, TOP + "/" + f)
                n += 1
            else:
                print("  ! 缺文件:", f)
        add_dir(z, "app", "app")
        add_dir(z, os.path.join("android-native", "java"), "android-native/java")
        add_dir(z, os.path.join("android-native", "res"), "android-native/res")
        # 字体是客户端必需的：MainActivity 用 createFromAsset 加载 4 个 ttf，缺了就渲染不出这套排版
        add_dir(z, os.path.join("android-native", "assets"), "android-native/assets")
        for f in ("AndroidManifest.xml", "build-apk.ps1", "build-cloud-apk.ps1", "MealLoop-debug.apk"):
            z.write(os.path.join(ROOT, "android-native", f),
                    TOP + "/android-native/" + f)
        # 云端版 APK（v7）：指向真实域名的可以进包——面试官装上就连真智能体。
        # 指向 example.com / 127.0.0.1 之类假地址的**不进包**：装上只会连不上，
        # 不如只给本机演示版 + 重新构建的说明。
        cloud = os.path.join(ROOT, "android-native", "MealLoop-cloud.apk")
        if os.path.exists(cloud):
            with open(cloud, "rb") as f:
                blob = f.read()
            urls = _apk_urls(blob)
            if urls and not any(_is_placeholder_host(u) for u in urls):
                z.write(cloud, TOP + "/android-native/MealLoop-cloud.apk")
                n += 1
                print("  + 云端 APK 进包（真实域名）")
            else:
                print("  ! 跳过云端 APK（地址是占位符/回环）:", sorted(urls)[:3])
        # tools/fix_apk.py 是 build-apk.ps1 第 5 步的依赖，缺了对方就没法从源码重编 APK
        z.write(os.path.join(ROOT, "android-native", "tools", "fix_apk.py"),
                TOP + "/android-native/tools/fix_apk.py")
        z.write(os.path.join(ROOT, "android-native", "tools", "demo.py"),
                TOP + "/android-native/tools/demo.py")
        # 云端部署件：Dockerfile / compose / systemd / nginx / .env.example / deploy.md，
        # 真配置 deploy/.env 被 SKIP_NAMES 跳过
        add_dir(z, "deploy", "deploy")
        # 包内入口说明：从 deploy/ 复制到包根
        z.write(os.path.join(ROOT, "deploy", "部署与连接说明.md"),
                TOP + "/部署与连接说明.md")
    size = os.path.getsize(OUT)
    with zipfile.ZipFile(OUT) as z:
        total = len(z.namelist())
        bad = z.testzip()
    print("打包完成: %s\n  %.1f MB, %d 个条目, 校验 %s"
          % (OUT, size / 1048576.0, total, "通过" if bad is None else bad))
    leak_scan()


def _is_placeholder(value):
    """空值或占位符不算真值。"""
    v = value.strip().strip('"').strip("'")
    if not v:
        return True
    if v.startswith("<") and v.endswith(">"):
        return True
    low = v.lower()
    for p in ("your", "replace", "changeme", "change-me", "xxx", "占位", "示例",
              "在这里", "请填", "填入", "改成"):
        if low.startswith(p):
            return True
    return False


def _local_key_values():
    """本机上可能存在的密钥真值：只用来比对「有没有漏进包」，本身绝不写进包。"""
    home = os.path.expanduser("~")
    vals = []
    for p in (os.path.join(home, ".paseo", "volc-ark-apikey.txt"),
              os.path.join(ROOT, "ark_key.txt"),
              os.path.join(ROOT, "deploy", "ark_key.txt")):
        try:
            with open(p, "r", encoding="utf-8") as f:
                v = f.read().strip()
            if len(v) >= 10:
                vals.append(v)
        except OSError:
            continue
    return vals


def leak_scan():
    """包内逐条扫：本机用户名、绝对路径、学号、班级序号、已订正的错误口径，
    以及**任何密钥形态**：ARK_API_KEY 真值、sk- 密钥、密钥文件、密钥真值原文、demo.db、内网 IP。
    """
    hits = 0
    keys = _local_key_values()
    with zipfile.ZipFile(OUT) as z:
        for it in z.infolist():
            name = it.filename
            base = os.path.basename(name).lower()
            data = z.read(it)

            # 1) 文件名级：密钥文件、演示库、真配置
            if base in BANNED_ENTRY_NAMES:
                print("  ! 禁止的文件进包 %s" % name)
                hits += 1
            if base in SKIP_NAMES:
                print("  ! 真配置进包 %s" % name)
                hits += 1
            # APK 口径（v7）：只允许本机演示版 + 真实域名的云端版
            if base.endswith(".apk"):
                if name.endswith(APK_DEMO_ENTRY):
                    urls = _apk_urls(data)
                    if not any(u.startswith("http://127.0.0.1") or
                               u.startswith("http://localhost") for u in urls):
                        print("  ! 演示版 APK 里没有本机地址 %s" % name)
                        hits += 1
                elif name.endswith(APK_CLOUD_ENTRY):
                    urls = _apk_urls(data)
                    if not urls:
                        print("  ! 云端 APK 里没抽到后端地址 %s" % name)
                        hits += 1
                    for u in urls:
                        if _is_placeholder_host(u):
                            print("  ! 云端 APK 指向占位地址 %s -> %s" % (u, name))
                            hits += 1
                else:
                    print("  ! 未知 APK 进包 %s" % name)
                    hits += 1

            # 2) 密钥真值原文：所有条目都查，含二进制
            for k in keys:
                if k.encode("utf-8") in data:
                    print("  ! 密钥真值出现在 %s" % name)
                    hits += 1

            if not name.lower().endswith(TEXT_EXT):
                continue
            txt = data.decode("utf-8", "replace")

            # 3) 文本禁止项
            for b in BANNED_TEXT:
                # 验证记录是变更日志，历史条目里的旧包名属留痕，不算对外泄漏；其余 token 照查
                if b == "资料包-2026" and name.endswith("验证记录.md"):
                    continue
                if b in txt:
                    print("  ! 泄漏/旧口径 %r -> %s" % (b, name))
                    hits += 1

            # 4) 密钥形态
            if KEY_FILE_NAME in txt and not name.endswith(KEY_FILE_NAME_ALLOWED):
                print("  ! 出现密钥文件名 %r -> %s" % (KEY_FILE_NAME, name))
                hits += 1
            for m in ARK_KEY_RE.finditer(txt):
                if not _is_placeholder(m.group(1)):
                    print("  ! ARK_API_KEY 真值 -> %s" % name)
                    hits += 1
            if SK_KEY_RE.search(txt):
                print("  ! 疑似 sk- 密钥 -> %s" % name)
                hits += 1

            # 5) 内网 IP
            for ip in PRIVATE_IP_RE.findall(txt):
                print("  ! 内网 IP %s -> %s" % (ip, name))
                hits += 1

    print("  自检命中:", hits)
    return hits


if __name__ == "__main__":
    main()
