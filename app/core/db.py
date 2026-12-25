"""SQLite 数据层：建表、轻量迁移、演示数据种子。

DB 路径可用环境变量 `MEALLOOP_DB_PATH` 覆盖（测试用临时库，不碰 demo.db）。
"""

from __future__ import annotations

import json
import os
import sqlite3
from datetime import datetime, timedelta
from pathlib import Path

_DEFAULT_DB = str(Path(__file__).resolve().parents[2] / "demo.db")
DB_PATH = os.environ.get("MEALLOOP_DB_PATH") or _DEFAULT_DB

SCHEMA = """
CREATE TABLE IF NOT EXISTS users (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    goal TEXT DEFAULT '',
    food_sources TEXT DEFAULT '[]',
    dining_scene TEXT DEFAULT '',
    health_constraint TEXT DEFAULT 'none',
    meal_rhythm TEXT DEFAULT 'regular',
    training_day INTEGER DEFAULT 0,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS chat_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    question TEXT NOT NULL,
    answer TEXT NOT NULL,
    kind TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS presets (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    plan_json TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS meals (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    eaten_at TEXT NOT NULL,
    meal_type TEXT NOT NULL,
    title TEXT NOT NULL,
    source TEXT DEFAULT '',
    texture TEXT DEFAULT 'solid',
    confidence REAL DEFAULT 0.9,
    calories INTEGER DEFAULT 0,
    protein REAL DEFAULT 0,
    carbs REAL DEFAULT 0,
    fats REAL DEFAULT 0,
    qer_quality INTEGER DEFAULT 0,
    qer_energy INTEGER DEFAULT 0,
    qer_rhythm INTEGER DEFAULT 0,
    items TEXT DEFAULT '[]',
    status TEXT DEFAULT 'auto',
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS feedback (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    meal_id INTEGER NOT NULL,
    user_id INTEGER NOT NULL,
    action TEXT NOT NULL,
    corrected_title TEXT DEFAULT '',
    corrected_items TEXT DEFAULT '',
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS undo_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    meal_id INTEGER DEFAULT 0,
    feedback_id INTEGER DEFAULT 0,
    kind TEXT NOT NULL,
    payload TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS settings (
    user_id INTEGER PRIMARY KEY,
    ask_enabled INTEGER DEFAULT 1,
    ask_daily_limit INTEGER DEFAULT 2,
    skip_date TEXT DEFAULT '',
    gap_dismissed_date TEXT DEFAULT '',
    gap_check_enabled INTEGER DEFAULT 1,
    updated_at TEXT NOT NULL
);
"""


def get_conn():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


def now_str():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def today_str():
    return datetime.now().strftime("%Y-%m-%d")


def _seed_meals(conn, user_id: int):
    today = today_str()
    meals = [
        {
            "time": "07:30",
            "type": "早餐",
            "title": "希腊酸奶配牛油果和水煮蛋",
            "source": "自己做（线下买菜）",
            "texture": "solid",
            "confidence": 0.93,
            "calories": 420,
            "protein": 28,
            "carbs": 32,
            "fats": 20,
            "q": 82,
            "e": 76,
            "r": 88,
            "items": [
                {"name": "希腊酸奶", "portion": "150g", "confidence": 0.96},
                {"name": "牛油果", "portion": "半个", "confidence": 0.94},
                {"name": "水煮蛋", "portion": "2 个", "confidence": 0.97},
                {"name": "黑咖啡", "portion": "1 杯", "confidence": 0.98},
            ],
        },
        {
            "time": "12:30",
            "type": "午餐",
            "title": "鸡胸肉糙米饭配西兰花",
            "source": "食堂",
            "texture": "mixed",
            "confidence": 0.81,
            "calories": 650,
            "protein": 42,
            "carbs": 70,
            "fats": 18,
            "q": 75,
            "e": 80,
            "r": 78,
            "items": [
                {"name": "鸡胸肉", "portion": "120g", "confidence": 0.88},
                {"name": "糙米饭", "portion": "180g", "confidence": 0.86},
                {"name": "西兰花", "portion": "100g", "confidence": 0.9},
            ],
        },
        {
            "time": "15:10",
            "type": "加餐",
            "title": "南瓜汤",
            "source": "外卖",
            "texture": "pureed",
            "confidence": 0.58,
            "calories": 180,
            "protein": 5,
            "carbs": 28,
            "fats": 6,
            "q": 68,
            "e": 62,
            "r": 72,
            "items": [
                {"name": "南瓜汤", "portion": "300ml", "confidence": 0.58},
            ],
        },
        {
            "time": "19:30",
            "type": "晚餐",
            "title": "饺子",
            "source": "外卖",
            "texture": "filled",
            "uncertainty": "composition",
            "confidence": 0.56,
            "calories": 480,
            "protein": 18,
            "carbs": 58,
            "fats": 17,
            "q": 72,
            "e": 70,
            "r": 74,
            "items": [
                {"name": "饺子", "portion": "12 个", "confidence": 0.56},
            ],
        },
    ]
    for m in meals:
        conn.execute(
            """
            INSERT INTO meals
              (user_id, eaten_at, meal_type, title, source, texture, uncertainty,
               confidence, calories, protein, carbs, fats, qer_quality, qer_energy,
               qer_rhythm, items, status, image_kind, recognition_source, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'auto', '', '', ?)
            """,
            (
                user_id,
                f"{today} {m['time']}",
                m["type"],
                m["title"],
                m["source"],
                m["texture"],
                m.get("uncertainty", ""),
                m["confidence"],
                m["calories"],
                m["protein"],
                m["carbs"],
                m["fats"],
                m["q"],
                m["e"],
                m["r"],
                json.dumps(m["items"], ensure_ascii=False),
                now_str(),
            ),
        )


def seed(conn):
    now = now_str()
    # 演示账号预设成 30 天前注册，日历/趋势才有足够历史可看。
    signup = (datetime.now() - timedelta(days=30)).strftime("%Y-%m-%d %H:%M:%S")
    cur = conn.execute(
        "INSERT INTO users (name, goal, food_sources, dining_scene, health_constraint, meal_rhythm, training_day, created_at) VALUES (?, ?, ?, ?, 'none', 'regular', 0, ?)",
        (
            "Demo 用户",
            "精力稳定",
            json.dumps(["自己做（线下买菜）", "点外卖"], ensure_ascii=False),
            "家常菜为主",
            signup,
        ),
    )
    user_id = cur.lastrowid
    _seed_meals(conn, user_id)
    conn.execute(
        "INSERT INTO settings (user_id, ask_enabled, ask_daily_limit, skip_date, gap_dismissed_date, gap_check_enabled, updated_at) VALUES (?, 1, 2, '', '', 1, ?)",
        (user_id, now),
    )
    conn.commit()


def init_db():
    conn = get_conn()
    conn.executescript(SCHEMA)
    # 轻量迁移：老库补列，避免 CREATE TABLE IF NOT EXISTS 不生效
    cols = {row[1] for row in conn.execute("PRAGMA table_info(meals)").fetchall()}
    for col, ddl in (
        ("uncertainty", "TEXT DEFAULT ''"),
        ("image_kind", "TEXT DEFAULT ''"),
        ("recognition_source", "TEXT DEFAULT ''"),
    ):
        if col not in cols:
            conn.execute(f"ALTER TABLE meals ADD COLUMN {col} {ddl}")
    user_cols = {row[1] for row in conn.execute("PRAGMA table_info(users)").fetchall()}
    for col, ddl in (
        ("health_constraint", "TEXT DEFAULT 'none'"),
        ("meal_rhythm", "TEXT DEFAULT 'regular'"),
        ("training_day", "INTEGER DEFAULT 0"),
        ("sex", "TEXT DEFAULT ''"),
        ("age", "INTEGER DEFAULT 0"),
        ("height_cm", "REAL DEFAULT 0"),
        ("weight_kg", "REAL DEFAULT 0"),
        ("activity", "TEXT DEFAULT ''"),
        ("target_calories", "INTEGER DEFAULT 0"),
        ("target_protein", "REAL DEFAULT 0"),
        ("target_carbs", "REAL DEFAULT 0"),
        ("target_fats", "REAL DEFAULT 0"),
        ("plan_json", "TEXT DEFAULT ''"),
    ):
        if col not in user_cols:
            conn.execute(f"ALTER TABLE users ADD COLUMN {col} {ddl}")
    setting_cols = {row[1] for row in conn.execute("PRAGMA table_info(settings)").fetchall()}
    if "gap_dismissed_date" not in setting_cols:
        conn.execute("ALTER TABLE settings ADD COLUMN gap_dismissed_date TEXT DEFAULT ''")
    if "gap_check_enabled" not in setting_cols:
        conn.execute("ALTER TABLE settings ADD COLUMN gap_check_enabled INTEGER DEFAULT 1")
    count = conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
    if count == 0:
        seed(conn)
    conn.commit()
    conn.close()


def reset_demo():
    conn = get_conn()
    conn.executescript(
        """
        DELETE FROM undo_log;
        DELETE FROM feedback;
        DELETE FROM meals;
        DELETE FROM settings;
        DELETE FROM users;
        DELETE FROM sqlite_sequence
          WHERE name IN ('users', 'meals', 'feedback', 'undo_log');
        """
    )
    seed(conn)
    conn.close()
