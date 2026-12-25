"""所有 POST 接口的请求体定义。"""

from __future__ import annotations

from typing import List, Optional

from pydantic import BaseModel


class OnboardingIn(BaseModel):
    sex: str = "male"
    age: int = 24
    height: float = 175
    weight: float = 70
    activity: str = "light"
    goal: str = "none"
    food_sources: List[str] = []
    dining_scene: str = ""
    meal_rhythm: str = "regular"
    calories: Optional[int] = None
    protein: Optional[float] = None
    carbs: Optional[float] = None
    fats: Optional[float] = None


class PlanIn(BaseModel):
    mode: str = "simple"
    week: List[str] = []
    days: dict = {}
    cycle_weeks: int = 4
    start_date: str = ""


class PresetIn(BaseModel):
    name: str


class AskIn(BaseModel):
    question: str
    mode: str = "auto"


class MealNewIn(BaseModel):
    eaten_time: str = "12:00"
    meal_type: str = "加餐"
    title: str
    source: str = ""
    calories: Optional[int] = None
    protein: Optional[float] = None
    carbs: Optional[float] = None
    fats: Optional[float] = None
    # 图片识别链路扩展字段（不传时保持原有手动补记行为）
    confidence: Optional[float] = None
    items: Optional[List[dict]] = None
    uncertainty: str = ""
    image_kind: str = ""
    recognition_source: str = ""


class ImageMealIn(BaseModel):
    """把一次图片识别的预览确认落库。"""

    kind: str  # receipt | food
    title: str
    meal_type: str = "加餐"
    eaten_time: str = ""
    dining_source: str = ""
    items: List[dict] = []
    calories: Optional[int] = None
    protein: Optional[float] = None
    carbs: Optional[float] = None
    fats: Optional[float] = None
    confidence: float = 0.8
    uncertainty: str = ""
    recognition_source: str = "model"
    model: str = ""
    note: str = ""


class FeedbackIn(BaseModel):
    meal_id: int
    action: str
    corrected_title: Optional[str] = None


class SettingsIn(BaseModel):
    ask_enabled: bool
    ask_daily_limit: int = 2
    gap_check_enabled: bool = True


class ProfileIn(BaseModel):
    health_constraint: str = "none"
    meal_rhythm: str = "regular"


class TrainingDayIn(BaseModel):
    training_day: bool


class GapIn(BaseModel):
    action: str
    title: Optional[str] = None


class MealEditIn(BaseModel):
    meal_id: int
    field: str
    value: str = ""
    item_index: Optional[int] = None


class UndoIn(BaseModel):
    meal_id: Optional[int] = None
