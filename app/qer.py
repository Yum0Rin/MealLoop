"""QER 评分标准：整套应用里唯一的一份口径。

问答、报告、趋势、手动补餐的分数都从这里出，这样「为什么是 80 不是 70」
能按同一套规则讲清楚，而不是模型临时编一个定义。
"""

from __future__ import annotations

from typing import List, Sequence, Tuple

# 每日热量预算的演示口径；真实目标由用户的 targets 覆盖。
TARGET_KCAL = 1950

Q_BAND: Tuple[int, int] = (42, 96)
E_BAND: Tuple[int, int] = (40, 98)
R_BAND: Tuple[int, int] = (38, 97)

# 单餐热量推荐区间（kcal），落进区间 E 就是满分档。
MEAL_BAND = {
    "早餐": (280, 520),
    "午餐": (520, 780),
    "晚餐": (420, 680),
    "加餐": (80, 260),
}

# R 的扣分项：一天里出现对应情况就扣这些。
R_NO_BREAKFAST = -13
R_LATE_LAST_MEAL = -9
R_TOO_FEW_MEALS = -12
R_LONG_GAP = -8
R_BASE = 88

RUBRIC_CN = """QER 是一餐或一天的三维评分，每维 0-100，越高越好。三维互相独立，不存在包含关系。

Q 质量 —— 这餐本身吃得怎么样，跟吃多吃少无关。
  以菜品的「菜库质量分」为基准（按加工程度、蛋白密度、蔬菜与全谷占比打的 0-100 分），
  一餐内按各食材热量加权，一天再按各餐热量加权，最后夹到 42-96。
  手动补记、食物库里查不到质量分的，按宏量现算：蛋白密度高、脂肪供能比不过半、
  碳水不是绝对主角、非外卖，就往上加；反之往下扣。
  参考分：清蒸鱼配时蔬 90、虾仁蔬菜沙拉 90、鸡胸肉糙米饭 88、番茄鸡蛋面 70、
          小米粥配小菜 66、宫保鸡丁盖饭 62、豆浆油条 55、烧烤拼盘 34。

E 能量 —— 热量离预算近不近，超了和缺了都扣。
  按天：e = 100 - |全天热量 - 预算| / 预算 * 120，夹到 40-98。
        偏差 10% 扣 12 分，偏差 25% 扣 30 分，偏差 50% 就只剩 40 分。
  按餐：落在该餐次的推荐热量区间内算满档，越界按比例扣。
        推荐区间 早餐 280-520、午餐 520-780、晚餐 420-680、加餐 80-260 kcal。

R 节律 —— 吃得规不规律，跟吃了什么无关。基准 88 分，命中下列情况逐条扣，夹到 38-97：
  全天没有早餐 -13
  最后一餐在 21:30 之后 -9
  全天只吃了 2 餐或更少 -12
  相邻两餐间隔超过 6 小时 -8
  另外有 ±4 分的记录抖动，同一天多次查看不会变。

综合分 = (Q + E + R) / 3。三天以上的趋势按天算再平均，缺记录的天不计入。"""


def clamp(v: int, lo: int, hi: int) -> int:
    return max(lo, min(hi, v))


def day_quality(quality_by_kcal: float, jitter: float = 0.0) -> int:
    """quality_by_kcal：各餐质量分按热量加权的平均值。"""
    return clamp(round(quality_by_kcal + jitter), *Q_BAND)


def day_energy(calories: int, target: int = TARGET_KCAL) -> int:
    if target <= 0:
        return E_BAND[1]
    return clamp(round(100 - abs(calories - target) / target * 120), *E_BAND)


def day_rhythm(hours: Sequence[float], has_breakfast: bool,
               meal_count: int, jitter: float = 0.0) -> Tuple[int, List[str]]:
    """返回 (节律分, 命中的扣分项)。"""
    r = R_BASE
    reasons: List[str] = []
    if not has_breakfast:
        r += R_NO_BREAKFAST
        reasons.append("没吃早餐")
    if hours and hours[-1] >= 21.5:
        r += R_LATE_LAST_MEAL
        reasons.append("末餐过了 21:30")
    if meal_count <= 2:
        r += R_TOO_FEW_MEALS
        reasons.append("一天只吃了 %d 餐" % meal_count)
    if len(hours) >= 2 and max(b - a for a, b in zip(hours, hours[1:])) > 6:
        r += R_LONG_GAP
        reasons.append("有两餐间隔超过 6 小时")
    return clamp(round(r + jitter), *R_BAND), reasons


def meal_scores(calories: int, protein: float, carbs: float, fats: float,
                meal_type: str = "", hour: float = 12.0,
                source: str = "", quality: float = -1.0) -> Tuple[int, int, int]:
    """单餐三维分。有菜库质量分就用它当 Q，否则按宏量现算。"""
    cal = max(1, int(calories))
    if quality >= 0:
        q = clamp(round(quality), *Q_BAND)
    else:
        q = 62
        density = protein / cal * 100          # 每 100kcal 含多少克蛋白
        if density >= 4.5:
            q += 12
        elif density >= 3.0:
            q += 8
        elif density >= 1.8:
            q += 3
        elif density >= 1.0:
            q -= 4
        else:
            q -= 12
        fat_share = fats * 9 / cal
        if fat_share > 0.5:
            q -= 12
        elif fat_share > 0.42:
            q -= 6
        elif fat_share <= 0.28:
            q += 6
        carb_share = carbs * 4 / cal
        if carb_share > 0.7:
            q -= 10
        elif carb_share > 0.6:
            q -= 5
        if any(w in source for w in ("外卖", "烧烤")):
            q -= 6
        q = clamp(q, *Q_BAND)

    lo, hi = MEAL_BAND.get(meal_type, (250, 800))
    if lo <= cal <= hi:
        e = 92
    else:
        over = cal - hi if cal > hi else lo - cal
        e = clamp(round(92 - over / float(hi) * 100), *E_BAND)

    r = R_BASE
    if meal_type == "早餐" and not 6.5 <= hour <= 9.5:
        r -= 10
    if meal_type == "晚餐" and hour >= 21.5:
        r += R_LATE_LAST_MEAL
    if meal_type == "午餐" and not 11.0 <= hour <= 14.0:
        r -= 6
    r = clamp(r, *R_BAND)
    return q, e, r
