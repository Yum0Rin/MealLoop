# -*- coding: utf-8 -*-
"""MealLoop 后端「云端形态」回归：四种运行形态各跑一遍，只读接口，不动真 demo.db。

形态：
  A 本机演示（不设开关）      → 模型不可用时回落规则（老行为不能变）
  B 严格模式（无 key）        → 不回落规则，报错 / source=error
  C 严格模式 + 访问口令       → 无口令 401，有口令 200，/health 免鉴权
  D 严格模式 + 限流           → 超额 429

用法：python tools/verify_cloudmode.py
（项目根目录 = 本文件的上上级；隔离在临时目录里跑，不碰真 demo.db 与真密钥）
"""
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

SRC = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PORT = 8011


def free_port(p):
    s = socket.socket()
    s.bind(("127.0.0.1", p))
    s.close()


def call(path, token=None, method="GET", body=None):
    req = urllib.request.Request("http://127.0.0.1:%d%s" % (PORT, path), method=method)
    if token:
        req.add_header("X-MealLoop-Token", token)
    if body is not None:
        req.add_header("Content-Type", "application/json")
        req.data = json.dumps(body).encode("utf-8")
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {"raw": raw[:200]}
    except Exception as e:
        return 0, {"err": str(e)}


def start_server(env_extra, home):
    env = dict(os.environ)
    env["ARK_API_KEY"] = ""            # 清掉本机真 key
    env["MEALLOOP_STRICT_MODEL"] = "0"
    env["MEALLOOP_TOKEN"] = ""
    env["MEALLOOP_RATE_LIMIT"] = "0"
    env["HOME"] = home
    env["USERPROFILE"] = home          # 让 ~/.paseo/volc-ark-apikey.txt 找不到
    env.update(env_extra)
    proc = subprocess.Popen(
        [sys.executable, "-m", "uvicorn", "app.main:app", "--port", str(PORT), "--log-level", "warning"],
        cwd=work, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
    )
    for _ in range(80):
        time.sleep(0.25)
        st, body = call("/health")
        if st == 200:
            return proc
        if proc.poll() is not None:
            print("server died:\n", proc.stdout.read().decode("utf-8", "replace")[-1500:])
            sys.exit(2)
    print("server did not come up")
    proc.kill()
    sys.exit(2)


def stop(proc):
    proc.terminate()
    try:
        proc.wait(timeout=8)
    except Exception:
        proc.kill()
    free_port(PORT)


results = []


def check(name, ok, detail=""):
    results.append((name, ok, detail))
    print(("  PASS  " if ok else "  FAIL  ") + name + ("  | " + detail if detail else ""))


work = tempfile.mkdtemp(prefix="mealloop-verify-")
shutil.copytree(os.path.join(SRC, "app"), os.path.join(work, "app"),
                ignore=shutil.ignore_patterns("__pycache__"))
home = tempfile.mkdtemp(prefix="mealloop-home-")
print("隔离工作目录:", work)

try:
    # ---------------- A 本机演示形态（回归：老行为不能变）
    print("\n[A] 本机演示形态（不设任何开关）")
    p = start_server({}, home)
    st, body = call("/health")
    check("A1 /health 可用且 mode=fallback", st == 200 and body.get("model", {}).get("mode") == "fallback",
          json.dumps(body.get("model"), ensure_ascii=False))
    st, body = call("/api/today")
    check("A2 /api/today 兜底仍在（next_move_source=rule）",
          st == 200 and body.get("summary", {}).get("next_move_source") == "rule",
          "summary.next_move_source=%s" % body.get("summary", {}).get("next_move_source"))
    st, body = call("/api/insight")
    check("A3 /api/insight 兜底仍在（source=rule）",
          st == 200 and body.get("source") == "rule", "source=%s" % body.get("source"))
    stop(p)

    # ---------------- B 严格模式（无 key）
    print("\n[B] 严格模式（MEALLOOP_STRICT_MODEL=1，服务器上没有 key）")
    p = start_server({"MEALLOOP_STRICT_MODEL": "1"}, home)
    st, body = call("/health")
    check("B1 /health mode=strict", st == 200 and body.get("model", {}).get("mode") == "strict",
          json.dumps(body.get("model"), ensure_ascii=False))
    st, body = call("/api/today")
    check("B2 /api/today 不再回落规则（next_move_source=error）",
          st == 200 and body.get("summary", {}).get("next_move_source") == "error",
          "summary.next_move_source=%s error=%s" % (body.get("summary", {}).get("next_move_source"), body.get("summary", {}).get("next_move_error")))
    check("B3 /api/today 不给规则文本（next_move 为空）", body.get("summary", {}).get("next_move") == "",
          "summary.next_move=%r" % body.get("summary", {}).get("next_move"))
    st, body = call("/api/insight")
    check("B4 /api/insight source=error 且带原因",
          st == 200 and body.get("source") == "error" and body.get("error"),
          json.dumps(body, ensure_ascii=False)[:160])
    st, body = call("/api/trend-insight")
    check("B5 /api/trend-insight source=error",
          st == 200 and body.get("source") == "error",
          json.dumps(body, ensure_ascii=False)[:120])
    st, body = call("/api/ask", method="POST", body={"question": "今天吃了什么"})
    check("B6 /api/ask 智能体不可用时 503（不给规则答案）", st == 503, "status=%s %s" % (st, json.dumps(body, ensure_ascii=False)[:120]))
    st, body = call("/api/reset-demo", method="POST")
    check("B7 /api/reset-demo 严格模式无口令 → 503", st == 503, "status=%s" % st)
    stop(p)

    # ---------------- C 严格模式 + 访问口令
    print("\n[C] 严格模式 + 访问口令（MEALLOOP_TOKEN=abc123）")
    p = start_server({"MEALLOOP_STRICT_MODEL": "1", "MEALLOOP_TOKEN": "abc123"}, home)
    st, body = call("/api/today")
    check("C1 无口令 → 401", st == 401, "status=%s" % st)
    st, body = call("/api/today", token="wrong")
    check("C2 错口令 → 401", st == 401, "status=%s" % st)
    st, body = call("/api/today", token="abc123")
    check("C3 对口令 → 200", st == 200, "status=%s" % st)
    st, body = call("/health")
    check("C4 /health 免鉴权 → 200", st == 200, "status=%s" % st)
    st, body = call("/api/reset-demo", token="abc123", method="POST")
    check("C5 带口令重置 → 200", st == 200, "status=%s" % st)
    stop(p)

    # ---------------- D 限流
    print("\n[D] 限流（MEALLOOP_RATE_LIMIT=3）")
    p = start_server({"MEALLOOP_STRICT_MODEL": "1", "MEALLOOP_RATE_LIMIT": "3"}, home)
    codes = [call("/api/today")[0] for _ in range(6)]
    check("D1 超额后出现 429", 429 in codes, "codes=%s" % codes)
    stop(p)
finally:
    shutil.rmtree(work, ignore_errors=True)
    shutil.rmtree(home, ignore_errors=True)

bad = [r for r in results if not r[1]]
print("\n结果：%d 项通过，%d 项失败" % (len(results) - len(bad), len(bad)))
if bad:
    for name, _, detail in bad:
        print("  FAIL:", name, "|", detail)
    sys.exit(1)

