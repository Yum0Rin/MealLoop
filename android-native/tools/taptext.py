import re, subprocess, sys, io
ADB = r"C:\Users\39007\Tools\scrcpy\adb.exe"
def dump():
    subprocess.run([ADB, "-s", "emulator-5554", "shell", "uiautomator", "dump", "/sdcard/ui.xml"],
                   capture_output=True)
    out = subprocess.run([ADB, "-s", "emulator-5554", "shell", "cat", "/sdcard/ui.xml"],
                         capture_output=True).stdout.decode("utf-8", "replace")
    return out
def tap(text, index=0):
    xml = dump()
    hits = re.findall(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if len(hits) <= index:
        print("not found:", text, len(hits)); return None
    x1, y1, x2, y2 = map(int, hits[index])
    cx, cy = (x1 + x2) // 2, (y1 + y2) // 2
    subprocess.run([ADB, "-s", "emulator-5554", "shell", "input", "tap", str(cx), str(cy)])
    print("tapped", text, cx, cy)
    return cx, cy
if __name__ == "__main__":
    tap(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 0)
