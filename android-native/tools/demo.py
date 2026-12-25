"""MealLoop 演示录制：同一套步骤可以先 rehearse 再 record，避免录废。

用法：
    python tools/demo.py list
    python tools/demo.py rehearse <scene>
    python tools/demo.py record <scene>
    python tools/demo.py stitch
"""

import os
import re
import subprocess
import sys
import time

import shutil

ADB = os.environ.get("ADB") or shutil.which("adb") or r"%ANDROID_HOME%\platform-tools\adb.exe"
SER = ["-s", "emulator-5554"]
PKG = "com.mealloop.app"
OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "演示录制")
RES = (1080, 2400)


def adb(*args, **kw):
    return subprocess.run([ADB] + SER + list(args), capture_output=True, text=True,
                          encoding="utf-8", errors="replace", **kw)


def adb_bin(*args):
    return subprocess.run([ADB] + SER + list(args), capture_output=True)


def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return adb("shell", "cat", "/sdcard/ui.xml").stdout


def bounds(text):
    import re
    for m in re.finditer(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump()):
        x1, y1, x2, y2 = map(int, m.groups())
        return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def texts():
    import re
    return re.findall(r'text="([^"]{1,60})"', dump())


def tap(text, wait=1.0):
    p = bounds(text)
    if not p:
        print("  !! 找不到文案:", text, "| 当前页:", " / ".join(texts()[:12]))
        return False
    adb("shell", "input", "tap", str(p[0]), str(p[1]))
    time.sleep(wait)
    return True


def tapxy(x, y, wait=0.8):
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(wait)


def swipe(x1, y1, x2, y2, dur=420, wait=0.9):
    adb("shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(dur))
    time.sleep(wait)


def scroll_down(times=1, wait=0.8):
    for _ in range(times):
        swipe(540, 1500, 540, 700, 380, wait)


def scroll_up(times=1, wait=0.8):
    for _ in range(times):
        swipe(540, 700, 540, 1500, 380, wait)


def drag(text, dy, wait=1.0):
    """按住某张卡片竖向拖动 dy 像素。"""
    p = bounds(text)
    if not p:
        print("  !! 拖不动，找不到:", text)
        return False
    swipe(p[0], p[1], p[0], p[1] + dy, 900, wait)
    return True


def home(wait=2.2):
    adb("shell", "am", "force-stop", PKG)
    time.sleep(0.6)
    adb("shell", "am", "start", "-n", PKG + "/.MainActivity")
    time.sleep(wait)


def back(wait=1.0):
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(wait)


def shot(name):
    os.makedirs(OUT, exist_ok=True)
    raw = adb_bin("exec-out", "screencap", "-p").stdout
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(raw)
    return os.path.join(OUT, name + ".png")


def tap_below(label, dy=140, wait=1.0):
    """点某个标签正下方的数值（详情页宏量卡是 label 在上、数字在下）。"""
    import re
    for m in re.finditer(r'text="' + re.escape(label) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump()):
        x1, y1, x2, y2 = map(int, m.groups())
        tapxy((x1 + x2) // 2, y2 + dy, wait)
        return True
    print("  !! 找不到标签:", label)
    return False


def dbl_tap(x, y, wait=1.4):
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(0.11)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(wait)


# ---------------------------------------------------------------- 场景定义

def s01_today():
    home(3.0)
    time.sleep(1.0)
    scroll_down(1, 1.6)
    scroll_down(1, 1.6)
    scroll_down(1, 1.4)
    scroll_down(1, 1.4)
    scroll_up(2, 1.3)


def s02_reorder():
    home(3.0)
    tap("调整顺序", 2.0)
    drag("下一餐", -330, 1.8)
    drag("今日分析", 330, 1.8)
    drag("今日摄入", -300, 1.6)
    tap("恢复默认", 1.8)
    back(1.4)


def s03_analysis():
    home(3.0)
    tap("展开", 2.4)
    scroll_down(2, 1.5)
    scroll_down(2, 1.4)
    scroll_up(3, 1.3)


def s04_detail():
    home(3.0)
    scroll_down(3, 1.1)
    tap("南瓜汤", 2.2)
    scroll_down(2, 1.5)
    scroll_down(1, 1.4)
    scroll_up(2, 1.3)
    back(1.4)


def s05_edit():
    home(3.0)
    scroll_down(3, 1.1)
    tap("南瓜汤", 2.2)
    time.sleep(0.8)
    m = re.search(r'text="碳水"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump())
    if m:
        x1, y1, x2, y2 = map(int, m.groups())
        dbl_tap((x1 + x2) // 2, y2 + 45, 1.8)
    f = re.search(r'text="修改碳水"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', dump())
    if f:
        x1, y1, x2, y2 = map(int, f.groups())
        tapxy((x1 + x2) // 2, y2 + 60, 0.6)     # 点进输入框，光标落到末尾
    for _ in range(4):
        adb("shell", "input", "keyevent", "KEYCODE_DEL")
        time.sleep(0.2)
    adb("shell", "input", "text", "45")
    time.sleep(0.6)
    tap("保存", 2.2)
    back(1.4)


def s06_undo():
    home(3.0)
    scroll_down(3, 1.1)
    tap("南瓜汤", 2.2)
    scroll_down(2, 1.5)
    tap("撤回修改", 2.2)
    scroll_up(1, 1.2)
    back(1.4)


def s07_qer():
    home(3.0)
    tap("?", 2.0)
    scroll_down(2, 1.7)
    scroll_down(2, 1.7)
    tap("知道了", 1.4)


def tap_any(text, wait=1.6):
    """样本卡是随机几条，找不到就上下滚一次再试。"""
    if tap(text, wait):
        return True
    scroll_down(1, 0.9)
    if tap(text, wait):
        return True
    scroll_up(2, 0.9)
    return tap(text, wait)


def s08_add_meal():
    home(3.0)
    scroll_down(4, 1.1)
    tap("添加一餐", 2.4)
    tap("用内置示例收据", 5.0)
    scroll_down(1, 1.2)
    tap("确认记入这一餐", 3.0)
    back(1.6)


def s09_data():
    home(3.0)
    tap("数据", 2.4)
    scroll_down(1, 1.6)
    tap("近30天", 2.2)
    scroll_down(1, 1.5)
    tap("展开", 2.2)
    scroll_down(2, 1.5)
    scroll_up(2, 1.3)


def s10_ask():
    home(3.0)
    tap("问问", 2.4)
    tap_any("QER 三个分是怎么算的？", 6.0)
    scroll_down(2, 1.4)
    tap_any("我一小时前吃了根香蕉，帮我记一下", 6.0)
    scroll_down(2, 1.6)


def s11_settings():
    home(3.0)
    tap("设置", 2.4)
    tap("控脂", 1.8)
    tap("增肌减脂", 1.8)
    tap("无特殊", 1.6)
    scroll_down(2, 1.6)
    tap("1 次", 1.4)
    tap("2 次", 1.4)
    scroll_down(2, 1.5)
    scroll_up(2, 1.3)


SCENES = {
    "01-today": ("今日页总览：QER 均分、营养环、今日摄入", s01_today, 26),
    "02-reorder": ("调整今日顺序：拖动卡片、恢复默认", s02_reorder, 32),
    "03-analysis": ("今日分析与下一餐建议", s03_analysis, 34),
    "04-detail": ("餐次详情：QER 三块、食材、来源与置信度", s04_detail, 28),
    "05-edit": ("单击改宏量：碳水改成 45g", s05_edit, 38),
    "06-undo": ("撤回这次修改", s06_undo, 34),
    "07-qer": ("QER 说明弹窗与详细规则", s07_qer, 26),
    "08-manual": ("添加一餐：用内置示例收据识别并确认", s08_add_meal, 42),
    "09-data": ("数据页：用餐日历、30 日趋势", s09_data, 36),
    "10-ask": ("问问：问答 + 让它真的补记一餐", s10_ask, 40),
    "11-settings": ("设置：目标、节律与追问次数", s11_settings, 46),
}


def run(name, record, retry=0):
    desc, fn, secs = SCENES[name]
    os.makedirs(OUT, exist_ok=True)
    print("== %s  %s  (%ds)" % (name, desc, secs))
    if not record:
        fn()
        shot(name + "-rehearse")
        return
    dev = "/sdcard/ml-%s.mp4" % name
    proc = subprocess.Popen([ADB] + SER + ["shell", "screenrecord", "--time-limit", str(secs),
                                           "--bit-rate", "14000000", dev])
    time.sleep(1.2)
    t0 = time.time()
    try:
        fn()
    finally:
        spent = time.time() - t0
        proc.wait()
    ls = adb("shell", "ls", "-la", dev)
    if "No such file" in ls.stdout or ls.returncode != 0:
        if retry >= 2:
            print("  ✗ 连续三次没写出文件，放弃")
            return
        print("  ✗ screenrecord 没写出文件，重录一次")
        return run(name, True, retry + 1)
    # adb 对含中文的目标路径时好时坏，先落到 ASCII 临时路径再搬过去。
    import shutil
    import tempfile
    tmp = os.path.join(tempfile.gettempdir(), "ml-%s.mp4" % name)
    pl = adb("pull", dev, tmp)
    adb("shell", "rm", dev)
    if os.path.exists(tmp):
        shutil.move(tmp, os.path.join(OUT, name + ".mp4"))
    else:
        print("  ✗ 拉取失败:", (pl.stdout + pl.stderr).strip())
        if retry < 2:
            return run(name, True, retry + 1)
        return
    print("  用时 %.1fs / 上限 %ds %s" % (spent, secs, "⚠ 超了" if spent > secs - 2 else ""))
    print("  ", pl.stdout.strip() or pl.stderr.strip())
    print("  ->", os.path.join(OUT, name + ".mp4"))


def stitch():
    names = sorted(f for f in os.listdir(OUT) if f.endswith(".mp4") and not f.startswith("demo"))
    lst = os.path.join(OUT, "list.txt")
    with open(lst, "w", encoding="utf-8") as f:
        for n in names:
            f.write("file '%s'\n" % os.path.join(OUT, n).replace("\\", "/"))
        print("  ".join(names))
    target = os.path.join(OUT, "MealLoop-演示.mp4")
    subprocess.run(["ffmpeg", "-y", "-f", "concat", "-safe", "0", "-i", lst,
                    "-c", "copy", target], check=True)
    print("->", target)


if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] == "list":
        for k, (d, _, s) in SCENES.items():
            print("%-12s %3ds  %s" % (k, s, d))
    elif sys.argv[1] == "rehearse":
        run(sys.argv[2], False)
    elif sys.argv[1] == "record":
        run(sys.argv[2], True)
    elif sys.argv[1] == "stitch":
        stitch()
    elif sys.argv[1] == "shot":
        print(shot(sys.argv[2] if len(sys.argv) > 2 else "now"))
    elif sys.argv[1] == "texts":
        print(" / ".join(texts()))
