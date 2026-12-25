package com.mealloop.app;

/** 一天的数据：QER 三项评分 + 当天摄入。趋势图两种模式都用它。 */
public class DayScore {
    public final String label;
    public final String weekday;
    public final String date;
    public final int q;
    public final int e;
    public final int r;
    public final double calories;
    public final double protein;
    public final double carbs;
    public final double fats;
    public final double targetCalories;
    public final double targetProtein;
    public final double targetCarbs;
    public final double targetFats;
    public final int firstMin;
    public final int lastMin;
    public final int mealCount;

    public DayScore(String label, String weekday, String date,
                    int q, int e, int r,
                    double calories, double protein, double carbs, double fats,
                    double targetCalories, double targetProtein,
                    double targetCarbs, double targetFats,
                    int firstMin, int lastMin, int mealCount) {
        this.label = label;
        this.weekday = weekday;
        this.date = date;
        this.q = q;
        this.e = e;
        this.r = r;
        this.calories = calories;
        this.protein = protein;
        this.carbs = carbs;
        this.fats = fats;
        this.targetCalories = targetCalories;
        this.targetProtein = targetProtein;
        this.targetCarbs = targetCarbs;
        this.targetFats = targetFats;
        this.firstMin = firstMin;
        this.lastMin = lastMin;
        this.mealCount = mealCount;
    }

    public boolean hasData() {
        return q >= 0 && firstMin >= 0;
    }

    public String describeTimes() {
        if (firstMin < 0) return label + " " + weekday + " · 这天没记录";
        return label + " " + weekday + " · 首餐 " + clock(firstMin)
                + " · 末餐 " + clock(lastMin) + " · " + mealCount + " 餐";
    }

    private static String clock(int minutes) {
        return String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }

    public int get(int index) {
        if (index == 0) return q;
        if (index == 1) return e;
        return r;
    }

    private static float ratio(double value, double target, double fallback) {
        double t = target > 0 ? target : fallback;
        return (float) (value / t);
    }

    public float calorieRatio() {
        return ratio(calories, targetCalories, 1400);
    }

    public float proteinRatio() {
        return ratio(protein, targetProtein, 100);
    }

    public float carbRatio() {
        return ratio(carbs, targetCarbs, 180);
    }

    public float fatRatio() {
        return ratio(fats, targetFats, 60);
    }

    public String describe() {
        return label + " " + weekday + " · 质量 " + q + " · 能量 " + e + " · 节律 " + r;
    }

    public String describeIntake() {
        return label + " · 热量 " + Math.round(calories) + " · 蛋白 " + Math.round(protein)
                + "g · 碳水 " + Math.round(carbs) + "g · 脂肪 " + Math.round(fats) + "g";
    }
}
