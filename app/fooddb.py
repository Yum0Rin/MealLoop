"""离线优先的食物营养库。

每 100g 的能量/蛋白/碳水/脂肪，来源为常见食物成分表的近似值，仅用于演示口径，
不用于医疗或临床建议。在线查询是可选兜底：默认关闭，只有设置
MEALLOOP_ONLINE_FOOD=1 时才会请求 Open Food Facts。
"""

from __future__ import annotations

import json
import os
import re
import urllib.parse
import urllib.request
from typing import Dict, List, Optional, Tuple

# 每 100g：kcal, protein, carbs, fats
# serving_g = 一份的默认克数；units = 常见单位对应的克数
FOODS: List[dict] = [
    # ---- 主食 ----
    {"name": "白米饭", "aliases": ["米饭", "大米饭"], "kcal": 116, "p": 2.6, "c": 25.9, "f": 0.3, "serving_g": 200, "units": {"碗": 200}},
    {"name": "糙米饭", "aliases": ["糙米", "杂粮饭"], "kcal": 112, "p": 2.6, "c": 23.0, "f": 0.9, "serving_g": 180, "units": {"碗": 180}},
    {"name": "面条（煮）", "aliases": ["面条", "挂面", "汤面"], "kcal": 138, "p": 4.5, "c": 25.0, "f": 2.1, "serving_g": 250, "units": {"碗": 250}},
    {"name": "馒头", "aliases": ["白馒头"], "kcal": 223, "p": 7.0, "c": 47.0, "f": 1.1, "serving_g": 100, "units": {"个": 100}},
    {"name": "全麦面包", "aliases": ["全麦吐司", "吐司", "面包"], "kcal": 247, "p": 13.0, "c": 41.0, "f": 3.4, "serving_g": 70, "units": {"片": 35}},
    {"name": "白粥", "aliases": ["稀饭", "粥"], "kcal": 46, "p": 1.1, "c": 9.9, "f": 0.3, "serving_g": 300, "units": {"碗": 300}},
    {"name": "皮蛋瘦肉粥", "aliases": ["瘦肉粥", "皮蛋粥"], "kcal": 60, "p": 3.0, "c": 9.0, "f": 1.5, "serving_g": 300, "units": {"碗": 300}},
    {"name": "炒饭", "aliases": ["蛋炒饭", "扬州炒饭"], "kcal": 188, "p": 5.0, "c": 28.0, "f": 6.0, "serving_g": 300, "units": {"碗": 300}},
    {"name": "红薯", "aliases": ["地瓜", "番薯"], "kcal": 86, "p": 1.6, "c": 20.0, "f": 0.1, "serving_g": 150, "units": {"个": 150}},
    {"name": "玉米", "aliases": ["甜玉米", "玉米棒"], "kcal": 112, "p": 4.0, "c": 22.0, "f": 1.2, "serving_g": 200, "units": {"根": 200}},
    {"name": "土豆", "aliases": ["马铃薯", "洋芋"], "kcal": 77, "p": 2.0, "c": 17.0, "f": 0.1, "serving_g": 150, "units": {"个": 150}},
    {"name": "燕麦", "aliases": ["燕麦片", "麦片"], "kcal": 389, "p": 16.9, "c": 66.0, "f": 6.9, "serving_g": 40, "units": {"份": 40, "勺": 12}},

    # ---- 蛋白质 ----
    {"name": "鸡胸肉", "aliases": ["鸡胸", "鸡胸脯"], "kcal": 165, "p": 31.0, "c": 0.0, "f": 3.6, "serving_g": 120, "units": {"块": 120}},
    {"name": "鸡腿", "aliases": ["鸡腿肉", "琵琶腿"], "kcal": 181, "p": 24.0, "c": 0.0, "f": 9.0, "serving_g": 120, "units": {"个": 120}},
    {"name": "水煮蛋", "aliases": ["白煮蛋", "茶叶蛋", "鸡蛋"], "kcal": 155, "p": 13.0, "c": 1.1, "f": 11.0, "serving_g": 50, "units": {"个": 50, "只": 50}},
    {"name": "煎蛋", "aliases": ["荷包蛋", "煎鸡蛋"], "kcal": 196, "p": 13.6, "c": 0.8, "f": 14.8, "serving_g": 50, "units": {"个": 50}},
    {"name": "三文鱼", "aliases": ["鲑鱼", "三文鱼排"], "kcal": 208, "p": 20.0, "c": 0.0, "f": 13.0, "serving_g": 120, "units": {"块": 120}},
    {"name": "虾", "aliases": ["虾仁", "基围虾", "大虾"], "kcal": 99, "p": 24.0, "c": 0.2, "f": 0.3, "serving_g": 100, "units": {"只": 10}},
    {"name": "牛排", "aliases": ["牛肉", "西冷", "眼肉"], "kcal": 250, "p": 26.0, "c": 0.0, "f": 15.0, "serving_g": 150, "units": {"块": 150}},
    {"name": "豆腐", "aliases": ["嫩豆腐", "老豆腐", "北豆腐"], "kcal": 76, "p": 8.0, "c": 1.9, "f": 4.8, "serving_g": 150, "units": {"块": 150}},
    {"name": "蛋白粉", "aliases": ["乳清蛋白", "蛋白粉一勺"], "kcal": 400, "p": 75.0, "c": 10.0, "f": 5.0, "serving_g": 30, "units": {"勺": 30, "份": 30}},
    {"name": "牛奶", "aliases": ["纯牛奶", "全脂牛奶"], "kcal": 54, "p": 3.0, "c": 5.0, "f": 3.0, "serving_g": 250, "units": {"杯": 250, "盒": 250}},
    {"name": "豆浆（无糖）", "aliases": ["豆浆", "无糖豆浆"], "kcal": 31, "p": 3.0, "c": 1.2, "f": 1.6, "serving_g": 300, "units": {"杯": 300}},
    {"name": "希腊酸奶", "aliases": ["希腊式酸奶", "浓酸奶"], "kcal": 97, "p": 9.0, "c": 4.0, "f": 5.0, "serving_g": 150, "units": {"杯": 150, "盒": 150}},
    {"name": "酸奶", "aliases": ["原味酸奶", "无糖酸奶"], "kcal": 72, "p": 2.5, "c": 9.0, "f": 2.7, "serving_g": 200, "units": {"杯": 200, "盒": 200}},

    # ---- 家常菜 ----
    {"name": "西兰花", "aliases": ["西蓝花", "绿花菜"], "kcal": 34, "p": 2.8, "c": 7.0, "f": 0.4, "serving_g": 100, "units": {"份": 100}},
    {"name": "番茄炒蛋", "aliases": ["西红柿炒鸡蛋", "番茄鸡蛋"], "kcal": 79, "p": 4.5, "c": 4.0, "f": 5.0, "serving_g": 200, "units": {"份": 200, "盘": 200}},
    {"name": "宫保鸡丁", "aliases": ["宫爆鸡丁"], "kcal": 190, "p": 14.0, "c": 9.0, "f": 10.0, "serving_g": 200, "units": {"份": 200, "盘": 200}},
    {"name": "鱼香肉丝", "aliases": ["鱼香猪肉丝"], "kcal": 175, "p": 10.0, "c": 9.0, "f": 11.0, "serving_g": 200, "units": {"份": 200, "盘": 200}},
    {"name": "麻婆豆腐", "aliases": ["麻辣豆腐"], "kcal": 120, "p": 8.0, "c": 5.0, "f": 8.0, "serving_g": 200, "units": {"份": 200, "盘": 200}},
    {"name": "清炒时蔬", "aliases": ["炒青菜", "时蔬", "炒蔬菜"], "kcal": 60, "p": 2.0, "c": 5.0, "f": 4.0, "serving_g": 200, "units": {"份": 200, "盘": 200}},
    {"name": "红烧肉", "aliases": ["东坡肉"], "kcal": 400, "p": 9.0, "c": 6.0, "f": 38.0, "serving_g": 150, "units": {"份": 150}},
    {"name": "糖醋里脊", "aliases": ["糖醋肉"], "kcal": 230, "p": 12.0, "c": 20.0, "f": 12.0, "serving_g": 200, "units": {"份": 200}},
    {"name": "沙拉", "aliases": ["蔬菜沙拉", "轻食沙拉"], "kcal": 80, "p": 3.0, "c": 6.0, "f": 5.0, "serving_g": 250, "units": {"份": 250, "盒": 250}},
    {"name": "火锅（混合）", "aliases": ["火锅", "涮锅"], "kcal": 150, "p": 8.0, "c": 8.0, "f": 9.0, "serving_g": 400, "units": {"份": 400}},
    {"name": "麻辣烫", "aliases": ["冒菜"], "kcal": 130, "p": 7.0, "c": 10.0, "f": 7.0, "serving_g": 500, "units": {"份": 500, "碗": 500}},
    {"name": "南瓜汤", "aliases": ["南瓜浓汤"], "kcal": 45, "p": 1.2, "c": 7.0, "f": 1.5, "serving_g": 300, "units": {"碗": 300, "杯": 300}},

    # ---- 面饭类 ----
    {"name": "盖浇饭", "aliases": ["盖饭", "浇头饭"], "kcal": 160, "p": 6.0, "c": 24.0, "f": 4.5, "serving_g": 400, "units": {"份": 400, "碗": 400}},
    {"name": "牛肉面", "aliases": ["红烧牛肉面"], "kcal": 110, "p": 7.0, "c": 15.0, "f": 2.5, "serving_g": 500, "units": {"碗": 500}},
    {"name": "兰州拉面", "aliases": ["拉面", "牛肉拉面"], "kcal": 110, "p": 7.0, "c": 15.0, "f": 2.5, "serving_g": 500, "units": {"碗": 500}},
    {"name": "米线", "aliases": ["过桥米线", "米粉"], "kcal": 120, "p": 3.0, "c": 25.0, "f": 1.0, "serving_g": 400, "units": {"碗": 400}},
    {"name": "炒面", "aliases": ["炒面条"], "kcal": 180, "p": 6.0, "c": 26.0, "f": 6.0, "serving_g": 300, "units": {"碗": 300, "份": 300}},
    {"name": "饭团", "aliases": ["三角饭团", "寿司饭团"], "kcal": 180, "p": 4.0, "c": 32.0, "f": 3.0, "serving_g": 120, "units": {"个": 120}},
    {"name": "鸡蛋灌饼", "aliases": ["灌饼", "煎饼果子"], "kcal": 280, "p": 8.0, "c": 28.0, "f": 15.0, "serving_g": 150, "units": {"个": 150}},

    # ---- 饺子/包子/点心 ----
    {"name": "饺子（猪肉白菜）", "aliases": ["猪肉白菜饺子", "猪肉饺子", "白菜饺子", "水饺"], "kcal": 230, "p": 9.0, "c": 28.0, "f": 8.5, "serving_g": 240, "units": {"个": 20, "只": 20, "碗": 240}},
    {"name": "饺子（韭菜鸡蛋）", "aliases": ["韭菜鸡蛋饺子", "韭菜鸡蛋", "鸡蛋饺子"], "kcal": 205, "p": 8.0, "c": 27.0, "f": 7.5, "serving_g": 240, "units": {"个": 20, "只": 20, "碗": 240}},
    {"name": "饺子（素馅）", "aliases": ["素馅饺子", "素饺子", "素馅"], "kcal": 180, "p": 6.0, "c": 28.0, "f": 5.0, "serving_g": 240, "units": {"个": 20, "只": 20, "碗": 240}},
    {"name": "饺子", "aliases": [], "kcal": 220, "p": 8.5, "c": 28.0, "f": 8.0, "serving_g": 240, "units": {"个": 20, "只": 20, "碗": 240}},
    {"name": "包子（猪肉）", "aliases": ["肉包", "猪肉包", "包子"], "kcal": 227, "p": 8.0, "c": 30.0, "f": 8.0, "serving_g": 160, "units": {"个": 80}},
    {"name": "油条", "aliases": ["炸油条"], "kcal": 388, "p": 6.9, "c": 51.0, "f": 17.6, "serving_g": 70, "units": {"根": 70}},
    {"name": "粽子", "aliases": ["肉粽", "甜粽"], "kcal": 195, "p": 4.0, "c": 38.0, "f": 3.0, "serving_g": 150, "units": {"个": 150}},
    {"name": "寿司", "aliases": ["寿司卷", "紫菜包饭"], "kcal": 150, "p": 5.0, "c": 28.0, "f": 2.0, "serving_g": 180, "units": {"个": 30, "块": 30}},

    # ---- 西式/快餐 ----
    {"name": "汉堡", "aliases": ["汉堡包", "牛肉汉堡"], "kcal": 250, "p": 12.0, "c": 27.0, "f": 10.0, "serving_g": 200, "units": {"个": 200}},
    {"name": "披萨", "aliases": ["比萨"], "kcal": 266, "p": 11.0, "c": 33.0, "f": 10.0, "serving_g": 200, "units": {"块": 100, "个": 400}},
    {"name": "炸鸡", "aliases": ["炸鸡块", "鸡米花"], "kcal": 246, "p": 17.0, "c": 10.0, "f": 16.0, "serving_g": 100, "units": {"块": 100, "份": 100}},
    {"name": "薯条", "aliases": ["炸薯条"], "kcal": 312, "p": 3.4, "c": 41.0, "f": 15.0, "serving_g": 100, "units": {"份": 100, "包": 100}},
    {"name": "蛋糕", "aliases": ["奶油蛋糕", "切块蛋糕"], "kcal": 347, "p": 5.0, "c": 50.0, "f": 14.0, "serving_g": 80, "units": {"块": 80}},
    {"name": "冰淇淋", "aliases": ["雪糕", "冰激凌"], "kcal": 207, "p": 3.5, "c": 24.0, "f": 11.0, "serving_g": 100, "units": {"份": 100, "个": 100}},

    # ---- 水果 ----
    {"name": "苹果", "aliases": ["红苹果"], "kcal": 52, "p": 0.3, "c": 14.0, "f": 0.2, "serving_g": 180, "units": {"个": 180}},
    {"name": "香蕉", "aliases": ["芭蕉"], "kcal": 89, "p": 1.1, "c": 23.0, "f": 0.3, "serving_g": 120, "units": {"根": 120}},
    {"name": "橙子", "aliases": ["橙", "柑橘"], "kcal": 47, "p": 0.9, "c": 12.0, "f": 0.1, "serving_g": 150, "units": {"个": 150}},
    {"name": "蓝莓", "aliases": ["蓝莓果"], "kcal": 57, "p": 0.7, "c": 14.0, "f": 0.3, "serving_g": 100, "units": {"份": 100, "盒": 125}},
    {"name": "西瓜", "aliases": ["西瓜块"], "kcal": 30, "p": 0.6, "c": 8.0, "f": 0.2, "serving_g": 300, "units": {"份": 300, "块": 150}},
    {"name": "葡萄", "aliases": ["提子"], "kcal": 69, "p": 0.7, "c": 18.0, "f": 0.2, "serving_g": 150, "units": {"份": 150, "串": 300}},
    {"name": "牛油果", "aliases": ["鳄梨"], "kcal": 160, "p": 2.0, "c": 9.0, "f": 15.0, "serving_g": 140, "units": {"个": 140}},

    # ---- 零食/饮品 ----
    {"name": "坚果", "aliases": ["混合坚果", "每日坚果"], "kcal": 607, "p": 20.0, "c": 21.0, "f": 54.0, "serving_g": 25, "units": {"小份": 25, "份": 50, "袋": 25, "把": 30}},
    {"name": "花生", "aliases": ["炒花生", "花生米"], "kcal": 567, "p": 26.0, "c": 16.0, "f": 49.0, "serving_g": 25, "units": {"小份": 25, "把": 30}},
    {"name": "无糖茶", "aliases": ["绿茶", "乌龙茶"], "kcal": 1, "p": 0.0, "c": 0.2, "f": 0.0, "serving_g": 250, "units": {"杯": 250, "瓶": 500}},
    {"name": "黑咖啡", "aliases": ["美式", "咖啡"], "kcal": 2, "p": 0.1, "c": 0.0, "f": 0.0, "serving_g": 240, "units": {"杯": 240}},
    {"name": "可乐", "aliases": ["可口可乐", "百事可乐", "汽水"], "kcal": 42, "p": 0.0, "c": 10.6, "f": 0.0, "serving_g": 330, "units": {"罐": 330, "瓶": 500}},
    {"name": "奶茶", "aliases": ["珍珠奶茶", "奶茶饮料"], "kcal": 75, "p": 0.5, "c": 13.0, "f": 2.5, "serving_g": 500, "units": {"杯": 500}},
    {"name": "啤酒", "aliases": ["精酿", "生啤"], "kcal": 43, "p": 0.5, "c": 3.6, "f": 0.0, "serving_g": 330, "units": {"罐": 330, "瓶": 500}},
    {"name": "果汁", "aliases": ["橙汁", "苹果汁"], "kcal": 45, "p": 0.4, "c": 11.0, "f": 0.1, "serving_g": 250, "units": {"杯": 250}},
]

# 单位兜底克数（食物自带 units 优先）
UNIT_GRAMS = {
    "个": 100, "只": 100, "枚": 50, "颗": 20, "根": 100, "条": 100,
    "片": 30, "块": 50, "碗": 200, "杯": 240, "份": 150, "勺": 15,
    "罐": 330, "瓶": 500, "袋": 100, "串": 100, "张": 60, "盒": 250,
    "把": 50, "盘": 200, "包": 100,
}

CN_DIGITS = {"零": 0, "一": 1, "二": 2, "两": 2, "三": 3, "四": 4, "五": 5,
             "六": 6, "七": 7, "八": 8, "九": 9}

# 离线库里没有时，按这个通用密度粗估；只用于让总量不断档，明示“未匹配”
GENERIC = {"kcal": 150.0, "p": 6.0, "c": 18.0, "f": 5.0, "serving_g": 100.0}

_ONLINE_CACHE: Dict[str, Optional[dict]] = {}


def _norm(text: str) -> str:
    if not text:
        return ""
    text = str(text).lower()
    text = text.replace("（", "(").replace("）", ")").replace("，", ",")
    text = text.replace("／", "/").replace("～", "~")
    return re.sub(r"\s+", "", text)


def _cn_number(token: str) -> float:
    token = token.strip()
    if not token:
        return 1.0
    if token == "半":
        return 0.5
    try:
        return float(token)
    except ValueError:
        pass
    if "十" in token:
        left, _, right = token.partition("十")
        tens = CN_DIGITS.get(left, 1) if left else 1
        ones = CN_DIGITS.get(right, 0) if right else 0
        return float(tens * 10 + ones)
    total = 0
    for ch in token:
        if ch in CN_DIGITS:
            total = total * 10 + CN_DIGITS[ch]
    return float(total) if total else 1.0


def _size_multiplier(text: str) -> float:
    t = _norm(text)
    if "小份" in t or "半份" in t:
        return 0.5
    if "大份" in t or "加大" in t:
        return 1.5
    return 1.0


def parse_grams(portion: Optional[str], food: Optional[dict] = None) -> Optional[float]:
    """把“150g / 半碗 / 12 个 / 300ml”解析成克数；解析不了返回 None。"""
    food = food or {}
    units = dict(UNIT_GRAMS)
    units.update(food.get("units") or {})
    default_serving = float(food.get("serving_g") or GENERIC["serving_g"])
    text = _norm(portion)
    if not text or text in {"手动补记", "未知", "一份", "1份"}:
        if text in {"一份", "1份"}:
            return default_serving
        return None

    # g / kg / ml / l
    m = re.search(r"(\d+(?:\.\d+)?)\s*(kg|千克|g|克|ml|毫升|l|升)", text)
    if m:
        num = float(m.group(1))
        unit = m.group(2)
        if unit in {"kg", "千克", "l", "升"}:
            num *= 1000
        return round(num * _size_multiplier(text), 1)

    # 半份 / 一小份
    if "半份" in text or "小份" in text:
        return round(default_serving * 0.5, 1)

    # 数量 + 单位
    unit_pattern = "|".join(sorted(map(re.escape, units.keys()), key=len, reverse=True))
    m = re.search(r"(半|\d+(?:\.\d+)?|[一二两三四五六七八九十]+)\s*(" + unit_pattern + ")", text)
    if m:
        count = _cn_number(m.group(1))
        unit = m.group(2)
        grams = count * float(units.get(unit, 100))
        return round(grams * _size_multiplier(text), 1)

    # 只有数字：按“个”理解
    m = re.search(r"(\d+(?:\.\d+)?)", text)
    if m:
        return round(float(m.group(1)) * float(units.get("个", 100)), 1)
    return None


def lookup(name: str) -> Optional[dict]:
    """离线库匹配；命中别名越长越优先，保证“韭菜鸡蛋饺子”胜过“饺子”。"""
    q = _norm(name)
    if not q:
        return None
    best = None
    best_score = 0
    for food in FOODS:
        candidates = [food["name"]] + list(food.get("aliases") or [])
        for cand in candidates:
            c = _norm(cand)
            if not c:
                continue
            if q == c:
                score = 10000 + len(c)
            elif len(c) >= 2 and c in q:
                score = 5000 + len(c)
            elif len(q) >= 2 and q in c:
                score = 3000 + len(q)
            else:
                continue
            if score > best_score:
                best_score = score
                best = food
    return best


def _macros_from_density(density: dict, grams: float) -> dict:
    factor = grams / 100.0
    return {
        "calories": int(round(density["kcal"] * factor)),
        "protein": round(density["p"] * factor, 1),
        "carbs": round(density["c"] * factor, 1),
        "fats": round(density["f"] * factor, 1),
    }


def compute_food(food: dict, portion: Optional[str]) -> dict:
    grams = parse_grams(portion, food)
    if grams is None:
        grams = float(food.get("serving_g") or GENERIC["serving_g"])
    macros = _macros_from_density(food, grams)
    return {
        "matched": True,
        "source": "offline",
        "food": food["name"],
        "grams": round(grams),
        "calories": macros["calories"],
        "protein": macros["protein"],
        "carbs": macros["carbs"],
        "fats": macros["fats"],
    }


def _online_lookup(name: str) -> Optional[dict]:
    """可选在线兜底：Open Food Facts。默认关闭，避免演示时依赖网络。"""
    if os.environ.get("MEALLOOP_ONLINE_FOOD", "0") not in {"1", "true", "yes"}:
        return None
    key = _norm(name)
    if key in _ONLINE_CACHE:
        return _ONLINE_CACHE[key]
    try:
        params = urllib.parse.urlencode({
            "search_terms": name,
            "search_simple": 1,
            "action": "process",
            "json": 1,
            "page_size": 5,
            "fields": "product_name,nutriments,serving_quantity",
        })
        req = urllib.request.Request(
            "https://world.openfoodfacts.org/cgi/search.pl?" + params,
            headers={"User-Agent": "MealLoopDemo/0.1 (internship demo)"},
        )
        with urllib.request.urlopen(req, timeout=2.5) as resp:
            data = json.loads(resp.read().decode("utf-8", "ignore"))
        for product in data.get("products") or []:
            n = product.get("nutriments") or {}
            kcal = n.get("energy-kcal_100g")
            if kcal is None and n.get("energy_100g") is not None:
                kcal = float(n["energy_100g"]) / 4.184
            p = n.get("proteins_100g")
            c = n.get("carbohydrates_100g")
            f = n.get("fat_100g")
            if kcal is None or p is None or c is None or f is None:
                continue
            serving = product.get("serving_quantity") or 100
            food = {
                "name": product.get("product_name") or name,
                "kcal": float(kcal), "p": float(p), "c": float(c), "f": float(f),
                "serving_g": float(serving),
            }
            _ONLINE_CACHE[key] = food
            return food
    except Exception:
        pass
    _ONLINE_CACHE[key] = None
    return None


def match(name: str, portion: Optional[str] = None, allow_online: bool = True) -> dict:
    """先离线，再（可选）在线；都没命中时返回 matched=False。"""
    food = lookup(name)
    if food:
        return compute_food(food, portion)
    if allow_online:
        online = _online_lookup(name)
        if online:
            out = compute_food(online, portion)
            out["source"] = "online"
            return out
    return {"matched": False, "source": "none", "food": name or "", "grams": None,
            "calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0}


def compute_items(items: List[dict]) -> dict:
    """按一餐的食材列表重算宏量营养素。

    - 命中的食材用离线/在线库；
    - 未命中的食材用通用密度粗估，并在 unknown 里列出，前端可以明示。
    """
    if not items:
        return {"matched": False, "source": "none", "grams": 0, "calories": 0,
                "protein": 0.0, "carbs": 0.0, "fats": 0.0,
                "known": [], "unknown": []}

    total = {"calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0}
    known: List[str] = []
    unknown: List[str] = []
    sources = set()
    grams_total = 0.0

    for item in items:
        name = (item or {}).get("name") or ""
        portion = (item or {}).get("portion") or ""
        result = match(name, portion)
        if result["matched"]:
            known.append(result["food"])
            sources.add(result["source"])
            grams_total += float(result["grams"] or 0)
        else:
            grams = parse_grams(portion) or GENERIC["serving_g"]
            grams_total += grams
            result = {
                "calories": int(round(GENERIC["kcal"] * grams / 100)),
                "protein": round(GENERIC["p"] * grams / 100, 1),
                "carbs": round(GENERIC["c"] * grams / 100, 1),
                "fats": round(GENERIC["f"] * grams / 100, 1),
            }
            unknown.append(name)
        total["calories"] += result["calories"]
        total["protein"] += result["protein"]
        total["carbs"] += result["carbs"]
        total["fats"] += result["fats"]

    if len(sources) > 1:
        source = "mixed"
    elif sources:
        source = sources.pop()
    else:
        source = "generic"

    return {
        "matched": bool(known),
        "source": source,
        "grams": round(grams_total),
        "calories": int(total["calories"]),
        "protein": round(total["protein"], 1),
        "carbs": round(total["carbs"], 1),
        "fats": round(total["fats"], 1),
        "known": known,
        "unknown": unknown,
    }


def summary_note(result: dict) -> str:
    """给接口返回一句人话说明，避免前端自己拼。"""
    if not result.get("matched"):
        return "离线库里没有这个食物，营养值先保留原估算；需要的话可以单击手动填。"
    base = f"已按 {result['grams']}g 重算。"
    if result.get("unknown"):
        names = "、".join(result["unknown"][:2])
        base += f"其中「{names}」不在离线库里，按通用估值补上。"
    return base
