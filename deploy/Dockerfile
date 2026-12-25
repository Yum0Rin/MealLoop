# MealLoop 后端镜像（FastAPI）
#
# 构建上下文必须是**仓库根目录**，因为 Dockerfile 要从根目录取 requirements.txt 和 app/：
#   docker build -f deploy/Dockerfile -t mealloop:latest .
#
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /srv/mealloop

COPY requirements.txt /srv/mealloop/requirements.txt
RUN pip install --no-cache-dir -r requirements.txt

# app/ 必须放在 /srv/mealloop/app：
# app/db.py 的 DB_PATH = app 包目录的上一级/demo.db，也就是 /srv/mealloop/demo.db。
# 后端源码不改（demo.db 的位置是代码里定死的），所以用软链把库文件指到挂载卷上：
#   /srv/mealloop/demo.db -> /srv/mealloop/data/demo.db
COPY app /srv/mealloop/app
RUN mkdir -p /srv/mealloop/data \
    && ln -sf /srv/mealloop/data/demo.db /srv/mealloop/demo.db

# 挂这个卷，demo.db 与 agent_cache.json 的落盘都在卷里，容器重建不丢数据
VOLUME ["/srv/mealloop/data"]

EXPOSE 8010

# 容器内监听 0.0.0.0；公网入口交给宿主机上的 nginx（compose 里只映射到 127.0.0.1）
CMD ["python", "-m", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8010"]
