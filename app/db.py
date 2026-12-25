"""兼容旧导入路径 `app.db`；实现已迁到 `app.core.db`。

新代码请直接 `from .core import db`。注意：测试若要改库路径，改 `app.core.db.DB_PATH`。
"""

from .core.db import (  # noqa: F401
    DB_PATH,
    SCHEMA,
    get_conn,
    init_db,
    now_str,
    reset_demo,
    seed,
    today_str,
)
