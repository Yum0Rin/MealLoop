import os
import re
from fontTools import subset
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.ttLib import TTFont

ROOT = r"C:\Users\39007\Desktop\实习求职\internship\07-演示项目\meal-loop"
OUT = os.path.join(ROOT, "android-native", "assets", "fonts")
os.makedirs(OUT, exist_ok=True)

# 1) collect characters actually used by the project
texts = []
for base, dirs, files in os.walk(ROOT):
    if "history" in base.lower() or "\\build" in base.lower() or "截图" in base:
        continue
    for fn in files:
        if not fn.lower().endswith((".java", ".xml", ".html", ".css", ".js", ".py", ".md", ".json")):
            continue
        p = os.path.join(base, fn)
        try:
            with open(p, "r", encoding="utf-8") as f:
                texts.append(f.read())
        except Exception:
            pass

chars = set("".join(texts))
# always include printable ascii + common punctuation + digits
chars.update(chr(c) for c in range(0x20, 0x7F))
chars.update("，。、；：？！…—·「」『』（）《》【】％＋－×÷±→←↑↓○●◎◆◇★☆①②③④⑤⑥⑦⑧⑨⑩")
chars.update("0123456789%·.,:/-")
# common dish / body words that may come from backend demo data
chars.update("米饭面条粥包子馒头发糕鸡蛋牛奶豆浆水果苹果香蕉橙子西瓜酸奶鸡胸肉牛肉猪肉鱼虾蔬菜西兰花南瓜汤饺子馅韭菜香菇玉米早餐午餐晚餐加餐零食饮料")

subset_chars = "".join(sorted(chars))


def build(src, weight, out_name):
    font = TTFont(src)
    if "fvar" in font:
        font = instantiateVariableFont(font, {"wght": weight}, inplace=False, updateFontNames=False)
    options = subset.Options()
    options.layout_features = ["*"]
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.recalc_bounds = True
    options.drop_tables += ["DSIG"]
    subsetter = subset.Subsetter(options=options)
    subsetter.populate(text=subset_chars)
    subsetter.subset(font)
    out = os.path.join(OUT, out_name)
    font.save(out)
    print("%s -> %.0f KB" % (out_name, os.path.getsize(out) / 1024))


build(r"C:\Windows\Fonts\NotoSerifSC-VF.ttf", 600, "NotoSerifSC-SemiBold.ttf")
build(r"C:\Windows\Fonts\NotoSansSC-VF.ttf", 400, "NotoSansSC-Regular.ttf")
build(r"C:\Windows\Fonts\NotoSansSC-VF.ttf", 600, "NotoSansSC-SemiBold.ttf")

# Georgia is metric-compatible with Gelasio (SIL OFL) -> same widths/look for Latin
latin_chars = set("".join(chr(c) for c in range(0x20, 0x7F)))
latin_chars.update(chr(c) for c in range(0xA0, 0x100))
latin_chars.update("·—–…‘’“”•®©™€£¥°±×÷→←↑↓")
latin_chars.update("0123456789%·.,:/-")
subset_chars = "".join(sorted(latin_chars))
build(r"C:\Users\39007\Desktop\实习求职\internship\07-演示项目\meal-loop\android-native\tools\Gelasio-VF.ttf", 700, "Gelasio-Bold.ttf")
print("chars:", len(subset_chars))
