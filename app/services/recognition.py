"""双通道图片识别：购买收据走收据 OCR 模型，食物照片走食物 VLM 模型。

两条通道互相独立：
- 配置：`core.config.receipt_model_config()` / `food_model_config()`（不同 URL、密钥）
- 请求：收据走 multipart（`purpose=text_recognition` + `file`，DeepSeek OCR 无 model/prompt 参数）；
  食物走 OpenAI 兼容多模态 messages（`FOOD_SYSTEM_PROMPT` + 图片 data URL）
- 解析器：`parse_receipt_text()`（商户/时间/商品行/金额） / `parse_food_json()`（菜名/份量/置信度/营养）

严格/兜底语义：
- 没配密钥：明确报错（`ModelUnavailable` → 503），不返回假结果。
- `MEALLOOP_STRICT_MODEL=1` 时模型不可用：明确报错。
- 非严格模式模型失败：返回 `source="rule"` 的占位预览并带 warnings，
  `model` 留空，绝不拿规则结果冒充模型输出。
"""

from __future__ import annotations

import base64
import html
import json
import re
import urllib.error
import urllib.request
import uuid
from datetime import datetime
from typing import Dict, List, Optional, Tuple

from .. import fooddb, netguard
from ..core import config

ALLOWED_KINDS = ("receipt", "food")
MAX_IMAGE_BYTES = config.MAX_IMAGE_BYTES

# DeepSeek OCR 接口只接受 purpose 与 file 两个 multipart 字段，没有自由 prompt。
RECEIPT_PURPOSE = "text_recognition"

FOOD_SYSTEM_PROMPT = """你是 MealLoop 的食物照片识别助手，服务对象是中国的大学生和年轻上班族。
你会收到一张餐食照片，请识别画面里的食物并估算营养。

规则：
- 只输出 JSON，不要 Markdown，不要解释。
- title 写最有代表性的一道菜（2-12 个字）；items 列出画面里能看清的每一样食物。
- portion 按画面估算份量（如「1 碗」「约 150g」「1 份」）。
- 热量单位 kcal，蛋白质/碳水/脂肪单位克；按中国常见做法估算。
- confidence 是 0 到 1 的小数；看不清、份量拿不准时给低分。
- uncertainty 只在确实拿不准时填简短原因（如「看不出馅料」），否则空字符串。
- 不要用「智能体 / AI / 算法」自称。

输出格式：
{"title": "", "meal_type": "早餐|午餐|晚餐|加餐",
 "items": [{"name": "", "portion": "", "confidence": 0.0,
            "calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0}],
 "calories": 0, "protein": 0.0, "carbs": 0.0, "fats": 0.0,
 "confidence": 0.0, "uncertainty": "", "note": ""}"""

FOOD_USER_PROMPT = "请识别这张照片里的食物，按约定 JSON 返回。"

_MEAL_TYPES = ("早餐", "午餐", "晚餐", "加餐")
_RECEIPT_SKIP_WORDS = (
    "合计", "总计", "实付", "应付", "小计", "优惠", "折扣", "找零", "支付",
    "电话", "地址", "会员", "单号", "时间", "收银", "谢谢", "欢迎", "小票",
    "total", "subtotal", "cash", "change", "tel", "order", "date", "time",
)
_MAGIC_CHECKS = {
    "image/jpeg": lambda d: d[:3] == b"\xff\xd8\xff",
    "image/png": lambda d: d[:8] == b"\x89PNG\r\n\x1a\n",
    "image/webp": lambda d: d[:4] == b"RIFF" and d[8:12] == b"WEBP",
}


class ImageValidationError(ValueError):
    """上传文件不是允许的图片 / 超出大小限制。"""


# ---------------------------------------------------------------- 校验

def validate_image(data: bytes, content_type: str) -> str:
    """基础校验：非空、大小、MIME、文件头魔数。返回规范化 MIME。"""
    if not data:
        raise ImageValidationError("图片是空的")
    if len(data) > MAX_IMAGE_BYTES:
        raise ImageValidationError(
            "图片太大了，单张最多 %d MB" % (MAX_IMAGE_BYTES // (1024 * 1024))
        )
    mime = (content_type or "").split(";")[0].strip().lower()
    if mime not in _MAGIC_CHECKS:
        raise ImageValidationError("只支持 JPG / PNG / WebP 图片")
    if not _MAGIC_CHECKS[mime](data):
        raise ImageValidationError("图片内容与类型不符")
    return mime


def validate_kind(kind: str) -> str:
    kind = (kind or "").strip().lower()
    if kind not in ALLOWED_KINDS:
        raise ImageValidationError("kind 只能是 receipt（购买收据）或 food（食物照片）")
    return kind


# ---------------------------------------------------------------- HTTP 调用

def _http_post_json(url: str, headers: dict, body: dict, timeout: float) -> dict:
    req = urllib.request.Request(
        url,
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        raise RuntimeError("HTTP %s" % exc.code) from exc
    except (urllib.error.URLError, OSError, ValueError) as exc:
        raise RuntimeError(type(exc).__name__) from exc


def _mime_ext(mime: str) -> str:
    return {"image/jpeg": "jpg", "image/png": "png", "image/webp": "webp"}.get(mime, "jpg")


def _http_post_multipart(url: str, headers: dict, fields: dict, file_field: str,
                         filename: str, file_bytes: bytes, file_mime: str,
                         timeout: float) -> dict:
    """stdlib 手拼 multipart/form-data，不引入新依赖。"""
    boundary = "----MealLoopBoundary" + uuid.uuid4().hex
    parts: List[bytes] = []
    for key, value in fields.items():
        parts.append((
            "--%s\r\n"
            "Content-Disposition: form-data; name=\"%s\"\r\n\r\n"
            "%s\r\n" % (boundary, key, value)
        ).encode("utf-8"))
    parts.append((
        "--%s\r\n"
        "Content-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
        "Content-Type: %s\r\n\r\n" % (boundary, file_field, filename, file_mime)
    ).encode("utf-8"))
    parts.append(file_bytes)
    parts.append(("\r\n--%s--\r\n" % boundary).encode("utf-8"))
    data = b"".join(parts)

    req_headers = dict(headers)
    req_headers["Content-Type"] = "multipart/form-data; boundary=" + boundary
    req = urllib.request.Request(url, data=data, headers=req_headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        raise RuntimeError("HTTP %s" % exc.code) from exc
    except (urllib.error.URLError, OSError, ValueError) as exc:
        raise RuntimeError(type(exc).__name__) from exc


def _data_url(image_data: bytes, mime: str) -> str:
    return "data:%s;base64,%s" % (mime, base64.b64encode(image_data).decode("ascii"))


def _content_to_text(content) -> str:
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts = []
        for item in content:
            if isinstance(item, str):
                parts.append(item)
            elif isinstance(item, dict):
                parts.append(str(item.get("text") or item.get("content") or ""))
        return "\n".join(p for p in parts if p)
    return ""


def _extract_chat_content(resp: dict) -> str:
    """从 OpenAI 兼容响应里取文本。"""
    try:
        choices = resp["choices"]
        message = choices[0]["message"]
        text = _content_to_text(message.get("content"))
        if text.strip():
            return text
    except (KeyError, IndexError, TypeError):
        pass
    for key in ("content", "text", "result"):
        if isinstance(resp, dict) and resp.get(key):
            value = resp[key]
            return value if isinstance(value, str) else _content_to_text(value)
    raise ValueError("模型响应里没有可用的文本")


def _extract_ocr_text(resp) -> str:
    """从收据 OCR 响应里取原始文字（兼容逐页结构 / 纯文本 / chat 结构）。"""
    if isinstance(resp, str):
        return resp
    if not isinstance(resp, dict):
        raise ValueError("OCR 响应格式不对")
    pages = resp.get("pages")
    if isinstance(pages, list):
        texts = []
        for page in pages:
            if isinstance(page, str):
                texts.append(page)
            elif isinstance(page, dict):
                texts.append(str(page.get("text") or page.get("markdown")
                                   or page.get("content") or ""))
        joined = "\n".join(t for t in texts if t.strip())
        if joined.strip():
            return joined
    for key in ("text", "ocr_text", "result", "content", "markdown"):
        value = resp.get(key)
        if isinstance(value, str) and value.strip():
            return value
        if isinstance(value, dict):
            try:
                return _extract_ocr_text(value)
            except ValueError:
                continue
    if "choices" in resp:
        return _extract_chat_content(resp)
    data = resp.get("data")
    if isinstance(data, str) and data.strip():
        return data
    if isinstance(data, dict):
        try:
            return _extract_ocr_text(data)
        except ValueError:
            pass
    raise ValueError("OCR 响应里没有可用文字")


def call_receipt_model(image_data: bytes, mime: str, cfg: dict) -> str:
    """调用收据 OCR 模型，返回识别出的原始文本。

    真实 DeepSeek OCR 接口（`/v1/tools/ocr`）要求 multipart/form-data，只接受
    `purpose` 与 `file`（必须带文件名）两个字段；没有 model / prompt / response_format。
    `cfg["model"]` 仅作展示，不随请求发送。
    """
    resp = _http_post_multipart(
        cfg["url"],
        {"Authorization": "Bearer " + str(cfg["api_key"])},
        {"purpose": RECEIPT_PURPOSE},
        "file",
        "receipt." + _mime_ext(mime),
        image_data,
        mime,
        float(cfg["timeout"]),
    )
    return _extract_ocr_text(resp)


def call_food_model(image_data: bytes, mime: str, cfg: dict) -> str:
    """调用食物 VLM 模型，返回模型输出的 JSON 文本。"""
    body = {
        "model": cfg["model"],
        "temperature": 0.1,
        "max_tokens": 900,
        "thinking": {"type": "disabled"},
        "messages": [
            {"role": "system", "content": FOOD_SYSTEM_PROMPT},
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": FOOD_USER_PROMPT},
                    {"type": "image_url", "image_url": {"url": _data_url(image_data, mime)}},
                ],
            },
        ],
    }
    resp = _http_post_json(
        cfg["url"],
        {
            "Authorization": "Bearer " + str(cfg["api_key"]),
            "Content-Type": "application/json",
        },
        body,
        float(cfg["timeout"]),
    )
    return _extract_chat_content(resp)


# ---------------------------------------------------------------- 时间/餐次辅助

def meal_type_for_hour(hour: int) -> str:
    if hour < 10:
        return "早餐"
    if hour < 14:
        return "午餐"
    if hour < 17:
        return "加餐"
    return "晚餐"


def _meal_type_from_clock(clock_text: str) -> str:
    m = re.search(r"(\d{1,2}):(\d{2})", clock_text or "")
    if not m:
        return meal_type_for_hour(datetime.now().hour)
    hour = int(m.group(1)) % 24
    return meal_type_for_hour(hour)


def _clamp_num(value, lo: float, hi: float, default: float = 0.0) -> float:
    try:
        num = float(value)
    except (TypeError, ValueError):
        return default
    return max(lo, min(hi, num))


def _clamp_conf(value, default: float = 0.5) -> float:
    return round(_clamp_num(value, 0.0, 1.0, default), 2)


# ---------------------------------------------------------------- 收据解析器

_DATE_RE = re.compile(r"(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})\s*日?")
_TIME_RE = re.compile(r"(\d{1,2})\s*[:：]\s*(\d{2})")
_TOTAL_RE = re.compile(
    r"(?:合计|总计|实付|应付|小计|总金额|total|amount)\s*[:：]?\s*[¥￥]?\s*(\d+(?:\.\d{1,2})?)",
    re.IGNORECASE,
)
_ITEM_X_RE = re.compile(
    r"^(.+?)\s*[xX×*]\s*(\d+(?:\.\d+)?)\s*(?:[¥￥]\s*)?(\d+(?:\.\d{1,2})?)$"
)
_ITEM_QTY_RE = re.compile(
    r"^(.+?)\s+(?:(大份|中份|小份|大杯|中杯|小杯|大碗|中碗|小碗|特大份|标准)\s+)?"
    r"(\d+(?:\.\d+)?)\s*(?:份|个|杯|件|瓶|盒|碗)?\s+[¥￥]?\s*(\d+(?:\.\d{1,2})?)$"
)
_ITEM_NUM_RE = re.compile(
    r"^\d+\s*[.、)）]\s*(.+?)\s+[¥￥]?\s*(\d+(?:\.\d{1,2})?)$"
)
_ITEM_NAME_AMOUNT_RE = re.compile(
    r"^(.+?)\s+[¥￥]?\s*(\d+(?:\.\d{1,2})?)$"
)


def _looks_skip(line: str) -> bool:
    low = line.lower()
    if _TOTAL_RE.search(line):
        return True
    if _DATE_RE.search(line) and len(line) <= 24:
        return True
    if any(w in low for w in _RECEIPT_SKIP_WORDS):
        return True
    if re.fullmatch(r"[\s\-—_=*:：.]+", line):
        return True
    return False


def _estimate_item_nutrition(name: str, qty: float = 1.0) -> dict:
    """收据商品行没有营养字段，用离线食物库匹配；不认识就按常见份量粗估并标低置信。"""
    qty = qty if qty and qty > 0 else 1.0
    portion = ("%g 份" % qty) if qty else "1 份"
    matched = fooddb.match(name, portion, allow_online=False)
    if matched.get("matched"):
        return {
            "portion": portion,
            "calories": int(round(matched["calories"])),
            "protein": round(float(matched["protein"]), 1),
            "carbs": round(float(matched["carbs"]), 1),
            "fats": round(float(matched["fats"]), 1),
            "confidence": 0.8,
            "nutrition_matched": True,
        }
    grams = 200.0 * qty
    generic = fooddb.GENERIC
    return {
        "portion": portion,
        "calories": int(round(generic["kcal"] * grams / 100.0)),
        "protein": round(generic["p"] * grams / 100.0, 1),
        "carbs": round(generic["c"] * grams / 100.0, 1),
        "fats": round(generic["f"] * grams / 100.0, 1),
        "confidence": 0.35,
        "nutrition_matched": False,
    }


_OCR_MARK_RE = re.compile(r"<[｜|][^>]*?[｜|]>")
_HTML_TABLE_RE = re.compile(r"<table\b[^>]*>(.*?)</table>", re.IGNORECASE | re.DOTALL)
_HTML_ROW_RE = re.compile(r"<tr\b[^>]*>(.*?)</tr>", re.IGNORECASE | re.DOTALL)
_HTML_CELL_RE = re.compile(r"<t[dh]\b[^>]*>(.*?)</t[dh]>", re.IGNORECASE | re.DOTALL)
_MD_HEAD_RE = re.compile(r"^\s{0,3}#{1,6}\s*")
_MD_BULLET_RE = re.compile(r"^\s{0,3}[-*+]\s+")
_MD_SEP_RE = re.compile(r"^[\s|:\-]+$")
_AMOUNT_CELL_RE = re.compile(r"^[¥￥]?\s*\d+(?:\.\d{1,2})?\s*元?$")


def _clean_cell(value: str) -> str:
    value = re.sub(r"<br\s*/?>", " ", value, flags=re.IGNORECASE)
    value = re.sub(r"<[^>]+>", " ", value)
    value = html.unescape(value)
    return re.sub(r"\s+", " ", value).strip()


def _html_table_rows(table_html: str) -> List[str]:
    """把 HTML 表格行转成「名称 数量 金额」文本行；表头 / 无金额行跳过。"""
    rows: List[str] = []
    for row_html in _HTML_ROW_RE.findall(table_html):
        cells = [_clean_cell(c) for c in _HTML_CELL_RE.findall(row_html)]
        cells = [c for c in cells if c]
        if not cells:
            continue
        amount_idx = None
        for idx in range(len(cells) - 1, -1, -1):
            if _AMOUNT_CELL_RE.match(cells[idx]):
                amount_idx = idx
                break
        if amount_idx is None:
            continue
        amount = cells[amount_idx]
        before = cells[:amount_idx]
        if not before:
            continue
        name = before[0]
        qty = " ".join(before[1:]).strip()
        rows.append((name + " " + qty + " " + amount).strip() if qty else (name + " " + amount))
    return rows


def _normalize_receipt_text(raw_text: str) -> List[str]:
    """把真实 OCR 输出规整成可解析文本行。

    覆盖：Markdown 标题 / 加粗、Markdown 竖线表格、HTML `<table>`、
    `<｜ref｜>` / `<｜box｜>` 等引用标记、残留 HTML 标签。
    """
    text = raw_text or ""
    text = _OCR_MARK_RE.sub("", text)

    def _replace_table(match) -> str:
        return "\n" + "\n".join(_html_table_rows(match.group(1))) + "\n"

    text = _HTML_TABLE_RE.sub(_replace_table, text)
    text = re.sub(r"<br\s*/?>", "\n", text, flags=re.IGNORECASE)
    text = re.sub(
        r"</?(?:p|div|section|article|li|ul|ol|h[1-6]|span)\b[^>]*>",
        "\n",
        text,
        flags=re.IGNORECASE,
    )
    text = re.sub(r"<[^>]+>", " ", text)

    lines: List[str] = []
    for raw_line in re.split(r"[\r\n;；]+", text):
        line = raw_line.strip()
        if not line:
            continue
        line = _MD_HEAD_RE.sub("", line)
        line = line.replace("**", "").replace("__", "").replace("`", "")
        line = _MD_BULLET_RE.sub("", line)
        line = re.sub(r"\s+", " ", line).strip()
        if not line:
            continue
        if "|" in line:
            if _MD_SEP_RE.fullmatch(line):
                continue
            cells = [c.strip() for c in line.strip("|").split("|")]
            cells = [c for c in cells if c and not _MD_SEP_RE.fullmatch(c)]
            if cells:
                line = " ".join(cells)
        lines.append(line)
    return lines


def parse_receipt_text(raw_text: str) -> dict:
    """收据解析器：从 OCR 原始文字里抽商户 / 时间 / 商品行 / 金额，并补营养估算。

    支持纯文本、Markdown 标题/加粗、Markdown 竖线表格、HTML `<table>` 以及
    `<｜ref｜>` / `<｜box｜>` 等 OCR 标记（真实 DeepSeek OCR 输出形态）。
    """
    raw = (raw_text or "").strip()
    if not raw:
        raise ValueError("收据 OCR 没有返回文字")
    lines = _normalize_receipt_text(raw)

    occurred_at = ""
    date_hit = None
    time_hit = None
    for ln in lines:
        dm = _DATE_RE.search(ln)
        if dm and not date_hit:
            date_hit = (int(dm.group(1)), int(dm.group(2)), int(dm.group(3)))
        tm = _TIME_RE.search(ln)
        if tm and not time_hit:
            hh, mm = int(tm.group(1)), int(tm.group(2))
            if 0 <= hh <= 23 and 0 <= mm <= 59:
                time_hit = (hh, mm)
    if date_hit:
        try:
            d = datetime(date_hit[0], date_hit[1], date_hit[2])
            occurred_at = d.strftime("%Y-%m-%d")
            if time_hit:
                occurred_at += " %02d:%02d" % time_hit
        except ValueError:
            occurred_at = ""
    elif time_hit:
        occurred_at = "%s %02d:%02d" % (
            datetime.now().strftime("%Y-%m-%d"), time_hit[0], time_hit[1]
        )

    total = None
    for ln in lines:
        m = _TOTAL_RE.search(ln)
        if m:
            try:
                total = round(float(m.group(1)), 2)
            except ValueError:
                pass
            break

    merchant = ""
    for ln in lines:
        if _looks_skip(ln) or len(ln) < 2:
            continue
        if re.fullmatch(r"[\d\s.:：/\-¥￥元]+", ln):
            continue
        # 第一条像名称的行就是商户名；商品行通常带数字，放到后面兜底
        if not re.search(r"\d+(?:\.\d{1,2})?\s*$", ln):
            merchant = re.sub(r"^(商户|门店|店名|商家)\s*[:：]\s*", "", ln).strip()[:30]
            break
    if not merchant:
        for ln in lines:
            if not _looks_skip(ln) and not re.fullmatch(r"[\d\s.:：/\-¥￥元]+", ln):
                merchant = re.sub(r"^(商户|门店|店名|商家)\s*[:：]\s*", "", ln).strip()[:30]
                break

    raw_items: List[dict] = []
    for ln in lines:
        if _looks_skip(ln):
            continue
        if merchant and ln == merchant:
            continue
        if _DATE_RE.search(ln) and len(ln) <= 30:
            continue
        name = qty = amount = None
        size = ""
        m = _ITEM_X_RE.match(ln)
        if m:
            name, qty, amount = m.group(1), float(m.group(2)), float(m.group(3))
        else:
            m = _ITEM_QTY_RE.match(ln)
            if m:
                name, size = m.group(1), m.group(2) or ""
                qty, amount = float(m.group(3)), float(m.group(4))
            else:
                m = _ITEM_NUM_RE.match(ln)
                if m:
                    name, qty, amount = m.group(1), 1.0, float(m.group(2))
                else:
                    m = _ITEM_NAME_AMOUNT_RE.match(ln)
                    if m and not re.search(r"[:：]\s*\d", ln):
                        name, qty, amount = m.group(1), 1.0, float(m.group(2))
        if not name:
            continue
        name = re.sub(r"^[\d.、)）\s]+", "", name).strip()[:30]
        if not name or len(name) < 2:
            continue
        raw_items.append({"name": name, "qty": qty, "amount": round(amount, 2),
                          "size": size})

    items: List[dict] = []
    unmatched = 0
    for it in raw_items:
        nut = _estimate_item_nutrition(it["name"], it["qty"])
        if not nut["nutrition_matched"]:
            unmatched += 1
        portion = nut["portion"]
        if it.get("size"):
            portion = "%s %g 份" % (it["size"], it["qty"])
        items.append({
            "name": it["name"],
            "qty": it["qty"],
            "amount": it["amount"],
            "portion": portion,
            "calories": nut["calories"],
            "protein": nut["protein"],
            "carbs": nut["carbs"],
            "fats": nut["fats"],
            "confidence": nut["confidence"],
            "nutrition_matched": nut["nutrition_matched"],
        })

    if total is None and items:
        total = round(sum(float(it["amount"] or 0) for it in items), 2)

    warnings: List[str] = []
    if not items:
        warnings.append("未识别到商品行，请手动补充")
    if not merchant:
        warnings.append("未识别到商户名")
    if total is None:
        warnings.append("未识别到合计金额")
    if unmatched:
        warnings.append("%d 项商品未匹配到离线食物库，营养按常见份量粗估" % unmatched)

    confidence = 0.92
    if not merchant:
        confidence -= 0.15
    if total is None:
        confidence -= 0.10
    if not items:
        confidence -= 0.35
    if items:
        confidence -= 0.25 * (unmatched / len(items))
    confidence = _clamp_conf(confidence, 0.35)

    title = merchant or (items[0]["name"] if items else "收据购买")
    meal_type = _meal_type_from_clock(occurred_at or "")
    totals = {
        "calories": sum(int(it["calories"]) for it in items),
        "protein": round(sum(float(it["protein"]) for it in items), 1),
        "carbs": round(sum(float(it["carbs"]) for it in items), 1),
        "fats": round(sum(float(it["fats"]) for it in items), 1),
    }
    uncertainty = "" if confidence >= 0.75 else "receipt_parse"
    return {
        "merchant": merchant,
        "occurred_at": occurred_at,
        "items": items,
        "total": total if total is not None else 0.0,
        "currency": "CNY",
        "title": title,
        "meal_type": meal_type,
        "calories": totals["calories"],
        "protein": totals["protein"],
        "carbs": totals["carbs"],
        "fats": totals["fats"],
        "confidence": confidence,
        "uncertainty": uncertainty,
        "needs_review": bool(uncertainty) or bool(warnings),
        "warnings": warnings,
        "raw_text": raw[:2000],
        "note": "收据已识别，确认商品和金额后入餐次。",
    }


# ---------------------------------------------------------------- 食物解析器

def _parse_json_text(text: str) -> dict:
    text = (text or "").strip()
    text = re.sub(r"^```(?:json)?|```$", "", text, flags=re.MULTILINE).strip()
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        raise ValueError("食物模型没有返回 JSON")
    raw = json.loads(text[start:end + 1])
    if not isinstance(raw, dict):
        raise ValueError("食物模型返回的不是对象")
    return raw


def parse_food_json(text: str) -> dict:
    """食物 VLM 解析器：菜名 / 食材与份量 / 置信度 / 营养估算。"""
    raw = _parse_json_text(text)
    raw_items = raw.get("items")
    items: List[dict] = []
    if isinstance(raw_items, list):
        for it in raw_items:
            if not isinstance(it, dict):
                continue
            name = str(it.get("name") or "").strip()[:40]
            if not name:
                continue
            portion = str(it.get("portion") or "").strip()[:24] or "1 份"
            cal = int(round(_clamp_num(it.get("calories"), 0, 3000, 0)))
            pro = round(_clamp_num(it.get("protein"), 0, 300, 0), 1)
            carb = round(_clamp_num(it.get("carbs"), 0, 500, 0), 1)
            fat = round(_clamp_num(it.get("fats"), 0, 300, 0), 1)
            conf = _clamp_conf(it.get("confidence"), 0.6)
            if cal <= 0:
                nut = _estimate_item_nutrition(name, 1.0)
                cal, pro, carb, fat = (
                    nut["calories"], nut["protein"], nut["carbs"], nut["fats"]
                )
                conf = min(conf, nut["confidence"])
            items.append({
                "name": name,
                "portion": portion,
                "calories": cal,
                "protein": pro,
                "carbs": carb,
                "fats": fat,
                "confidence": conf,
            })

    title = str(raw.get("title") or "").strip()[:40]
    if not title and items:
        title = items[0]["name"]
    if not title:
        raise ValueError("食物模型没有给出菜名")

    total_cal = int(round(_clamp_num(raw.get("calories"), 0, 3000, 0)))
    total_pro = round(_clamp_num(raw.get("protein"), 0, 300, 0), 1)
    total_carb = round(_clamp_num(raw.get("carbs"), 0, 500, 0), 1)
    total_fat = round(_clamp_num(raw.get("fats"), 0, 300, 0), 1)
    if total_cal <= 0 and items:
        total_cal = sum(it["calories"] for it in items)
        total_pro = round(sum(it["protein"] for it in items), 1)
        total_carb = round(sum(it["carbs"] for it in items), 1)
        total_fat = round(sum(it["fats"] for it in items), 1)
    if not items and total_cal > 0:
        items = [{
            "name": title,
            "portion": "1 份",
            "calories": total_cal,
            "protein": total_pro,
            "carbs": total_carb,
            "fats": total_fat,
            "confidence": _clamp_conf(raw.get("confidence"), 0.6),
        }]

    confidence = _clamp_conf(raw.get("confidence"), 0.6)
    if not total_cal:
        raise ValueError("食物模型没有给出营养估算")
    meal_type = str(raw.get("meal_type") or "").strip()
    if meal_type not in _MEAL_TYPES:
        meal_type = meal_type_for_hour(datetime.now().hour)
    uncertainty = str(raw.get("uncertainty") or "").strip()[:40]
    warnings: List[str] = []
    if confidence < 0.6:
        warnings.append("模型对这张照片把握不高，请确认菜名和份量")
    if not items:
        warnings.append("没有识别到具体食材")
    return {
        "title": title,
        "meal_type": meal_type,
        "items": items,
        "calories": total_cal,
        "protein": total_pro,
        "carbs": total_carb,
        "fats": total_fat,
        "confidence": confidence,
        "uncertainty": uncertainty,
        "needs_review": confidence < 0.75 or bool(uncertainty) or bool(warnings),
        "warnings": warnings,
        "note": str(raw.get("note") or "").strip()[:80]
                or "食物照片已识别，确认份量后入餐次。",
    }


# ---------------------------------------------------------------- 对外入口

def _fallback_preview(kind: str, reason: str) -> dict:
    """非严格模式下的回落：明确标 source=rule、model 留空，不冒充模型结果。"""
    base = {
        "ok": True,
        "kind": kind,
        "source": "rule",
        "model": "",
        "engine": "receipt_ocr" if kind == "receipt" else "food_vlm",
        "title": "未识别",
        "meal_type": meal_type_for_hour(datetime.now().hour),
        "items": [],
        "calories": 0,
        "protein": 0.0,
        "carbs": 0.0,
        "fats": 0.0,
        "confidence": 0.2,
        "uncertainty": "model_fallback",
        "needs_review": True,
        "warnings": [
            "识别模型暂时不可用（%s），已回落为手动补充；没有生成模型结果。" % reason
        ],
        "note": "模型不可用，请手动补充这一餐。",
    }
    if kind == "receipt":
        base.update({
            "merchant": "",
            "occurred_at": "",
            "total": 0.0,
            "currency": "CNY",
            "raw_text": "",
        })
    return base


def recognize_image(kind: str, image_data: bytes, content_type: str) -> dict:
    """双通道识别入口。返回结构化预览，不落库。"""
    kind = validate_kind(kind)
    mime = validate_image(image_data, content_type)
    if kind == "receipt":
        cfg = config.receipt_model_config()
        label = "收据识别模型"
        engine = "receipt_ocr"
    else:
        cfg = config.food_model_config()
        label = "食物识别模型"
        engine = "food_vlm"

    if not cfg.get("api_key"):
        raise netguard.ModelUnavailable(
            "未配置%s密钥（环境变量 %s）；不会返回模拟结果" % (label, cfg["key_env"])
        )

    try:
        if kind == "receipt":
            raw_text = call_receipt_model(image_data, mime, cfg)
            preview = parse_receipt_text(raw_text)
        else:
            raw_json = call_food_model(image_data, mime, cfg)
            preview = parse_food_json(raw_json)
    except netguard.ModelUnavailable:
        raise
    except Exception as exc:  # 网络 / 超时 / 响应格式问题
        if netguard.STRICT_MODEL:
            raise netguard.ModelUnavailable(
                "%s暂时不可用：%s" % (label, type(exc).__name__)
            )
        return _fallback_preview(kind, type(exc).__name__)

    preview.update({
        "ok": True,
        "kind": kind,
        "source": "model",
        "model": cfg["model"],
        "engine": engine,
    })
    return preview


def model_configs_summary() -> Dict[str, dict]:
    """只报配置名与密钥是否就位，给测试/健康检查用（绝不返回密钥本身）。"""
    out = {}
    for name, fn in (("food", config.food_model_config),
                     ("receipt", config.receipt_model_config)):
        cfg = fn()
        out[name] = {
            "model": cfg["model"],
            "url": cfg["url"],
            "key_present": bool(cfg["api_key"]),
        }
    return out
