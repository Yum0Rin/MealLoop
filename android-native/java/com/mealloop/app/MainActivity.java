package com.mealloop.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.MetricAffectingSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;


import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    // 去 AI 味后的配色：冷调纸面 + 深松绿主色，不用暖奶油底 + 陶土色那套模板。
    private static final int BG = 0xFFF1F3F0;
    private static final int CARD = 0xFFFBFCFA;
    private static final int INK = 0xFF18211C;
    private static final int MUTED = 0xFF5F6B64;
    private static final int BRAND = 0xFF1E6B58;
    private static final int SAGE = 0xFF5C8A6A;
    private static final int INDIGO = 0xFF476A86;
    private static final int BORDER = 0xFFDCE3DE;
    private static final int BACKDROP = 0xFFE4E9E5;
    private static final int SOFT = 0xFFECF1ED;
    private static final int ACCENT_BG = 0xFFE7F1EC;
    // 警示色：超标 / 需要留意，和主色分开，避免「重点色到处都是」。
    private static final int WARN = 0xFFB03A2E;

    // 字号阶梯：页面标题 / 卡标题 / 正文 / 辅助 / 极小。新代码只从这里取。
    private static final float T_PAGE = 24f;
    private static final float T_CARD = 15f;
    private static final float T_BODY = 14f;
    private static final float T_SUB = 12f;
    private static final float T_MICRO = 11f;
    private static final float T_NUM = 26f;

    private static final int TAB_TODAY = 0;
    private static final int TAB_METRICS = 1;
    private static final int TAB_ASK = 2;
    private static final int TAB_SETTINGS = 3;

    private static final int SCREEN_TODAY = 0;
    private static final int SCREEN_METRICS = 1;
    private static final int SCREEN_SETTINGS = 2;
    private static final int SCREEN_MEAL = 3;
    private static final int SCREEN_NEW = 4;
    private static final int SCREEN_PROFILE = 5;
    private static final int SCREEN_GOALS = 6;
    private static final int SCREEN_ONBOARD = 7;
    private static final int SCREEN_PLAN = 8;
    private static final int SCREEN_ASK = 10;
    private static final int SCREEN_ORDER = 11;

    private FrameLayout content;
    private View navBar;
    private ScrollView pageScroll;
    private int restoreScrollY = -1;
    private IconView[] tabIcons = new IconView[4];
    private TextView[] tabLabels = new TextView[4];
    private View[] tabDots = new View[4];
    private int activeTab = TAB_TODAY;
    private int screen = SCREEN_TODAY;
    private int mealId = -1;
    private int settingsFocus = 0; // 1 = 询问方式卡片，进入设置后滚动并高亮
    private int metricsDays = 7;
    private int trendMode = TrendLineView.MODE_QER;
    private int[] metricsHourHist = new int[24];
    private String metricsMonth = "";
    private boolean calCollapsed = false;
    // 趋势卡就地更新的挂钩：7/30 切换只换这块的数据，不重建整页（重建会把滚动位置弄丢）。
    private List<DayScore> trendPoints = new ArrayList<DayScore>();
    private TrendLineView trendBars;
    private TextView trendRangeSub;
    private Runnable trendRepaint;
    private Runnable daysRepaint;
    private LinearLayout trendPanel;
    private boolean[] trendLoadedFlag;
    private final int[] tabScrollY = {-1, -1, -1, -1};
    private int pendingScrollY = -1;
    private boolean insightExpanded = false;
    private boolean trendInsightExpanded = false;
    private boolean faqExpanded = false;

    // 图片识别：选来源 → 选图 → 识别中 → 预览确认（screen 仍复用 SCREEN_NEW）。
    private static final int REQ_PICK_IMAGE = 4101;
    private int newStage = 0; // 0 选来源，1 选图，2 识别中，3 预览
    private String newKind = "";
    private String newError = "";
    private byte[] newImageBytes;
    private String newImageMime = "image/jpeg";
    private String newImageName = "photo.jpg";
    private JSONObject recogResult;

    // 新手引导的临时选择，只在走流程时用。
    private int obStep = 0;
    private String obSex = "male";
    private int obAge = 24;
    private double obHeight = 175;
    private double obWeight = 70;
    private String obActivity = "light";
    private final List<String> obSources = new ArrayList<>();
    private String obRhythm = "regular";
    private String obGoal = "none";
    private double obKcal = 0, obProtein = 0, obCarbs = 0, obFats = 0;
    private boolean obManual = false;
    private EditText[] obManualFields = new EditText[4];
    private Bitmap pendingSaveCard;
    private final List<AskMessage> askMessages = new ArrayList<>();
    private void hideKeyboard(View v) {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private boolean asking = false;

    // 高级计划：编辑中的计划、推荐值、预设列表。
    private JSONObject planEdit;
    private JSONObject planDefaults;
    private JSONArray planPresets = new JSONArray();
    private final java.util.Map<String, EditText[]> planInputs = new java.util.HashMap<>();
    private float density;
    private Typeface serifFace;
    private Typeface sansFace;
    private Typeface sansBoldFace;
    private Typeface latinSerifFace;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        loadFonts();

        Window win = getWindow();
        win.setStatusBarColor(BG);
        win.setNavigationBarColor(BG);
        win.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BACKDROP);

        LinearLayout app = new LinearLayout(this);
        app.setOrientation(LinearLayout.VERTICAL);
        app.setBackgroundColor(BG);

        FrameLayout.LayoutParams appLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        appLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(app, appLp);

        content = new FrameLayout(this);
        app.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        navBar = buildNav();
        app.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        boolean onboarded = getSharedPreferences("mealloop", MODE_PRIVATE)
                .getBoolean("onboarded", false);
        if (onboarded) selectTab(TAB_TODAY);
        else showOnboarding(0);
    }

    private void loadFonts() {
        try {
            serifFace = Typeface.createFromAsset(getAssets(), "fonts/NotoSerifSC-SemiBold.ttf");
        } catch (Exception e) {
            serifFace = Typeface.SERIF;
        }
        try {
            sansFace = Typeface.createFromAsset(getAssets(), "fonts/NotoSansSC-Regular.ttf");
        } catch (Exception e) {
            sansFace = Typeface.DEFAULT;
        }
        try {
            sansBoldFace = Typeface.createFromAsset(getAssets(), "fonts/NotoSansSC-SemiBold.ttf");
        } catch (Exception e) {
            sansBoldFace = Typeface.DEFAULT_BOLD;
        }
        try {
            latinSerifFace = Typeface.createFromAsset(getAssets(), "fonts/Gelasio-Bold.ttf");
        } catch (Exception e) {
            latinSerifFace = Typeface.SERIF;
        }
    }

    // ---------------------------------------------------------------- 外壳

    private View buildAppBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), 0, dp(18), 0);
        bar.setBackgroundColor(BG);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setGravity(Gravity.CENTER_VERTICAL);

        TextView mark = tv("◎", 22, BRAND, false);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        brand.addView(mark);

        TextView name = tv("MealLoop", 18, INK, true);
        name.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.leftMargin = dp(6);
        brand.addView(name, nameLp);

        bar.addView(brand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(badge("演示版"));
        return bar;
    }

    private View buildNav() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(CARD);
        wrap.addView(divider(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(0, dp(6), 0, dp(7));

        String[] labels = {"今日", "数据", "问问", "设置"};
        for (int i = 0; i < 4; i++) {
            final int index = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(4), 0, dp(4));

            IconView icon = new IconView(this, i);
            tabIcons[i] = icon;
            icon.setContentDescription(labels[i] + "页");
            tab.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView label = tv(labels[i], 11, MUTED, false);
            tabLabels[i] = label;
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = dp(2);
            tab.addView(label, labelLp);

            View dot = new View(this);
            dot.setBackground(round(BRAND, 999, 0));
            tabDots[i] = dot;
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(4), dp(4));
            dotLp.topMargin = dp(4);
            dot.setAlpha(i == 0 ? 1f : 0f);
            tab.addView(dot, dotLp);

            tab.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(index); }
            });
            nav.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        wrap.addView(nav);
        return wrap;
    }

    private void selectTab(int index) {
        if (activeTab >= 0 && activeTab < 4 && pageScroll != null) {
            tabScrollY[activeTab] = pageScroll.getScrollY();
        }
        activeTab = index;
        mealId = -1;
        if (navBar != null) navBar.setVisibility(View.VISIBLE);
        pendingScrollY = Math.max(0, tabScrollY[index]);
        for (int i = 0; i < 4; i++) {
            boolean on = i == index;
            int color = on ? BRAND : MUTED;
            tabIcons[i].setIconColor(color);
            tabLabels[i].setTextColor(color);
            tabLabels[i].setTypeface(on ? sansBoldFace : sansFace);
            View dotView = tabDots[i];
            if (dotView != null) {
                dotView.animate().cancel();
                dotView.animate().alpha(on ? 1f : 0f)
                        .scaleX(on ? 1f : 0.6f).scaleY(on ? 1f : 0.6f)
                        .setDuration(150).start();
            }
            if (on) {
                final View icon = tabIcons[i];
                icon.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110)
                        .withEndAction(new Runnable() {
                            @Override public void run() {
                                icon.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                            }
                        }).start();
            }
        }
        if (index == TAB_TODAY) loadToday();
        else if (index == TAB_METRICS) loadMetrics();
        else if (index == TAB_ASK) loadAsk();
        else loadSettings();
    }

    // ---------------------------------------------------------------- 数据加载

    private void loadToday() {
        beginLoad(SCREEN_TODAY);
        Api.get("/api/today", new Api.Cb() {
            @Override public void ok(JSONObject body) { renderToday(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void loadMetrics() {
        beginLoad(SCREEN_METRICS);
        Api.get("/api/metrics?days=" + metricsDays
                + (metricsMonth.length() == 0 ? "" : "&month=" + metricsMonth), new Api.Cb() {
            @Override public void ok(JSONObject body) { renderMetrics(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void loadSettings() {
        beginLoad(SCREEN_SETTINGS);
        Api.get("/api/settings", new Api.Cb() {
            @Override public void ok(JSONObject body) { renderSettings(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void openProfile() {
        pendingScrollY = 0;
        beginLoad(SCREEN_PROFILE);
        Api.get("/api/settings", new Api.Cb() {
            @Override public void ok(JSONObject body) { renderProfile(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void openMeal(final int id) {
        pendingScrollY = 0;
        beginLoad(SCREEN_MEAL);
        mealId = id;
        Api.get("/api/meal/" + id, new Api.Cb() {
            @Override public void ok(JSONObject body) { renderMeal(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void reloadMeal() {
        if (pageScroll != null) pendingScrollY = pageScroll.getScrollY();
        if (mealId > 0) openMeal(mealId);
        else loadToday();
    }

    /** 进入某个页面：同页刷新就保留旧页面和滚动位置，换页才摆骨架。 */
    private void beginLoad(int target) {
        boolean samePage = screen == target && pageScroll != null
                && pageScroll.getParent() == content;
        if (samePage) {
            pendingScrollY = pageScroll.getScrollY();
        } else {
            if (pendingScrollY < 0) pendingScrollY = 0;
            trendBars = null;
            trendRepaint = null;
            daysRepaint = null;
            showSkeleton(target);
        }
        screen = target;
    }

    private void showLoading() {
        content.removeAllViews();
        TextView t = tv("加载中…", 14, MUTED, false);
        t.setGravity(Gravity.CENTER);
        content.addView(t, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void showError(String message) {
        content.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(24), dp(28), dp(24));
        TextView mark = tv("!", 22, BRAND, true);
        mark.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        markLp.gravity = Gravity.CENTER_HORIZONTAL;
        markLp.bottomMargin = dp(12);
        LinearLayout icon = new LinearLayout(this);
        icon.setOrientation(LinearLayout.VERTICAL);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(round(ACCENT_BG, 999, 0xFFC4D9D0));
        icon.addView(mark, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(icon, markLp);
        TextView head = tv("连不上服务", 20, INK, true);
        head.setGravity(Gravity.CENTER);
        box.addView(head);
        addSpace(box, 6);
        TextView why = tv(message, 12.5f, MUTED, false);
        why.setGravity(Gravity.CENTER);
        box.addView(why);
        addSpace(box, 4);
        TextView tip = tv("确认服务已经启动、手机和它在同一网络，好了点重试。",
                11.5f, MUTED, false);
        tip.setGravity(Gravity.CENTER);
        box.addView(tip);
        addSpace(box, 18);
        LinearLayout actions = horizontal();
        actions.setGravity(Gravity.CENTER);
        TextView retry = btn("重试", true);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (screen == SCREEN_MEAL && mealId > 0) openMeal(mealId);
                else if (screen == SCREEN_METRICS) loadMetrics();
                else if (screen == SCREEN_PROFILE) openProfile();
                else if (screen == SCREEN_GOALS) openGoals();
                else if (screen == SCREEN_PLAN) openPlan();
                else if (screen == SCREEN_ONBOARD) showOnboarding(obStep);
                else if (screen == SCREEN_SETTINGS) loadSettings();
                else loadToday();
            }
        });
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                dp(116), dp(44));
        retryLp.rightMargin = dp(10);
        actions.addView(retry, retryLp);
        TextView back = btn("回今日", false);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTab(TAB_TODAY); }
        });
        actions.addView(back, new LinearLayout.LayoutParams(dp(116), dp(44)));
        box.addView(actions);
        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void setPage(LinearLayout column) {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(BG);
        final TextView pullHint = tv("下拉刷新", T_MICRO, MUTED, false);
        pullHint.setGravity(Gravity.CENTER);
        pullHint.setAlpha(0f);
        pullHint.setBackground(round(0xFFE4EAE6, 999, 0));
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                dp(120), dp(24), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hintLp.topMargin = dp(6);
        page.addView(pullHint, hintLp);

        PullRefreshScrollView sv = new PullRefreshScrollView(this, pullHint);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mountPage(page);
        pageScroll = sv;
        sv.setOnRefresh(new PullRefreshScrollView.OnRefresh() {
            @Override public void onRefresh() { refreshCurrent(); }
        });
        int target = pendingScrollY >= 0 ? pendingScrollY : restoreScrollY;
        pendingScrollY = -1;
        restoreScrollY = -1;
        if (target > 0) {
            final int y = target;
            sv.post(new Runnable() {
                @Override public void run() { pageScroll.scrollTo(0, y); }
            });
        }
    }

    private void refreshCurrent() {
        if (screen == SCREEN_MEAL && mealId > 0) openMeal(mealId);
        else if (screen == SCREEN_METRICS) loadMetrics();
        else if (screen == SCREEN_SETTINGS) loadSettings();
        else if (screen == SCREEN_PROFILE) openProfile();
        else if (screen == SCREEN_GOALS) openGoals();
        else if (screen == SCREEN_PLAN) openPlan();
        else loadToday();
    }

    /** 加载骨架：先把页面框架摆出来，数据到了再填，避免整页闪成「加载中…」。 */
    /** 骨架按目标页真实的卡片数量和高度摆，数据到了不跳版。 */
    private void showSkeleton(int target) {
        if (target == SCREEN_ASK) {
            LinearLayout top = vert();
            top.setPadding(dp(18), dp(14), dp(18), dp(6));
            top.addView(skLine(dp(64), dp(22)));
            addSpace(top, 8);
            top.addView(skLine(dp(240), dp(12)));
            LinearLayout col = pageColumn();
            addSpace(col, 6);
            for (int i = 0; i < 4; i++) {
                View b = new View(this);
                b.setBackground(round(0xFFE2E8E4, 14, 0));
                b.setAlpha(i % 2 == 0 ? 0.55f : 0.85f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        i % 2 == 0 ? dp(210) : dp(250), dp(i % 2 == 0 ? 34 : 62));
                lp.bottomMargin = dp(12);
                lp.gravity = i % 2 == 0 ? Gravity.RIGHT : Gravity.LEFT;
                col.addView(b, lp);
            }
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(dp(18), dp(10), dp(18), dp(14));
            bar.addView(skLine(0, dp(40), 1f));
            setPagePlain(top, col, bar);
            return;
        }
        int[] heights;
        switch (target) {
            case SCREEN_METRICS: heights = new int[]{calCollapsed ? 96 : 330, 336, 40}; break;
            case SCREEN_SETTINGS: heights = new int[]{112, 196, 168, 150, 96}; break;
            case SCREEN_PROFILE: heights = new int[]{150, 226, 168}; break;
            case SCREEN_GOALS: heights = new int[]{250, 196}; break;
            case SCREEN_PLAN: heights = new int[]{214, 264, 120}; break;
            case SCREEN_MEAL: heights = new int[]{150, 220, 132}; break;
            default: heights = new int[]{196, 132, 214}; break;
        }
        LinearLayout col = pageColumn();
        addSpace(col, 6);
        col.addView(skLine(dp(140), dp(24)));
        addSpace(col, 10);
        col.addView(skLine(dp(210), dp(13)));
        addSpace(col, 22);
        for (int h : heights) {
            LinearLayout block = card();
            block.addView(skLine(dp(104), dp(16)));
            addSpace(block, 12);
            View body = new View(this);
            body.setBackground(round(0xFFE2E8E4, 12, 0));
            body.setAlpha(0.6f);
            block.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(Math.max(24, h - 28))));
            col.addView(block);
        }
        setPage(col);
    }

    private View skLine(int w, int h) {
        return skLine(w, h, 0f);
    }

    private View skLine(int w, int h, float weight) {
        View v = new View(this);
        v.setBackground(round(0xFFE2E8E4, 999, 0));
        v.setAlpha(0.7f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                weight > 0 ? 0 : w, h, weight);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout pageColumn() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(14), dp(18), dp(20));
        return col;
    }

    private void animateNumber(final TextView v, final int to) {
        ValueAnimator a = ValueAnimator.ofInt(0, to);
        a.setDuration(900);
        a.setInterpolator(new DecelerateInterpolator(1.4f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator anim) {
                v.setText(String.valueOf(anim.getAnimatedValue()));
            }
        });
        a.start();
    }

    private void pressable(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                }
                return false;
            }
        });
    }

    // ---------------------------------------------------------------- 新手引导

    private void showOnboarding(int step) {
        obStep = step;
        screen = SCREEN_ONBOARD;
        if (navBar != null) navBar.setVisibility(View.GONE);
        if (step == 3 && obKcal <= 0) {
            fetchOnboardingPlan();
            return;
        }
        renderOnboarding();
    }

    private void fetchOnboardingPlan() {
        String url = "/api/onboarding/plan?sex=" + obSex + "&age=" + obAge
                + "&height=" + obHeight + "&weight=" + obWeight
                + "&activity=" + obActivity + "&goal=" + obGoal;
        showSkeleton(SCREEN_ONBOARD);
        Api.get(url, new Api.Cb() {
            @Override public void ok(JSONObject b) {
                obKcal = b.optDouble("calories");
                obProtein = b.optDouble("protein");
                obCarbs = b.optDouble("carbs");
                obFats = b.optDouble("fats");
                renderOnboarding();
            }
            @Override public void fail(String m) {
                toast("算不出目标，检查本机服务：" + m);
                showOnboarding(2);
            }
        });
    }

    private void setPagePlain(LinearLayout column, View footer) {
        setPagePlain(null, column, footer);
    }

    /** header / footer 钉在屏幕外，只有 column 随内容滚动。 */
    private void setPagePlain(View header, LinearLayout column, View footer) {
        LinearLayout wrap = vert();
        wrap.setBackgroundColor(BG);
        if (header != null) wrap.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrap.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (footer != null) {
            LinearLayout bar = vert();
            bar.setPadding(dp(16), dp(8), dp(16), dp(16));
            bar.setBackgroundColor(BG);
            bar.addView(footer, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.addView(bar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        mountPage(wrap);
        pageScroll = sv;
        sv.scrollTo(0, 0);
    }

    /** 新页盖在旧页上淡入，避免整屏重建时那一下白闪。 */
    private void mountPage(View next) {
        if (content.getChildCount() == 0) {
            content.addView(next, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }
        final List<View> olds = new ArrayList<View>();
        for (int i = 0; i < content.getChildCount(); i++) {
            olds.add(content.getChildAt(i));
        }
        content.addView(next, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        next.bringToFront();
        next.setAlpha(0f);
        for (View v : olds) v.animate().alpha(0f).setDuration(120).start();
        next.animate().alpha(1f).setDuration(150)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        for (View v : olds) content.removeView(v);
                        next.setAlpha(1f);
                    }
                }).start();
    }

    private void renderOnboarding() {
        LinearLayout col = pageColumn();

        LinearLayout top = horizontal();
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (obStep > 0 && obStep < 4) {
            LinearLayout back = new LinearLayout(this);
            back.setGravity(Gravity.CENTER);
            back.setBackground(round(SOFT, 999, 0));
            back.setContentDescription("上一步");
            back.addView(new ChevronView(this), new LinearLayout.LayoutParams(dp(18), dp(18)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showOnboarding(obStep - 1); }
            });
            top.addView(back, new LinearLayout.LayoutParams(dp(36), dp(36)));
        }
        TextView stepText = tv(obStep >= 1 && obStep <= 3 ? "第 " + obStep + " / 3 步" : "", 11, MUTED, false);
        LinearLayout.LayoutParams stepLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stepLp.leftMargin = dp(10);
        top.addView(stepText, stepLp);
        if (obStep >= 1 && obStep <= 3) {
            TextView skip = tv("跳过", 12, 0xFF6E7A73, false);
            skip.setPadding(dp(10), dp(6), dp(2), dp(6));
            skip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    getSharedPreferences("mealloop", MODE_PRIVATE).edit()
                            .putBoolean("onboarded", true).apply();
                    selectTab(TAB_TODAY);
                }
            });
            top.addView(skip);
        }
        col.addView(top);
        addSpace(col, 18);

        if (obStep == 0) {
            TextView h = tv("先认识一下你", 30, INK, true);
            h.setIncludeFontPadding(false);
            col.addView(h);
            addSpace(col, 10);
            col.addView(tv("三步，30 秒。之后拍一张收据或食物照片，自动识别成一餐。", 13.5f, MUTED, false));
            addSpace(col, 22);
            col.addView(insightBlock("基本情况", "年龄、身高、体重、活动量，用来算你每天该吃多少。"));
            addSpace(col, 8);
            col.addView(insightBlock("吃饭习惯", "常在哪吃、几餐，决定报告里怎么给你建议。"));
            addSpace(col, 8);
            col.addView(insightBlock("目标", "先给一版推荐，你可以手动改，之后随时能调。"));
            addSpace(col, 26);
            TextView start = btn("开始", true);
            start.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showOnboarding(1); }
            });
            setPagePlain(col, start);
            return;
        }

        if (obStep == 1) {
            col.addView(tv("基本情况", 26, INK, true));
            addSpace(col, 6);
            col.addView(tv("只用来算目标，不会上传。", 12, MUTED, false));
            addSpace(col, 18);

            LinearLayout c1 = card();
            c1.addView(labelHint("性别", "影响基础代谢"));
            addSpace(c1, 4);
            final int[] sexSel = {obSex.equals("female") ? 1 : 0};
            c1.addView(choiceGroup(new String[]{"男", "女"}, sexSel[0], sexSel,
                    new Runnable() {
                        @Override public void run() { obSex = sexSel[0] == 1 ? "female" : "male"; }
                    }));
            addSpace(c1, 10);

            c1.addView(labelHint("年龄", "14–80 岁"));
            addSpace(c1, 4);
            final EditText ageIn = numEdit(String.valueOf(obAge));
            c1.addView(ageIn);
            addSpace(c1, 10);

            LinearLayout hw = horizontal();
            LinearLayout hBox = vert();
            hBox.setPadding(0, 0, dp(8), 0);
            hBox.addView(tv("身高 cm", 11, MUTED, false));
            final EditText hIn = numEdit(String.valueOf((int) obHeight));
            hBox.addView(hIn);
            LinearLayout wBox = vert();
            wBox.setPadding(dp(8), 0, 0, 0);
            wBox.addView(tv("体重 kg", 11, MUTED, false));
            final EditText wIn = numEdit(String.valueOf((int) obWeight));
            wBox.addView(wIn);
            hw.addView(hBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hw.addView(wBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            c1.addView(hw);
            addSpace(c1, 10);

            c1.addView(labelHint("平时活动量", "按一天大部分时间算"));
            addSpace(c1, 4);
            String[] acts = {"久坐", "轻度", "中度", "高强度"};
            String[] actKeys = {"sedentary", "light", "moderate", "high"};
            final int[] actSel = {indexOf(actKeys, obActivity)};
            c1.addView(choiceGroup(acts, actSel[0], actSel, new Runnable() {
                @Override public void run() { obActivity = actKeys[actSel[0]]; }
            }));
            col.addView(c1);

            TextView next = btn("下一步", true);
            next.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    int age = parseIntSafe(ageIn.getText().toString(), obAge);
                    double h = parseIntSafe(hIn.getText().toString(), (int) obHeight);
                    double w = parseIntSafe(wIn.getText().toString(), (int) obWeight);
                    if (age < 14 || age > 80) { toast("年龄填 14–80 之间。"); return; }
                    if (h < 120 || h > 220) { toast("身高填 120–220cm。"); return; }
                    if (w < 35 || w > 180) { toast("体重填 35–180kg。"); return; }
                    obAge = age;
                    obHeight = h;
                    obWeight = w;
                    showOnboarding(2);
                }
            });
            setPagePlain(col, next);
            return;
        }

        if (obStep == 2) {
            col.addView(tv("平时怎么吃", 26, INK, true));
            addSpace(col, 6);
            col.addView(tv("决定报告里给什么建议，可以多选。", 12, MUTED, false));
            addSpace(col, 18);

            LinearLayout c1 = card();
            c1.addView(labelHint("常在哪吃", "可多选"));
            addSpace(c1, 6);
            c1.addView(obSourceGroup());
            addSpace(c1, 12);
            c1.addView(labelHint("吃饭节奏", "影响节律评分"));
            addSpace(c1, 4);
            String[] rhythms = {"三餐规律", "少食多餐", "不固定"};
            String[] rhythmKeys = {"regular", "small_meals", "flexible"};
            final int[] rSel = {indexOf(rhythmKeys, obRhythm)};
            c1.addView(choiceGroup(rhythms, rSel[0], rSel, new Runnable() {
                @Override public void run() { obRhythm = rhythmKeys[rSel[0]]; }
            }));
            col.addView(c1);

            TextView next = btn("下一步", true);
            next.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (obSources.isEmpty()) { toast("至少选一个吃饭的地方。"); return; }
                    showOnboarding(3);
                }
            });
            setPagePlain(col, next);
            return;
        }

        if (obStep == 3) {
            col.addView(tv("定个目标", 26, INK, true));
            addSpace(col, 6);
            col.addView(tv("先按你的情况给一版推荐，不合适可以改。", 12, MUTED, false));
            addSpace(col, 18);

            LinearLayout c1 = card();
            c1.addView(labelHint("你的目标", "会整套重算"));
            addSpace(c1, 4);
            String[] goals = {"无特殊", "控脂", "控糖", "增肌减脂"};
            String[] goalKeys = {"none", "low_fat", "low_sugar", "muscle"};
            final int[] gSel = {indexOf(goalKeys, obGoal)};
            c1.addView(choiceGroup(goals, gSel[0], gSel, new Runnable() {
                @Override public void run() {
                    obGoal = goalKeys[gSel[0]];
                    obKcal = 0;
                    obManual = false;
                    showOnboarding(3);
                }
            }));
            col.addView(c1);

            LinearLayout c2 = card();
            LinearLayout tHead = horizontal();
            tHead.setGravity(Gravity.CENTER_VERTICAL);
            tHead.addView(tv("推荐目标", 16, INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView manualBtn = tv(obManual ? "恢复推荐" : "手动调整", 11.5f, INDIGO, false);
            manualBtn.setPadding(dp(8), dp(8), dp(2), dp(8));
            manualBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (obManual) {
                        obKcal = 0;
                        obManual = false;
                        showOnboarding(3);
                    } else {
                        obManual = true;
                        renderOnboarding();
                    }
                }
            });
            tHead.addView(manualBtn);
            c2.addView(tHead);
            addSpace(c2, 2);
            c2.addView(tv(obAge + " 岁，" + (int) obHeight + "cm，" + (int) obWeight
                    + "kg，" + activityLabel(obActivity), 11, MUTED, false));
            addSpace(c2, 10);
            if (!obManual) {
                LinearLayout r1 = horizontal();
                r1.addView(obTargetCell(String.valueOf((int) obKcal), "热量"),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                r1.addView(obTargetCell(fmt(obProtein) + "g", "蛋白"),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                r1.addView(obTargetCell(fmt(obCarbs) + "g", "碳水"),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                r1.addView(obTargetCell(fmt(obFats) + "g", "脂肪"),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                c2.addView(r1);
            } else {
                obManualFields = new EditText[4];
                obManualFields[0] = addNumField(c2, "热量 kcal", obKcal, true);
                obManualFields[1] = addNumField(c2, "蛋白质 g", obProtein, false);
                obManualFields[2] = addNumField(c2, "碳水 g", obCarbs, false);
                obManualFields[3] = addNumField(c2, "脂肪 g", obFats, false);
            }
            col.addView(c2);

            TextView done = btn("就用这个", true);
            done.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { saveOnboarding(); }
            });
            setPagePlain(col, done);
            return;
        }

        // 第 4 步：完成
        TextView h = tv("好了", 30, INK, true);
        h.setIncludeFontPadding(false);
        col.addView(h);
        addSpace(col, 10);
        col.addView(tv("从今天开始，每顿吃完就会有报告；拿不准的时候只问你一次。", 13.5f, MUTED, false));
        addSpace(col, 22);
        col.addView(insightBlock("你的目标",
                (int) obKcal + " kcal，蛋白 " + fmt(obProtein) + "g，碳水 "
                        + fmt(obCarbs) + "g，脂肪 " + fmt(obFats) + "g"));
        addSpace(col, 8);
        col.addView(tv("目标随时能在设置里改，改完今天的报告也跟着变。", 12, MUTED, false));
        addSpace(col, 26);
        TextView go = btn("进入今日", true);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                getSharedPreferences("mealloop", MODE_PRIVATE).edit()
                        .putBoolean("onboarded", true).apply();
                selectTab(TAB_TODAY);
            }
        });
        setPagePlain(col, go);
    }

    private void saveOnboarding() {
        if (obManual && obManualFields[0] != null) {
            obKcal = parseDoubleSafe(obManualFields[0].getText().toString(), obKcal);
            obProtein = parseDoubleSafe(obManualFields[1].getText().toString(), obProtein);
            obCarbs = parseDoubleSafe(obManualFields[2].getText().toString(), obCarbs);
            obFats = parseDoubleSafe(obManualFields[3].getText().toString(), obFats);
            if (obKcal < 800 || obKcal > 5000) { toast("热量填 800–5000 之间。"); return; }
        }
        JSONObject body = obj("sex", obSex);
        put(body, "age", obAge);
        put(body, "height", (int) obHeight);
        put(body, "weight", (int) obWeight);
        put(body, "activity", obActivity);
        put(body, "goal", obGoal);
        put(body, "meal_rhythm", obRhythm);
        put(body, "calories", (int) obKcal);
        put(body, "protein", obProtein);
        put(body, "carbs", obCarbs);
        put(body, "fats", obFats);
        JSONArray arr = new JSONArray();
        for (String s : obSources) arr.put(s);
        put(body, "food_sources", arr);
        put(body, "dining_scene", obSources.isEmpty() ? "" : obSources.get(0));
        Api.post("/api/onboarding", body, new Api.Cb() {
            @Override public void ok(JSONObject b) { showOnboarding(4); }
            @Override public void fail(String m) { toast(m); }
        });
    }

    private EditText numEdit(String value) {
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setSingleLine(true);
        et.setText(value);
        et.setTextColor(INK);
        et.setTextSize(16);
        return et;
    }

    private int parseIntSafe(String raw, int fallback) {
        try {
            return (int) Double.parseDouble(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private double parseDoubleSafe(String raw, double fallback) {
        try {
            return Double.parseDouble(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private String activityLabel(String key) {
        if ("sedentary".equals(key)) return "久坐";
        if ("moderate".equals(key)) return "中度活动";
        if ("high".equals(key)) return "高强度活动";
        return "轻度活动";
    }

    private EditText addNumField(LinearLayout parent, String label, double value, boolean integer) {
        LinearLayout box = horizontal();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0, dp(2), 0, dp(2));
        box.addView(tv(label, 12, MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        EditText et = numEdit(integer ? String.valueOf((int) value) : fmt(value));
        et.setTextSize(15);
        et.setGravity(Gravity.RIGHT);
        et.setMinHeight(dp(34));
        et.setPadding(0, dp(2), 0, dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(110), ViewGroup.LayoutParams.WRAP_CONTENT);
        box.addView(et, lp);
        parent.addView(box);
        return et;
    }

    private View obTargetCell(String num, String label) {
        LinearLayout cell = vert();
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(round(SOFT, 12, 0));
        cell.setPadding(dp(2), dp(8), dp(2), dp(8));
        TextView n = tv(num, 18, INK, true);
        n.setSingleLine(true);
        n.setGravity(Gravity.CENTER);
        cell.addView(n);
        TextView l = tv(label, 10, MUTED, false);
        l.setGravity(Gravity.CENTER);
        cell.addView(l);
        return tileGap(cell);
    }

    private View obSourceGroup() {
        LinearLayout row = horizontal();
        String[] options = {"自己做", "食堂", "外卖", "饭店"};
        final TextView[] chips = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final String name = options[i];
            final TextView chip = tv(name, 12, MUTED, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(9), dp(4), dp(9));
            styleChoice(chip, obSources.contains(name));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (obSources.contains(name)) obSources.remove(name);
                    else obSources.add(name);
                    styleChoice(chip, obSources.contains(name));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            row.addView(chip, lp);
            chips[i] = chip;
        }
        return row;
    }

    // ---------------------------------------------------------------- 今日

    private void renderToday(JSONObject o) {
        try {
            JSONObject user = o.getJSONObject("user");
            JSONObject summary = o.getJSONObject("summary");
            JSONObject qer = summary.getJSONObject("qer");
            JSONObject totals = summary.getJSONObject("totals");
            JSONObject targets = summary.getJSONObject("targets");
            JSONObject macro = summary.getJSONObject("macro");
            JSONObject nutrients = summary.getJSONObject("nutrients");
            JSONObject rhythm = o.getJSONObject("rhythm");
            JSONObject profile = o.optJSONObject("profile");
            JSONObject gap = o.optJSONObject("gap");
            JSONArray meals = o.getJSONArray("meals");

            LinearLayout col = pageColumn();
            TextView date = tv(o.optString("today_label", ""), 24, INK, true);
            date.setIncludeFontPadding(false);
            col.addView(date);
            addSpace(col, 6);
            LinearLayout headRow = horizontal();
            headRow.setGravity(Gravity.CENTER_VERTICAL);
            headRow.addView(tv("今天 " + rhythm.optInt("count") + " 餐，"
                    + totals.optInt("calories") + " kcal", 12, MUTED, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView historyBtn = tv("看历史", 11, INDIGO, false);
            historyBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
            historyBtn.setMinimumHeight(dp(40));
            historyBtn.setGravity(Gravity.CENTER);
            historyBtn.setBackground(round(SOFT, 999, 0));
            historyBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_METRICS); }
            });
            LinearLayout.LayoutParams hbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hbLp.rightMargin = dp(6);
            headRow.addView(historyBtn, hbLp);
            TextView orderBtn = tv("调整顺序", 11, MUTED, false);
            orderBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
            orderBtn.setMinimumHeight(dp(40));
            orderBtn.setGravity(Gravity.CENTER);
            orderBtn.setBackground(round(SOFT, 999, 0));
            orderBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openOrder(); }
            });
            headRow.addView(orderBtn);
            col.addView(headRow);
            addSpace(col, 16);

            // 卡一：今日摄入。只回答「吃了多少、离目标差多少」。
            LinearLayout status = card();
            LinearLayout stHead = horizontal();
            stHead.setGravity(Gravity.CENTER_VERTICAL);
            stHead.addView(tv("今日摄入", T_CARD, INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView trendLink = tv("看趋势", T_SUB, INDIGO, false);
            trendLink.setPadding(dp(8), dp(4), 0, dp(4));
            trendLink.setMinimumHeight(dp(44));
            trendLink.setGravity(Gravity.CENTER);
            trendLink.setClickable(true);
            trendLink.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_METRICS); }
            });
            stHead.addView(trendLink);
            status.addView(stHead);
            addSpace(status, 10);
            LinearLayout targetRow = horizontal();
            targetRow.setGravity(Gravity.CENTER_VERTICAL);
            targetRow.setClickable(true);
            targetRow.setMinimumHeight(dp(30));
            targetRow.setContentDescription("查看今天的目标怎么算出来的");
            targetRow.addView(tv("今日摄入 / 目标", T_MICRO, MUTED, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            targetRow.addView(tv("怎么定的 ›", T_MICRO, 0xFF6E7A73, false));
            targetRow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openGoals(); }
            });
            status.addView(targetRow);
            addSpace(status, 6);

            LinearLayout nrow = horizontal();
            nrow.setGravity(Gravity.CENTER_VERTICAL);
            RingView rings = new RingView(this);
            rings.setData(
                    new float[]{(float) nutrients.optDouble("protein"), (float) nutrients.optDouble("carbs"), (float) nutrients.optDouble("fats")},
                    new int[]{BRAND, SAGE, INDIGO},
                    new float[]{dp(9), dp(9), dp(9)});
            LinearLayout.LayoutParams ringLp = new LinearLayout.LayoutParams(dp(96), dp(96));
            ringLp.rightMargin = dp(12);
            rings.setContentDescription("今日摄入：蛋白 " + nutrients.optInt("protein")
                    + "%，碳水 " + nutrients.optInt("carbs") + "%，脂肪 " + nutrients.optInt("fats") + "%");
            nrow.addView(rings, ringLp);

            LinearLayout legend = vert();
            legend.addView(legendRow("蛋白质", totals.optDouble("protein"), targets.optDouble("protein", 1), nutrients.optInt("protein"), BRAND));
            legend.addView(legendRow("碳水", totals.optDouble("carbs"), targets.optDouble("carbs", 1), nutrients.optInt("carbs"), SAGE));
            legend.addView(legendRow("脂肪", totals.optDouble("fats"), targets.optDouble("fats", 1), nutrients.optInt("fats"), INDIGO));
            nrow.addView(legend, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            status.addView(nrow);

            if (nutrients.optDouble("carbs") > 100) {
                addSpace(status, 6);
                status.addView(tv("碳水超出 " + fmt(totals.optDouble("carbs") - targets.optDouble("carbs")) + "g。", T_SUB, WARN, false));
            }

            if (profile != null && "muscle".equals(profile.optString("constraint"))) {
                addSpace(status, 10);
                status.addView(divider());
                addSpace(status, 8);
                LinearLayout train = horizontal();
                train.setGravity(Gravity.CENTER_VERTICAL);
                train.setPadding(0, dp(4), 0, dp(4));
                train.setClickable(true);
                LinearLayout tText = vert();
                tText.addView(tv("今天是训练日", 14, INK, false));
                tText.addView(tv("蛋白和碳水目标上调。", T_SUB, MUTED, false));
                train.addView(tText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                final Switch sw = new Switch(this);
                sw.setChecked(profile.optBoolean("is_training_day"));
                final android.widget.CompoundButton.OnCheckedChangeListener trainL =
                        new android.widget.CompoundButton.OnCheckedChangeListener() {
                            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                                JSONObject b = obj("training_day", isChecked);
                                Api.post("/api/training-day", b, new Api.Cb() {
                                    @Override public void ok(JSONObject body) { toast("目标已更新。"); loadToday(); }
                                    @Override public void fail(String message) { toast(message); }
                                });
                            }
                        };
                sw.setOnCheckedChangeListener(trainL);
                train.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { sw.toggle(); }
                });
                train.addView(sw);
                status.addView(train);
            }

            // 卡二：今日分析。分数和复盘放一起，回答「这顿吃得怎么样」。
            LinearLayout analysis = card();
            final LinearLayout insightPanel = vert();
            insightPanel.setVisibility(insightExpanded ? View.VISIBLE : View.GONE);
            final TextView insightToggle = tv(insightExpanded ? "收起" : "展开", T_SUB, INDIGO, false);
            insightToggle.setPadding(dp(8), dp(6), 0, dp(6));
            insightToggle.setGravity(Gravity.CENTER);
            LinearLayout insightHead = horizontal();
            insightHead.setGravity(Gravity.CENTER_VERTICAL);
            insightHead.setClickable(true);
            insightHead.setMinimumHeight(dp(44));
            insightHead.addView(tv("今日分析", T_CARD, INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            insightHead.addView(insightToggle);
            final boolean[] insightLoaded = {false};
            insightHead.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    insightExpanded = !insightExpanded;
                    insightPanel.setVisibility(insightExpanded ? View.VISIBLE : View.GONE);
                    insightToggle.setText(insightExpanded ? "收起" : "展开");
                    if (insightExpanded) loadInsight(insightPanel, insightLoaded);
                }
            });
            analysis.addView(insightHead);
            addSpace(analysis, 10);
            LinearLayout qerHead = horizontal();
            qerHead.setGravity(Gravity.CENTER_VERTICAL);
            qerHead.addView(tv("餐次评分 QER（满分 100）", T_MICRO, MUTED, false));
            qerHead.addView(qerHelpIcon());
            analysis.addView(qerHead);
            addSpace(analysis, 6);
            LinearLayout qline = horizontal();
            qline.addView(qerStat("质量", qer.optInt("q"), BRAND),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            qline.addView(qerStat("能量", qer.optInt("e"), SAGE),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            qline.addView(qerStat("节律", qer.optInt("r"), INDIGO),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            analysis.addView(qline);
            if (insightExpanded) {
                addSpace(analysis, 12);
                analysis.addView(divider());
                addSpace(analysis, 8);
            }
            analysis.addView(insightPanel);
            if (insightExpanded) loadInsight(insightPanel, insightLoaded);

            LinearLayout statusModule = status;
            LinearLayout analysisModule = analysis;

            // 下一餐
            int remainCal = targets.optInt("calories") - totals.optInt("calories");
            double remainP = targets.optDouble("protein") - totals.optDouble("protein");
            boolean enough = remainCal <= 0 || (remainCal < 120 && remainP <= 5);
            LinearLayout next = card();
            next.setBackground(round(ACCENT_BG, 20, 0));
            next.addView(titleRow("下一餐", enough ? "今天够了" : "还要吃"));
            addSpace(next, 6);
            if (enough) {
                next.addView(tv("不建议再吃了，今天到此为止。", 16, INK, false));
                addSpace(next, 6);
                next.addView(tv("今天已经吃了 " + totals.optInt("calories") + " kcal，蛋白质 "
                        + fmt(totals.optDouble("protein")) + "g，够了。", 12, MUTED, false));
            } else {
                if ("model".equals(summary.optString("next_move_source"))) {
                    next.addView(tv("按你最近的吃法给的", 10.5f, MUTED, false));
                    addSpace(next, 4);
                } else if ("error".equals(summary.optString("next_move_source"))) {
                    // 云端形态：模型不可用时后端不给规则兜底，只报「暂时不可用」
                    next.addView(tv("智能体暂时不可用" + tipOf(summary.optString("next_move_error")), 10.5f, MUTED, false));
                    addSpace(next, 4);
                }
                next.addView(tv(summary.optString("next_move", ""), 16, INK, false));
                addSpace(next, 6);
                next.addView(tv("还要约 " + Math.max(0, remainCal) + " kcal、蛋白 "
                        + fmt(Math.max(0, remainP)) + "g。今天已经吃了 "
                        + totals.optInt("calories") + " kcal。", 12, MUTED, false));
            }
            View nextModule = next;

            // 餐次
            LinearLayout mealsModule = vert();
            mealsModule.addView(titleRow("今天吃了什么", meals.length() + " 餐"));
            addSpace(mealsModule, 8);
            if (meals.length() == 0) {
                mealsModule.addView(tv("今天还没记。拍一张收据或食物照片，自动识别成一餐。", 13, MUTED, false));
                addSpace(mealsModule, 8);
            }
            boolean gapPlaced = gap == null;
            String gapTime = gap == null ? "" : gap.optString("mid", "");
            for (int i = 0; i < meals.length(); i++) {
                JSONObject m = meals.getJSONObject(i);
                if (!gapPlaced && gapTime.compareTo(m.optString("time", "")) < 0) {
                    mealsModule.addView(gapCard(gap));
                    gapPlaced = true;
                }
                mealsModule.addView(mealRow(m));
            }
            if (!gapPlaced) mealsModule.addView(gapCard(gap));

            TextView addMeal = btn("添加一餐", true);
            addMeal.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openNewMeal(); }
            });
            LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            addLp.topMargin = dp(6);
            mealsModule.addView(addMeal, addLp);

            TextView manual = flatAction("识别不准？手动补记", INDIGO);
            manual.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openManualMeal(); }
            });
            mealsModule.addView(manual);

            addSpace(mealsModule, 10);
            TextView fine = tv("想看哪一餐，点进去就是明细。", 12, MUTED, false);
            fine.setGravity(Gravity.CENTER);
            mealsModule.addView(fine);

            // 模块顺序可调：把常看的放前面，选择存在本机。
            List<String> order = moduleOrder();
            for (int i = 0; i < order.size(); i++) {
                String key = order.get(i);
                View module;
                if ("analysis".equals(key)) module = analysisModule;
                else if ("next".equals(key)) module = nextModule;
                else if ("meals".equals(key)) module = mealsModule;
                else module = statusModule;
                if (i == 0) addSpace(col, 2);
                // 间距由外层统一给，避免某个模块自己没带 bottomMargin 就贴在一起。
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(14);
                col.addView(module, lp);
            }

            setPage(col);
        } catch (Exception e) {
            showError("数据格式不对：" + e.getMessage());
        }
    }

    private static final String[] MODULE_KEYS = {"status", "analysis", "next", "meals"};
    private static final String[] MODULE_LABELS = {"今日摄入", "今日分析", "下一餐", "今天吃了什么"};
    private static final String DEFAULT_MODULE_ORDER = "status,analysis,next,meals";

    private List<String> moduleOrder() {
        String raw = getSharedPreferences("mealloop", MODE_PRIVATE)
                .getString("module_order", DEFAULT_MODULE_ORDER);
        List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String key : raw.split(",")) {
                // 旧版本把 QER 和营养目标拆成两块，升级后合并成「今日状态」。
                if ("qer".equals(key) || "nutrition".equals(key)) key = "status";
                if (isModuleKey(key) && !out.contains(key)) out.add(key);
            }
        }
        for (String key : MODULE_KEYS) {
            if (!out.contains(key)) out.add(key);
        }
        // 「今日分析」是后来从今日摄入里拆出来的，老的选择里没它，补在摄入后面。
        if (raw == null || !raw.contains("analysis")) {
            int at = out.indexOf("status");
            out.remove("analysis");
            out.add(at < 0 ? 0 : at + 1, "analysis");
        }
        return out;
    }

    private boolean isModuleKey(String key) {
        for (String k : MODULE_KEYS) if (k.equals(key)) return true;
        return false;
    }

    private String moduleLabel(String key) {
        for (int i = 0; i < MODULE_KEYS.length; i++) {
            if (MODULE_KEYS[i].equals(key)) return MODULE_LABELS[i];
        }
        return key;
    }

    private void saveModuleOrder(List<String> order) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(order.get(i));
        }
        getSharedPreferences("mealloop", MODE_PRIVATE).edit()
                .putString("module_order", sb.toString()).apply();
    }

    private void openOrder() {
        pendingScrollY = 0;
        screen = SCREEN_ORDER;
        if (navBar != null) navBar.setVisibility(View.GONE);
        renderOrder();
    }

    private String moduleDesc(String key) {
        if ("status".equals(key)) return "吃了多少、离目标差多少";
        if ("analysis".equals(key)) return "这顿吃得怎么样的 QER 评分";
        if ("next".equals(key)) return "按今天吃的给下一餐建议";
        return "今天吃了什么、哪餐待确认";
    }

    private void renderOrder() {
        LinearLayout col = pageColumn();
        LinearLayout topRow = horizontal();
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(SOFT, 999, 0));
        back.setContentDescription("返回今日");
        back.addView(new ChevronView(this), new LinearLayout.LayoutParams(dp(20), dp(20)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTab(TAB_TODAY); }
        });
        topRow.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView title = tv("调整今日顺序", 22, INK, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(10);
        topRow.addView(title, titleLp);
        // 恢复默认放在标题行：放页面底部的话，这页会被顶出屏幕，
        // 而拖卡片的手势又占用了竖向滚动，滚不下去。
        TextView reset = tv("恢复默认", 12.5f, MUTED, false);
        reset.setPadding(dp(6), dp(8), dp(2), dp(8));
        reset.setClickable(true);
        reset.setFocusable(true);
        pressable(reset);
        topRow.addView(reset, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(topRow);
        addSpace(col, 6);
        col.addView(tv("把常看的放前面。直接上下拖动卡片，松手就记。", 12.5f, MUTED, false));
        addSpace(col, 16);

        LinearLayout card = card();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        final List<String> order = moduleOrder();
        final ReorderList rows = new ReorderList(this);
        rows.setBinder(new ReorderList.RowBinder() {
            @Override public View createRow(String key, int index) {
                return orderRowLook(key, index);
            }

            @Override public void renumber(View row, int index) {
                Object tag = row.getTag();
                if (tag instanceof TextView) ((TextView) tag).setText(String.valueOf(index + 1));
            }
        });
        rows.setOnChanged(new ReorderList.OnChanged() {
            @Override public void onChanged(List<String> keys) {
                order.clear();
                order.addAll(keys);
                saveModuleOrder(order);
            }
        });
        rows.setKeys(order);
        card.addView(rows, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(card);

        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                order.clear();
                for (String key : MODULE_KEYS) order.add(key);
                saveModuleOrder(order);
                rows.setKeys(order);
                toast("已恢复默认。");
            }
        });

        setPagePlain(col, null);
    }

    private View orderRowLook(String key, int position) {
        LinearLayout r = horizontal();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(14), dp(12), dp(14));
        r.setBackground(round(CARD, 16, BORDER));

        TextView num = tv(String.valueOf(position + 1), 12, BRAND, false);
        num.setGravity(Gravity.CENTER);
        // tv() 给每行加了 2dp 行距，加上默认的字形上下留白，数字会掉到角标下半格里。
        num.setIncludeFontPadding(false);
        num.setLineSpacing(0f, 1f);
        num.setTypeface(null, Typeface.BOLD);
        num.setBackground(round(ACCENT_BG, 8, 0));
        r.addView(num, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout text = vert();
        text.setPadding(dp(10), 0, 0, 0);
        TextView name = tv(moduleLabel(key), 15, INK, false);
        name.setTypeface(null, Typeface.BOLD);
        text.addView(name);
        text.addView(tv(moduleDesc(key), 11, MUTED, false));
        r.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(new DragHandle(MainActivity.this),
                new LinearLayout.LayoutParams(dp(26), dp(32)));

        // 序号后面要改，先把角标挂在 tag 上给 ReorderList 用；间距由容器算，这里不留 margin。
        r.setTag(num);
        return r;
    }

    private class DragHandle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        DragHandle(Context c) {
            super(c);
            p.setColor(0xFF7A8680);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 2; col++) {
                    float cx = w / 2f + (col == 0 ? -dp(4) : dp(4));
                    float cy = h / 2f + (row - 1) * dp(7);
                    canvas.drawCircle(cx, cy, dp(2), p);
                }
            }
        }
    }

    private void loadInsight(final LinearLayout panel, final boolean[] loaded) {
        if (loaded[0]) return;
        loaded[0] = true;
        panel.removeAllViews();
        panel.addView(tv("正在分析今天的餐次…", 12, MUTED, false));
        Api.get("/api/insight", new Api.Cb() {
            @Override public void ok(JSONObject body) {
                panel.removeAllViews();
                if ("error".equals(body.optString("source"))) {
                    // 云端形态：模型不可用时后端不给规则兜底，直接说不可用
                    panel.addView(tv("智能体暂时不可用" + tipOf(body.optString("error")), 13, MUTED, false));
                    return;
                }
                panel.addView(insightBlock("饮食结构", body.optString("structure")));
                addSpace(panel, 6);
                panel.addView(insightBlock("时间与频率", body.optString("timing")));
                addSpace(panel, 4);
                panel.addView(tv("model".equals(body.optString("source"))
                        ? "按你今天的记录生成" : "按简单规则生成", 10, MUTED, false));
            }
            @Override public void fail(String message) {
                loaded[0] = false;
                panel.removeAllViews();
                panel.addView(tv("分析没出来，再点一次试试。", 12, MUTED, false));
            }
        });
    }

    private void loadTrendInsight(final LinearLayout panel, final boolean[] loaded) {
        if (loaded[0]) return;
        loaded[0] = true;
        panel.removeAllViews();
        addSpace(panel, 8);
        panel.addView(tv("正在看最近几天的走势…", 12, MUTED, false));
        Api.get("/api/trend-insight?days=" + metricsDays, new Api.Cb() {
            @Override public void ok(JSONObject body) {
                panel.removeAllViews();
                if ("error".equals(body.optString("source"))) {
                    // 云端形态：模型不可用时后端不给规则兜底，直接说不可用
                    panel.addView(tv("智能体暂时不可用" + tipOf(body.optString("error")), 13, MUTED, false));
                    return;
                }
                addSpace(panel, 8);
                panel.addView(insightBlock("整体走势", body.optString("summary")));
                String weakest = body.optString("weakest");
                if (weakest.length() > 0) {
                    addSpace(panel, 8);
                    LinearLayout row = horizontal();
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.addView(tv("最弱一环", T_SUB, MUTED, false));
                    TextView chip = tv(weakest, T_SUB, INK, false);
                    chip.setBackground(round(SOFT, 10, BORDER));
                    chip.setPadding(dp(12), dp(4), dp(12), dp(4));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.leftMargin = dp(8);
                    row.addView(chip, lp);
                    panel.addView(row);
                }
                addSpace(panel, 6);
                panel.addView(tv("model".equals(body.optString("source"))
                        ? "按这几天的记录生成" : "按简单规则生成", T_MICRO, MUTED, false));
            }
            @Override public void fail(String message) {
                loaded[0] = false;
                panel.removeAllViews();
                addSpace(panel, 8);
                panel.addView(tv("分析没出来，再点一次试试。", 12, MUTED, false));
            }
        });
    }

    private View miniQer(String label, int value, int color) {
        LinearLayout item = horizontal();
        item.setGravity(Gravity.CENTER_VERTICAL);
        RingView ring = new RingView(this);
        ring.setData(new float[]{value}, new int[]{color}, new float[]{dp(3)});
        item.addView(ring, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView num = tv(String.valueOf(value), 14, INK, true);
        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        numLp.leftMargin = dp(5);
        item.addView(num, numLp);
        LinearLayout.LayoutParams labLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labLp.leftMargin = dp(3);
        item.addView(tv(label, 9.5f, MUTED, false), labLp);
        return item;
    }

    /** 大数字 + 小标签：分数要能一眼扫到，不要藏在句子里。 */
    private View qerStat(String label, int value, int color) {
        LinearLayout box = vert();
        LinearLayout top = horizontal();
        top.setGravity(Gravity.BOTTOM);
        TextView num = tv(String.valueOf(value), T_NUM, INK, true);
        num.setIncludeFontPadding(false);
        top.addView(num);
        TextView unit = tv("分", T_MICRO, MUTED, false);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.leftMargin = dp(2);
        uLp.bottomMargin = dp(3);
        top.addView(unit, uLp);
        box.addView(top);
        LinearLayout lab = horizontal();
        lab.setGravity(Gravity.CENTER_VERTICAL);
        lab.addView(dot(color, 7), new LinearLayout.LayoutParams(dp(7), dp(7)));
        TextView l = tv(label, T_SUB, MUTED, false);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.leftMargin = dp(5);
        lab.addView(l, lLp);
        box.addView(lab);
        return box;
    }

    private View qerMini(String label, int value, int color) {
        LinearLayout box = horizontal();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(dot(color, 7), new LinearLayout.LayoutParams(dp(7), dp(7)));
        TextView l = tv(label, 11, MUTED, false);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.leftMargin = dp(5);
        box.addView(l, lLp);
        TextView v = tv(String.valueOf(value), 14, INK, true);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.leftMargin = dp(4);
        box.addView(v, vLp);
        TextView unit = tv("分", 9, MUTED, false);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.leftMargin = dp(2);
        box.addView(unit, uLp);
        return box;
    }

    private View qerBar(String label, int value, int color) {
        LinearLayout box = vert();
        LinearLayout top = horizontal();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv(label, 11, MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView num = tv(String.valueOf(value), 13, INK, true);
        top.addView(num);
        box.addView(top);

        LinearLayout bar = horizontal();
        bar.setBackground(round(0xFFE3E9E5, 999, 0));
        View fill = new View(this);
        fill.setBackground(round(color, 999, 0));
        bar.addView(fill, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(6, value)));
        bar.addView(new View(this), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, 100 - value)));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
        barLp.topMargin = dp(3);
        box.addView(bar, barLp);
        return box;
    }

    private View legendRow(String name, double now, double goal, int pct, int color) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        View dot = dot(color, 7);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        row.addView(dot, dotLp);
        row.addView(tv(name, 11.5f, MUTED, false));

        TextView val = tv(fmt(now) + " / " + fmt(goal) + "g", 12, INK, false);
        val.setIncludeFontPadding(false);
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        valLp.leftMargin = dp(8);
        row.addView(val, valLp);

        TextView p = tv(pct + "%", 12.5f, pct > 100 ? WARN : INK, false);
        p.setTypeface(null, Typeface.BOLD);
        row.addView(p);
        return row;
    }

    private void addMacroSeg(LinearLayout bar, int pct, int color, boolean withGap) {
        View seg = new View(this);
        seg.setBackground(round(color, 9, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(pct, 1));
        if (withGap) lp.rightMargin = dp(3);
        bar.addView(seg, lp);
    }

    private View plainLegend(String name, int color) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        View dot = dot(color, 9);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.rightMargin = dp(5);
        row.addView(dot, dotLp);
        row.addView(tv(name, 12, MUTED, false));
        return row;
    }

    private View macroLegend(String name, int pct, int color) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        View dot = dot(color, 9);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.rightMargin = dp(5);
        row.addView(dot, dotLp);
        row.addView(tv(name + " ", 12, MUTED, false));
        TextView p = tv(pct + "%", 12, INK, false);
        p.setTypeface(null, Typeface.BOLD);
        row.addView(p);
        return row;
    }

    private View mealRow(JSONObject m) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(CARD, 16, BORDER));
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setClickable(true);

        row.addView(tv(m.optString("time", ""), 12, MUTED, false),
                new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout main = vert();
        TextView title = tv(m.optString("title", ""), 15, INK, false);
        title.setTypeface(null, Typeface.BOLD);
        main.addView(title);
        String meta = m.optString("meal_type", "") + "  " + m.optString("source", "未标注来源");
        LinearLayout metaRow = horizontal();
        metaRow.addView(tv(meta, 12, MUTED, false));
        if (m.optDouble("confidence") < 0.75) {
            TextView pend = tv("待确认", 12, WARN, false);
            pend.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.leftMargin = dp(8);
            metaRow.addView(pend, plp);
        }
        main.addView(metaRow);
        row.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = vert();
        right.setGravity(Gravity.RIGHT);
        right.addView(tv(m.optInt("calories") + " kcal", 12, INK, false));
        right.addView(tv(Math.round(m.optDouble("confidence") * 100) + "%", 10, MUTED, false));
        row.addView(right);
        TextView chev = tv("›", 20, MUTED, false);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chevLp.leftMargin = dp(6);
        row.addView(chev, chevLp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openMeal(m.optInt("id")); }
        });
        pressable(row);
        return row;
    }

    private View gapCard(final JSONObject gap) {
        LinearLayout c = vert();
        c.setBackground(round(CARD, 16, BORDER));
        c.setPadding(dp(12), dp(12), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        c.setLayoutParams(lp);

        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(gap.optString("mid", ""), 12, MUTED, false),
                new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout main = vert();
        TextView title = tv("有一次进食没认出来", 15, INK, false);
        title.setTypeface(null, Typeface.BOLD);
        main.addView(title);
        main.addView(tv("点下面补一类；没吃点「没有」。", 12, MUTED, false));
        head.addView(main, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tv("待补", 12, BRAND, false));
        c.addView(head);
        addSpace(c, 6);

        LinearLayout r1 = horizontal();
        r1.addView(gapText("饮料", "drink"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r1.addView(gapText("零食", "snack"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r1.addView(gapText("水果", "fruit"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView other = gapText("都不是", null);
        other.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askGapOther(); }
        });
        r1.addView(other, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r1.addView(gapText("没有", "none"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(r1);
        return c;
    }

    private View gapBtn(String text, final String action) {
        TextView b = smallBtn(text);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { postGap(action, null); }
        });
        return b;
    }

    private TextView gapText(String text, final String action) {
        TextView t = tv(text, 12, BRAND, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(7), dp(4), dp(7));
        t.setMinimumHeight(dp(36));
        if (action != null) {
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { postGap(action, null); }
            });
        } else {
            t.setClickable(true);
        }
        return t;
    }

    private void askGapOther() {
        showSheet("补上这一口", "吃了什么？例如：一根香蕉", "", false, "补上", null,
                new OnInput() {
                    @Override public boolean onOk(String value) {
                        if (value.length() == 0) { toast("先写一下吃了什么。"); return false; }
                        postGap("other", value);
                        return true;
                    }
                });
    }

    private void postGap(String action, String title) {
        JSONObject body = obj("action", action);
        if (title != null) put(body, "title", title);
        Api.post("/api/gap", body, new Api.Cb() {
            @Override public void ok(JSONObject body) {
                toast(body.optString("message", "已补记。"));
                loadToday();
            }
            @Override public void fail(String message) { toast(message); }
        });
    }

    // ---------------------------------------------------------------- 餐次详情

    private void renderMeal(JSONObject o) {
        try {
            JSONObject meal = o.getJSONObject("meal");
            JSONArray items = meal.optJSONArray("items");
            if (items == null) items = new JSONArray();
            JSONObject settings = o.optJSONObject("settings");
            JSONObject bridge = o.optJSONObject("bridge");
            boolean canUndo = o.optBoolean("can_undo");
            boolean showAsk = o.optBoolean("show_ask");
            String askKind = o.optString("ask_kind", "confidence");
            String profileHint = o.optString("profile_hint", "");
            JSONArray candidates = o.optJSONArray("candidates");
            JSONArray fillings = o.optJSONArray("filling_candidates");
            JSONObject agent = o.optJSONObject("agent");

            LinearLayout col = pageColumn();

            LinearLayout topRow = horizontal();
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout back = new LinearLayout(this);
            back.setGravity(Gravity.CENTER);
            back.setBackground(round(SOFT, 999, 0));
            back.setContentDescription("返回今日");
            ChevronView chevron = new ChevronView(this);
            back.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_TODAY); }
            });
            topRow.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView meta = tv(
                    meal.optString("date") + "  " + meal.optString("time")
                            + "，" + meal.optString("meal_type"),
                    13, MUTED, false);
            meta.setPadding(dp(12), 0, 0, 0);
            topRow.addView(meta, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView shareBtn = tv("分享卡片", 12, INDIGO, false);
            shareBtn.setPadding(dp(10), dp(10), dp(2), dp(10));
            shareBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { shareMealCard(meal); }
            });
            topRow.addView(shareBtn);
            col.addView(topRow);
            addSpace(col, 8);

            String status;
            if ("corrected".equals(meal.optString("status"))) status = "已按你的修正显示";
            else if ("confirmed".equals(meal.optString("status"))) status = "已确认";
            else status = "自动识别，识别置信度 " + (int) Math.round(meal.optDouble("confidence") * 100) + "%";

            // 标题和状态并到概览卡里：单独摆在页面背景上会撑出一大块空白。
            LinearLayout info = card();

            TextView mealTitle = tv(meal.optString("title"), 22, INK, true);
            mealTitle.setIncludeFontPadding(false);
            info.addView(mealTitle);
            addSpace(info, 3);
            TextView mealStatus = tv(status, 12, MUTED, false);
            mealStatus.setIncludeFontPadding(false);
            info.addView(mealStatus);
            addSpace(info, 12);
            info.addView(divider());
            addSpace(info, 12);

            LinearLayout hero = horizontal();
            hero.setGravity(Gravity.BOTTOM);

            LinearLayout calBox = vert();
            LinearLayout calLine = horizontal();
            calLine.setGravity(Gravity.BOTTOM);
            TextView calNum = tv(String.valueOf(meal.optInt("calories")), 40, INK, true);
            calNum.setIncludeFontPadding(false);
            calNum.setClickable(true);
            calNum.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    editValue("calories", -1, "热量", String.valueOf(meal.optInt("calories")), true);
                }
            });
            calLine.addView(calNum);
            calLine.addView(tv(" kcal", 13, MUTED, false));
            calBox.addView(calLine);
            calBox.addView(tv("这餐热量", 11, MUTED, false));
            hero.addView(calBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(hero);

            addSpace(info, 12);
            info.addView(divider());
            addSpace(info, 8);

            LinearLayout macros = horizontal();
            macros.addView(macroCell("蛋白质", meal.optDouble("protein"), "protein", BRAND),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            macros.addView(macroCell("碳水", meal.optDouble("carbs"), "carbs", SAGE),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            macros.addView(macroCell("脂肪", meal.optDouble("fats"), "fats", INDIGO),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(macros);

            addSpace(info, 10);
            final String scene = meal.optString("source", "未标注");
            LinearLayout sceneRow = horizontal();
            sceneRow.setGravity(Gravity.CENTER_VERTICAL);
            sceneRow.setClickable(true);
            sceneRow.setContentDescription("这餐场景是 " + scene + "，点一下修改");
            sceneRow.addView(tv(scene + "  " + textureCn(meal.optString("texture")), 12, MUTED, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView sceneLink = tv("场景有误？", 11, INDIGO, false);
            sceneLink.setPadding(dp(8), dp(6), dp(2), dp(6));
            sceneRow.addView(sceneLink);
            sceneRow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showScenePicker(scene); }
            });
            info.addView(sceneRow);
            col.addView(info);

            // QER
            LinearLayout qc = card();
            LinearLayout qerTitle = horizontal();
            qerTitle.setGravity(Gravity.CENTER_VERTICAL);
            qerTitle.addView(tv("QER 餐次评分", 16, INK, true));
            qerTitle.addView(qerHelpIcon());
            qerTitle.addView(new View(this), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            qerTitle.addView(tv("满分 100", 11, MUTED, false));
            qc.addView(qerTitle);
            addSpace(qc, 8);
            qc.addView(qerBar("Q 质量", meal.optInt("qer_quality"), BRAND));
            addSpace(qc, 6);
            qc.addView(qerBar("E 能量", meal.optInt("qer_energy"), SAGE));
            addSpace(qc, 6);
            qc.addView(qerBar("R 节律", meal.optInt("qer_rhythm"), INDIGO));

            addSpace(qc, 12);
            LinearLayout ingHead = horizontal();
            ingHead.setGravity(Gravity.CENTER_VERTICAL);
            ingHead.addView(tv("识别到的食材", 16, INK, true),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (canUndo) {
                TextView undo = tv("撤回修改", 11.5f, INDIGO, false);
                undo.setPadding(dp(8), dp(4), 0, dp(4));
                undo.setClickable(true);
                undo.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { postUndo(); }
                });
                ingHead.addView(undo);
            }
            qc.addView(ingHead);
            addSpace(qc, 6);
            if (items.length() == 0) {
                qc.addView(tv("暂无明细。", 12, MUTED, false));
            } else {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    if (i > 0) qc.addView(divider());
                    qc.addView(ingredientRow(it, i));
                }
            }
            TextView addItem = tv("＋ 添加食材", 12.5f, INDIGO, false);
            addItem.setPadding(0, dp(8), 0, dp(2));
            addItem.setClickable(true);
            addItem.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { addIngredient(); }
            });
            qc.addView(addItem);
            TextView addHint = tv("写「蛋白粉 30g」这样，新加的会先按常见份量估算。", 10.5f, MUTED, false);
            addHint.setPadding(0, 0, 0, dp(4));
            qc.addView(addHint);

            if (bridge != null) {
                addSpace(qc, 10);
                final TextView link = tv("这次修正去了哪里", 13, INDIGO, false);
                link.setPadding(0, dp(6), 0, dp(6));
                final LinearLayout panel = vert();
                panel.setVisibility(View.GONE);
                panel.setBackground(round(SOFT, 14, 0));
                panel.setPadding(dp(12), dp(10), dp(12), dp(10));
                panel.addView(bridgeRow("下一餐", bridge.optString("next_move")));
                panel.addView(bridgeRow("社区分享", bridge.optString("community")));
                panel.addView(bridgeRow("补货", bridge.optString("shopping")));
                link.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    }
                });
                qc.addView(link);
                qc.addView(panel);
            }
            col.addView(qc);

            // 询问卡片
            if (showAsk && "composition".equals(askKind)) {
                col.addView(compositionAsk(meal, fillings, profileHint, agent, o.optString("agent_error")));
            } else if (showAsk) {
                col.addView(textureAsk(meal, candidates, profileHint, agent, o.optString("agent_error")));
            }

            setPage(col);
        } catch (Exception e) {
            showError("数据格式不对：" + e.getMessage());
        }
    }

    private View gridRow(View a, View b) {
        LinearLayout row = horizontal();
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        la.setMargins(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lb.setMargins(dp(4), dp(4), dp(4), dp(4));
        row.addView(a, la);
        row.addView(b, lb);
        return row;
    }

    private View cell(String label, String value, final String field, final int itemIndex, final boolean numeric) {
        LinearLayout cell = vert();
        cell.setBackground(round(SOFT, 14, 0));
        cell.setPadding(dp(12), dp(10), dp(12), dp(10));
        cell.addView(tv(label, 11, MUTED, false));
        TextView v = tv(value, 16, INK, false);
        v.setTypeface(null, Typeface.BOLD);
        if (field != null) {
            v.setPaintFlags(v.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    editValue(field, itemIndex, label, value, numeric);
                }
            });
        }
        cell.addView(v);
        return cell;
    }

    private View macroCell(String label, double value, final String field, int color) {
        LinearLayout box = vert();
        box.setPadding(0, dp(2), dp(8), dp(2));
        box.setClickable(true);
        box.addView(tv(label, 11, MUTED, false));
        LinearLayout line = horizontal();
        line.setGravity(Gravity.BOTTOM);
        TextView v = tv(fmt(value), 20, INK, true);
        v.setIncludeFontPadding(false);
        line.addView(v);
        line.addView(tv(" g", 11, MUTED, false));
        box.addView(line);
        View bar = new View(this);
        bar.setBackground(round(color, 999, 0));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(16), dp(3));
        barLp.topMargin = dp(4);
        box.addView(bar, barLp);
        pressable(box);
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                editValue(field, -1, label, fmt(value), true);
            }
        });
        return box;
    }

    private View ingredientRow(JSONObject it, final int index) {
        final String name = it.optString("name");
        final String portion = it.optString("portion");

        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(11), 0, dp(11));
        row.setClickable(true);
        row.setContentDescription(name + " " + portion + "，点开修改或删除");

        row.addView(tv(name, 14.5f, INK, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv(portion, 12.5f, MUTED, false));

        TextView more = tv("›", 15, 0xFF6E7A73, false);
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moreLp.leftMargin = dp(8);
        row.addView(more, moreLp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { editIngredient(index, name, portion); }
        });
        pressable(row);
        return row;
    }

    private EditText softInput(String value) {
        EditText et = new EditText(this);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextSize(15);
        et.setTextColor(INK);
        et.setTypeface(sansFace);
        et.setBackground(round(SOFT, 12, BORDER));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    private void editIngredient(final int index, final String name, final String portion) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(12));

        box.addView(tv("编辑食材", 18, INK, true));
        addSpace(box, 12);
        box.addView(tv("名称", 11, MUTED, false));
        addSpace(box, 4);
        final EditText nameIn = softInput(name);
        box.addView(nameIn);
        addSpace(box, 10);
        box.addView(tv("份量", 11, MUTED, false));
        addSpace(box, 4);
        final EditText portionIn = softInput(portion);
        box.addView(portionIn);

        addSpace(box, 12);
        TextView del = tv("删除这一样", 13, WARN, false);
        del.setGravity(Gravity.CENTER);
        del.setPadding(0, dp(10), 0, dp(10));
        del.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                d.dismiss();
                confirmRemoveItem(index, name);
            }
        });
        box.addView(del);
        box.addView(divider());

        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0);
        TextView cancel = tv("取消", 13, MUTED, false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(10), 0, dp(10));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        row.addView(cancel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView save = tv("保存", 13, INDIGO, false);
        save.setTypeface(null, Typeface.BOLD);
        save.setGravity(Gravity.CENTER);
        save.setPadding(0, dp(10), 0, dp(10));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String nn = nameIn.getText().toString().trim();
                final String np = portionIn.getText().toString().trim();
                if (nn.length() == 0) { toast("名称不能空着。"); return; }
                if (np.length() == 0) { toast("份量不能空着。"); return; }
                d.dismiss();
                if (nn.equals(name) && np.equals(portion)) return;
                postItemEdit("item_name", nn, index, new Runnable() {
                    @Override public void run() {
                        if (!np.equals(portion)) postItemEdit("item_portion", np, index, null);
                        else reloadMeal();
                    }
                });
            }
        });
        row.addView(save, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(row);

        d.setContentView(box);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        nameIn.requestFocus();
    }

    private void showScenePicker(final String current) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(10));

        box.addView(tv("场景有误？", 18, INK, true));
        addSpace(box, 4);
        box.addView(tv("这餐是在哪吃的，改完报告会跟着变。", 12, MUTED, false));
        addSpace(box, 8);

        String[] options = {"自己做", "食堂", "饭店", "外卖", "其他"};
        for (int i = 0; i < options.length; i++) {
            final String opt = options[i];
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(13), 0, dp(13));
            row.setClickable(true);
            row.addView(tv(opt, 15, INK, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (opt.equals(current)) {
                TextView now = tv("当前", 10.5f, BRAND, false);
                now.setBackground(round(ACCENT_BG, 999, 0));
                now.setPadding(dp(8), dp(2), dp(8), dp(3));
                row.addView(now);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (opt.equals(current)) { d.dismiss(); return; }
                    d.dismiss();
                    postScene(opt);
                }
            });
            box.addView(row);
            if (i < options.length - 1) box.addView(divider());
        }

        addSpace(box, 4);
        TextView cancel = tv("取消", 13, MUTED, false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(10), 0, dp(6));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(cancel);

        d.setContentView(box);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private void postScene(String value) {
        JSONObject body = obj("meal_id", mealId);
        put(body, "field", "source");
        put(body, "value", value);
        Api.post("/api/meal-edit", body, new Api.Cb() {
            @Override public void ok(JSONObject b) {
                toast(b.optString("message", "改好了。"));
                reloadMeal();
            }
            @Override public void fail(String m) { toast(m); }
        });
    }

    private void postItemEdit(String field, String value, int index, final Runnable after) {
        JSONObject body = obj("meal_id", mealId);
        put(body, "field", field);
        put(body, "value", value);
        put(body, "item_index", index);
        Api.post("/api/meal-edit", body, new Api.Cb() {
            @Override public void ok(JSONObject b) {
                toast(b.optString("message", "改好了。"));
                if (after != null) after.run();
                else reloadMeal();
            }
            @Override public void fail(String m) { toast(m); }
        });
    }

    private void confirmRemoveItem(final int index, String name) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(12));
        box.addView(tv("删掉「" + name + "」？", 17, INK, true));
        addSpace(box, 8);
        box.addView(tv("热量和分数会按剩下的食材重新算。", 12.5f, MUTED, false));
        addSpace(box, 14);
        TextView ok = tv("删掉", 13, WARN, false);
        ok.setTypeface(null, Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(0, dp(10), 0, dp(10));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                d.dismiss();
                JSONObject body = obj("meal_id", mealId);
                put(body, "field", "item_remove");
                put(body, "value", "");
                put(body, "item_index", index);
                Api.post("/api/meal-edit", body, new Api.Cb() {
                    @Override public void ok(JSONObject b) {
                        toast(b.optString("message", "删掉了。"));
                        reloadMeal();
                    }
                    @Override public void fail(String m) { toast(m); }
                });
            }
        });
        box.addView(ok);
        box.addView(divider());
        TextView cancel = tv("先留着", 13, MUTED, false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(10), 0, dp(4));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(cancel);
        d.setContentView(box);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private View qerPill(String key, int value, int color) {
        LinearLayout pill = horizontal();
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(round(CARD, 14, BORDER));
        pill.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView k = tv(key, 14, Color.WHITE, false);
        k.setTypeface(null, Typeface.BOLD);
        k.setGravity(Gravity.CENTER);
        k.setBackground(round(color, 999, 0));
        pill.addView(k, new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.leftMargin = dp(9);
        TextView v = tv(String.valueOf(value), 20, INK, true);
        pill.addView(v, vLp);
        return pill;
    }

    private View bridgeRow(String key, String text) {
        LinearLayout row = vert();
        row.setPadding(0, dp(4), 0, dp(4));
        row.addView(tv(key, 11, MUTED, false));
        row.addView(tv(text, 13, INK, false));
        return row;
    }

    private View compositionAsk(JSONObject meal, JSONArray fillings, String profileHint, JSONObject agent, String agentError) {
        LinearLayout c = card();
        c.setBackground(round(0xFFF2F8F4, 20, 0xFFBFD8CF));
        c.setPadding(dp(16), dp(12), dp(16), dp(8));
        c.addView(tv("「" + meal.optString("title") + "」馅料看不出来，是哪一种？", 15.5f, INK, true));
        addSpace(c, 4);
        c.addView(agentHintCompact(agent, "不选按平均记，常吃估 ", agentError));
        addSpace(c, 7);

        List<String> options = new ArrayList<>();
        if (fillings != null) {
            for (int i = 0; i < fillings.length(); i++) {
                JSONObject f = fillings.optJSONObject(i);
                if (f != null && f.optString("name").length() > 0) options.add(f.optString("name"));
            }
        }
        options.add("其他馅料");
        for (int i = 0; i < options.size(); i += 2) {
            LinearLayout row = horizontal();
            for (int j = 0; j < 2 && i + j < options.size(); j++) {
                final String name = options.get(i + j);
                TextView chip = tv(name, 12.5f, INK, false);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(6), dp(7), dp(6), dp(7));
                chip.setBackground(round(CARD, 999, BORDER));
                chip.setClickable(true);
                pressable(chip);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if ("其他馅料".equals(name)) askFillingOther();
                        else submitFeedback("deny", name);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.leftMargin = dp(3);
                lp.rightMargin = dp(3);
                lp.bottomMargin = dp(4);
                row.addView(chip, lp);
            }
            // 单数时补一个空位，保证最后一颗不被拉满整行。
            if ((options.size() - i) == 1) {
                View filler = new View(this);
                row.addView(filler, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            c.addView(row);
        }

        LinearLayout row = horizontal();
        TextView unsure = tv("都不是？按平均值记", 11.5f, MUTED, false);
        unsure.setGravity(Gravity.CENTER);
        unsure.setPadding(dp(6), dp(4), dp(6), dp(2));
        unsure.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submitFeedback("accept_estimate", null); }
        });
        row.addView(unsure, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView skip = tv("今日不再询问", 11.5f, MUTED, false);
        skip.setGravity(Gravity.CENTER);
        skip.setPadding(dp(6), dp(4), dp(6), dp(2));
        skip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submitFeedback("skip_today", null); }
        });
        row.addView(skip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(row);

        TextView hint = tv("可在设置里永久关闭", 10.5f, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(6), 0, dp(6), dp(2));
        hint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                settingsFocus = 1;
                selectTab(TAB_SETTINGS);
            }
        });
        c.addView(hint);
        return c;
    }

    private View textureAsk(JSONObject meal, JSONArray candidates, String profileHint, JSONObject agent, String agentError) {
        LinearLayout c = card();
        c.setBackground(round(0xFFF2F8F4, 20, 0xFFBFD8CF));
        c.addView(tv("我们识别为「" + meal.optString("title") + "」，对吗？", 16.5f, INK, true));
        addSpace(c, 4);
        c.addView(agentHintCompact(agent, "不回答就按这个记，常吃估 ", agentError));
        if (profileHint != null && profileHint.length() > 0) {
            addSpace(c, 2);
            c.addView(tv(profileHint, 11.5f, MUTED, false));
        }
        addSpace(c, 8);

        LinearLayout row = horizontal();
        TextView yes = btn("是", true);
        yes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submitFeedback("confirm", null); }
        });
        row.addView(yes, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView no = btn("不是", false);
        LinearLayout.LayoutParams noLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        noLp.leftMargin = dp(8);
        row.addView(no, noLp);
        c.addView(row);
        addSpace(c, 8);

        LinearLayout editRow = horizontal();
        editRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText mine = new EditText(this);
        mine.setHint("不是的话，写在这里");
        mine.setSingleLine(true);
        mine.setTextSize(14);
        mine.setTextColor(INK);
        mine.setHintTextColor(MUTED);
        mine.setTypeface(sansFace);
        mine.setBackground(round(CARD, 14, BORDER));
        mine.setPadding(dp(12), dp(9), dp(12), dp(9));
        editRow.addView(mine, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ok = smallBtn("确认");
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String value = mine.getText().toString().trim();
                if (value.length() == 0) { toast("先写一下是什么。"); return; }
                submitFeedback("deny", value);
            }
        });
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        okLp.leftMargin = dp(8);
        editRow.addView(ok, okLp);
        c.addView(editRow);
        // 在这里按回车直接确认，和点「确认」等价。
        mine.setImeOptions(EditorInfo.IME_ACTION_DONE);
        mine.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean enter = event != null
                        && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                    ok.performClick();
                    return true;
                }
                return false;
            }
        });
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mine.requestFocus(); }
        });
        addSpace(c, 8);

        TextView skip = tv("今日不再询问", 12, MUTED, false);
        skip.setGravity(Gravity.CENTER);
        skip.setPadding(dp(6), dp(8), dp(6), dp(8));
        skip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { submitFeedback("skip_today", null); }
        });
        c.addView(skip);

        addSpace(c, 2);
        TextView hint = tv("可在设置里永久关闭", 11, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(6), dp(4), dp(6), dp(8));
        hint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                settingsFocus = 1;
                selectTab(TAB_SETTINGS);
            }
        });
        c.addView(hint);

        final LinearLayout steps = vert();
        steps.setVisibility(View.GONE);
        steps.setBackground(round(SOFT, 14, 0));
        steps.setPadding(dp(12), dp(10), dp(12), dp(10));
        steps.addView(stepRow("1", "记住你这次写的内容"));
        steps.addView(stepRow("2", "下次同类食物先按这个算，少问一次"));
        steps.addView(stepRow("3", "报告和下一餐建议一起更新"));
        addSpace(steps, 4);
        steps.addView(tv("只在识别把握不足时，餐后报告里问一句。", 11, MUTED, false));

        final TextView link = tv("修正后会怎样？", 12, INDIGO, false);
        link.setPadding(0, dp(8), 0, dp(2));
        link.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                steps.setVisibility(steps.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        c.addView(link);
        c.addView(steps);
        return c;
    }

    private View agentHintCompact(JSONObject agent, String prefix, String agentError) {
        LinearLayout box = vert();
        if (agent == null) {
            // 云端形态：模型不可用时后端不给规则兜底，如实说一句，别让人以为是「没有估算」
            String err = agentError == null ? "" : agentError.trim();
            if (err.length() > 0) {
                box.addView(tv("智能体暂时不可用" + tipOf(err), 11, MUTED, false));
            } else {
                box.setVisibility(View.GONE);
            }
            return box;
        }
        LinearLayout line = horizontal();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(tv(prefix, 11, MUTED, false));
        line.addView(tv(agent.optInt("calories") + " kcal，蛋白 "
                + fmt(agent.optDouble("protein")) + "g", 11.5f, INK, true));
        box.addView(line);
        String note = agent.optString("note");
        if (note.length() > 0) {
            TextView n = tv(note, 10.5f, MUTED, false);
            n.setMaxLines(1);
            n.setEllipsize(TextUtils.TruncateAt.END);
            n.setPadding(0, dp(1), 0, 0);
            box.addView(n);
        }
        return box;
    }

    private View stepRow(String num, String text) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        TextView n = tv(num, 11, Color.WHITE, false);
        n.setGravity(Gravity.CENTER);
        n.setBackground(round(BRAND, 999, 0));
        row.addView(n, new LinearLayout.LayoutParams(dp(20), dp(20)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        row.addView(tv(text, 12, INK, false), lp);
        return row;
    }

    private interface OnInput {
        boolean onOk(String value);
    }

    private void askFillingOther() {
        showSheet("其他馅料是什么？", "例如：虾仁玉米、香菇青菜", "", false, "确认", null,
                new OnInput() {
                    @Override public boolean onOk(String value) {
                        if (value.length() == 0) { toast("先输入馅料。"); return false; }
                        submitFeedback("deny", value);
                        return true;
                    }
                });
    }

    private void askCorrect(final JSONArray candidates) {
        LinearLayout box = vert();
        final Dialog[] holder = new Dialog[1];

        if (candidates != null) {
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject c = candidates.optJSONObject(i);
                if (c == null) continue;
                final String name = c.optString("name");
                TextView b = btn(name, false);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        submitFeedback("deny", name);
                        if (holder[0] != null) holder[0].dismiss();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(6);
                box.addView(b, lp);
            }
        }

        holder[0] = showSheet("它实际是什么？", "也可以直接输入，例如：小米南瓜粥", "", false,
                "确认修正", box, new OnInput() {
                    @Override public boolean onOk(String value) {
                        if (value.length() == 0) { toast("先选一个候选，或输入它实际是什么。"); return false; }
                        submitFeedback("deny", value);
                        return true;
                    }
                });
    }

    private Dialog showSheet(String title, String hint, String initial, boolean numeric,
                             String saveLabel, View extra, final OnInput onOk) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(16));

        TextView head = tv(title, 18, INK, true);
        // mixed Latin/CJK typeface is applied by tv()
        box.addView(head);
        addSpace(box, 12);

        if (extra != null) {
            ScrollView sv = new ScrollView(this);
            sv.addView(extra);
            box.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            addSpace(box, 12);
        }

        final EditText et = new EditText(this);
        et.setText(initial == null ? "" : initial);
        et.setHint(hint);
        et.setSingleLine(true);
        et.setTextSize(15);
        et.setTextColor(INK);
        et.setHintTextColor(MUTED);
        et.setTypeface(sansFace);
        et.setBackground(round(SOFT, 12, BORDER));
        et.setGravity(Gravity.CENTER_VERTICAL);
        et.setIncludeFontPadding(false);
        et.setMinHeight(dp(44));
        et.setMinLines(1);
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
        if (numeric) et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 按钮不再画框：跟其它弹层底部那个「关闭」一样，通栏纯文字。
        addSpace(box, 10);
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView cancel = tv("取消", 13.5f, MUTED, false);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dp(12), 0, dp(6));
        cancel.setClickable(true);
        cancel.setFocusable(true);
        pressable(cancel);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        row.addView(cancel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView save = tv(saveLabel, 13.5f, BRAND, false);
        save.setGravity(Gravity.CENTER);
        save.setPadding(0, dp(12), 0, dp(6));
        save.setClickable(true);
        save.setFocusable(true);
        pressable(save);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (onOk.onOk(et.getText().toString().trim())) d.dismiss();
            }
        });
        row.addView(save, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 回车等于点保存；之前回车只收起键盘，用户会以为没生效。
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean enter = event != null
                        && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                    if (onOk.onOk(et.getText().toString().trim())) d.dismiss();
                    return true;
                }
                return false;
            }
        });
        box.addView(row);

        d.setContentView(box);
        box.setAlpha(0f);
        box.setScaleX(0.95f);
        box.setScaleY(0.95f);
        d.show();
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();

        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        et.requestFocus();
        return d;
    }

    private void submitFeedback(String action, String correctedTitle) {
        JSONObject body = obj("meal_id", mealId);
        put(body, "action", action);
        if (correctedTitle != null) put(body, "corrected_title", correctedTitle);
        Api.post("/api/feedback", body, new Api.Cb() {
            @Override public void ok(JSONObject body) {
                toast(body.optString("message", "已记下。"));
                reloadMeal();
            }
            @Override public void fail(String message) { toast(message); }
        });
    }

    private void postUndo() {
        Api.post("/api/undo", obj("meal_id", mealId), new Api.Cb() {
            @Override public void ok(JSONObject body) {
                toast(body.optString("message", "已撤回。"));
                reloadMeal();
            }
            @Override public void fail(String message) { toast(message); }
        });
    }

    private void editValue(final String field, final int itemIndex, String label,
                           String oldValue, boolean numeric) {
        showSheet("修改" + label, "", oldValue, numeric, "保存", null,
                new OnInput() {
                    @Override public boolean onOk(String value) {
                        if (value.length() == 0) { toast("不能空着。"); return false; }
                        JSONObject body = obj("meal_id", mealId);
                        put(body, "field", field);
                        put(body, "value", value);
                        if (itemIndex >= 0) put(body, "item_index", itemIndex);
                        Api.post("/api/meal-edit", body, new Api.Cb() {
                            @Override public void ok(JSONObject body) {
                                toast(body.optString("message", "改好了，报告已经更新。"));
                                reloadMeal();
                            }
                            @Override public void fail(String message) { toast(message); }
                        });
                        return true;
                    }
                });
    }

    private void addIngredient() {
        showSheet("添加食材", "例如：蛋白粉 30g、一根香蕉", "", false, "添加", null,
                new OnInput() {
                    @Override public boolean onOk(String value) {
                        if (value.length() == 0) { toast("先写一下是什么。"); return false; }
                        JSONObject body = obj("meal_id", mealId);
                        put(body, "field", "item_add");
                        put(body, "value", value);
                        Api.post("/api/meal-edit", body, new Api.Cb() {
                            @Override public void ok(JSONObject b) {
                                toast(b.optString("message", "加好了，报告已经更新。"));
                                reloadMeal();
                            }
                            @Override public void fail(String message) { toast(message); }
                        });
                        return true;
                    }
                });
    }

    private String textureCn(String texture) {
        if ("solid".equals(texture)) return "固态";
        if ("mixed".equals(texture)) return "混合";
        if ("pureed".equals(texture)) return "糊状";
        if ("filled".equals(texture)) return "有馅/包裹";
        return texture;
    }

    // ---------------------------------------------------------------- 数据页

    /** 时间模式的读数：几点吃饭最多图上已经看得出来，这里说作息稳不稳、晚吃的代价。 */
    private String timeSummary() {
        List<DayScore> days = new ArrayList<DayScore>();
        int single = 0;
        for (DayScore d : trendPoints) {
            if (!d.hasData()) continue;
            // 只吃了一顿的日子（多半是夜里那顿聚餐）会把"首餐"统计带歪，单独计数。
            if (d.mealCount >= 2) days.add(d);
            else single++;
        }
        if (days.isEmpty()) return "最近没有可分析的用餐时间记录。";
        int sumFirst = 0, sumLast = 0, minFirst = 24 * 60, maxFirst = 0;
        int late = 0, lateR = 0, steady = 0, steadyR = 0;
        for (DayScore d : days) {
            sumFirst += d.firstMin;
            sumLast += d.lastMin;
            minFirst = Math.min(minFirst, d.firstMin);
            maxFirst = Math.max(maxFirst, d.firstMin);
            if (d.lastMin >= 21 * 60) {
                late++;
                lateR += d.r;
            } else {
                steady++;
                steadyR += d.r;
            }
        }
        int n = days.size();
        int avgFirst = sumFirst / n, avgLast = sumLast / n;
        int span = Math.max(0, avgLast - avgFirst);
        StringBuilder sb = new StringBuilder();
        sb.append("首餐一般 ").append(hhmm(avgFirst)).append("、末餐 ").append(hhmm(avgLast))
                .append("，一天摊开 ").append(span / 60).append(" 小时 ").append(span % 60).append(" 分");
        int jitter = maxFirst - minFirst;
        sb.append("；首餐最早 ").append(hhmm(minFirst)).append("、最晚 ").append(hhmm(maxFirst))
                .append(jitter >= 210 ? "，作息漂得厉害" : jitter >= 120 ? "，前后差得有点多" : "，落点挺固定");
        if (late >= 2 && steady > 0) {
            int diff = steadyR / steady - lateR / late;
            if (diff > 0) {
                sb.append("。").append(late).append(" 天末餐过了 21 点，那几天节律分低 ")
                        .append(diff).append(" 分");
                if (single > 0) sb.append("，另有 ").append(single).append(" 天只吃了一顿");
            }
        } else if (single > 0) {
            sb.append("。有 ").append(single).append(" 天只吃了一顿");
        }
        return sb.toString();
    }

    private String hhmm(int minutes) {
        return String.format(Locale.US, "%d:%02d", minutes / 60, minutes % 60);
    }

    private void loadTrendRange(final int days) {
        if (metricsDays == days) return;
        metricsDays = days;
        if (daysRepaint != null) daysRepaint.run();
        if (trendBars == null || trendRepaint == null) {
            loadMetrics();
            return;
        }
        Api.get("/api/metrics?days=" + days
                + (metricsMonth.length() == 0 ? "" : "&month=" + metricsMonth), new Api.Cb() {
            @Override public void ok(JSONObject body) {
                if (metricsDays == days) swapTrend(body);
            }
            @Override public void fail(String message) { toast(message); }
        });
    }

    /** 只把趋势卡这一块换成新窗口的数据，页面其它部分和滚动位置都不动。 */
    private void swapTrend(JSONObject o) {
        try {
            List<DayScore> points = parseWeek(o.getJSONArray("week"));
            trendPoints = points;
            metricsHourHist = hourHistOf(o);
            trendBars.setData(points, o.optInt("scale_min"), o.optInt("scale_max"));
            trendBars.setHourHist(metricsHourHist);
            if (trendRangeSub != null) {
                trendRangeSub.setText("最近 " + metricsDays + " 天的整体走势");
            }
            if (trendLoadedFlag != null) {
                trendLoadedFlag[0] = false;
                if (trendInsightExpanded && trendPanel != null) {
                    loadTrendInsight(trendPanel, trendLoadedFlag);
                }
            }
            if (trendRepaint != null) trendRepaint.run();
        } catch (Exception ignored) {
        }
    }

    private List<DayScore> parseWeek(JSONArray week) throws Exception {
        List<DayScore> points = new ArrayList<DayScore>();
        for (int i = 0; i < week.length(); i++) {
            JSONObject d = week.getJSONObject(i);
            points.add(new DayScore(
                    d.optString("label"),
                    d.optString("weekday"),
                    d.optString("date"),
                    d.optInt("q"), d.optInt("e"), d.optInt("r"),
                    d.optDouble("calories"), d.optDouble("protein"),
                    d.optDouble("carbs"), d.optDouble("fats"),
                    d.optDouble("target_calories"), d.optDouble("target_protein"),
                    d.optDouble("target_carbs"), d.optDouble("target_fats"),
                    d.optInt("first_min", -1), d.optInt("last_min", -1),
                    d.optInt("meal_count", 0)));
        }
        return points;
    }

    private int[] hourHistOf(JSONObject o) {
        int[] hist = new int[24];
        JSONArray hh = o.optJSONArray("hour_hist");
        if (hh != null) {
            for (int i = 0; i < Math.min(24, hh.length()); i++) {
                hist[i] = hh.optInt(i);
            }
        }
        return hist;
    }

    private void renderMetrics(JSONObject o) {
        try {
            List<DayScore> points = parseWeek(o.getJSONArray("week"));
            trendPoints = points;
            JSONObject stats = o.optJSONObject("stats");
            if (stats == null) stats = new JSONObject();

            LinearLayout col = pageColumn();
            addSpace(col, 2);

            JSONArray month = o.optJSONArray("month");
            if (month != null && month.length() > 0) {
                if (metricsMonth.length() == 0) {
                    java.util.Calendar cc = java.util.Calendar.getInstance();
                    metricsMonth = String.format(java.util.Locale.US, "%04d-%02d",
                            cc.get(java.util.Calendar.YEAR), cc.get(java.util.Calendar.MONTH) + 1);
                }
                LinearLayout cal = card();
                LinearLayout calHead = horizontal();
                calHead.setGravity(Gravity.CENTER_VERTICAL);
                calHead.addView(tv("用餐日历", T_CARD, INK, true),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                final LinearLayout calBody = vert();
                calBody.setVisibility(calCollapsed ? View.GONE : View.VISIBLE);
                addSpace(calBody, 2);
                calBody.addView(tv("点某一天，看当天吃了什么。", 11, MUTED, false));
                addSpace(calBody, 6);
                MonthRingView ringsView = new MonthRingView(this);
                ringsView.setData(month);
                ringsView.setContentDescription("用餐日历，" + o.optString("month_label", "")
                        + "，点某一天看当天吃了什么");
                ringsView.setOnDayTap(new MonthRingView.OnDayTap() {
                    @Override public void onDay(JSONObject day) { showDayDetail(day); }
                });
                calBody.addView(ringsView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                addSpace(calBody, 2);

                // 日期栏：◀ 月份 ▶ 三个独立的方块，跟每日推送那套一致；收起时一起藏掉。
                final LinearLayout calDate = horizontal();
                calDate.setGravity(Gravity.CENTER_VERTICAL);
                calDate.setVisibility(calCollapsed ? View.GONE : View.VISIBLE);
                calDate.addView(dateArrow("◀", -1));
                LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
                pillLp.leftMargin = dp(6);
                pillLp.rightMargin = dp(6);
                calDate.addView(datePill(o.optString("month_label", "")), pillLp);
                calDate.addView(dateArrow("▶", 1));

                final TextView calToggle = tv(calCollapsed ? "展开" : "收起", 11, INDIGO, false);
                calToggle.setPadding(dp(8), dp(6), 0, dp(6));
                calToggle.setMinimumHeight(dp(40));
                calToggle.setGravity(Gravity.CENTER);
                calToggle.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        calCollapsed = !calCollapsed;
                        int vis = calCollapsed ? View.GONE : View.VISIBLE;
                        calBody.setVisibility(vis);
                        calDate.setVisibility(vis);
                        calToggle.setText(calCollapsed ? "展开" : "收起");
                    }
                });
                calHead.addView(calToggle);
                cal.addView(calHead);
                addSpace(cal, 10);
                cal.addView(calDate);
                cal.addView(calBody);
                col.addView(cal);
            }

            LinearLayout c = card();
            LinearLayout trendHead = horizontal();
            trendHead.setGravity(Gravity.CENTER_VERTICAL);
            trendHead.addView(tv("趋势", T_CARD, INK, true));

            final LinearLayout modeBox = horizontal();
            modeBox.setBackground(round(SOFT, 999, BORDER));
            modeBox.setPadding(dp(2), dp(2), dp(2), dp(2));
            final TextView mQer = tv("QER", 10.5f, trendMode == 0 ? BRAND : MUTED, trendMode == 0);
            final TextView mIntake = tv("摄入", 10.5f, trendMode == 1 ? BRAND : MUTED, trendMode == 1);
            final TextView mTime = tv("时间", 10.5f, trendMode == 2 ? BRAND : MUTED, trendMode == 2);
            mQer.setGravity(Gravity.CENTER);
            mIntake.setGravity(Gravity.CENTER);
            mTime.setGravity(Gravity.CENTER);
            mQer.setBackground(round(trendMode == 0 ? ACCENT_BG : 0x00000000, 999, 0));
            mIntake.setBackground(round(trendMode == 1 ? ACCENT_BG : 0x00000000, 999, 0));
            mTime.setBackground(round(trendMode == 2 ? ACCENT_BG : 0x00000000, 999, 0));
            mQer.setClickable(true);
            mIntake.setClickable(true);
            mTime.setClickable(true);
            modeBox.addView(mQer, new LinearLayout.LayoutParams(dp(40), dp(26)));
            modeBox.addView(mIntake, new LinearLayout.LayoutParams(dp(40), dp(26)));
            modeBox.addView(mTime, new LinearLayout.LayoutParams(dp(40), dp(26)));
            LinearLayout.LayoutParams modeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            modeLp.leftMargin = dp(8);
            modeLp.rightMargin = dp(10);
            trendHead.addView(modeBox, modeLp);
            View sep = new View(this);
            sep.setBackground(round(BORDER, 1, 0));
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(dp(1), dp(22));
            sepLp.rightMargin = dp(10);
            trendHead.addView(sep, sepLp);
            trendHead.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1f));

            final LinearLayout daysBox = horizontal();
            daysBox.setBackground(round(SOFT, 999, BORDER));
            daysBox.setPadding(dp(2), dp(2), dp(2), dp(2));
            final TextView d7 = tv("近7天", 10.5f, MUTED, false);
            final TextView d30 = tv("近30天", 10.5f, MUTED, false);
            d7.setGravity(Gravity.CENTER);
            d30.setGravity(Gravity.CENTER);
            d7.setClickable(true);
            d30.setClickable(true);
            daysRepaint = new Runnable() {
                @Override public void run() {
                    boolean on7 = metricsDays == 7;
                    d7.setTextColor(on7 ? BRAND : MUTED);
                    d30.setTextColor(on7 ? MUTED : BRAND);
                    d7.setTypeface(null, on7 ? Typeface.BOLD : Typeface.NORMAL);
                    d30.setTypeface(null, on7 ? Typeface.BOLD : Typeface.NORMAL);
                    d7.setBackground(round(on7 ? ACCENT_BG : 0x00000000, 999, 0));
                    d30.setBackground(round(on7 ? 0x00000000 : ACCENT_BG, 999, 0));
                }
            };
            daysRepaint.run();
            d7.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { loadTrendRange(7); }
            });
            d30.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { loadTrendRange(30); }
            });
            daysBox.addView(d7, new LinearLayout.LayoutParams(dp(48), dp(26)));
            daysBox.addView(d30, new LinearLayout.LayoutParams(dp(52), dp(26)));
            trendHead.addView(daysBox, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            c.addView(trendHead);
            addSpace(c, 6);
            final TrendLineView bars = new TrendLineView(this);
            trendBars = bars;
            bars.setData(points, o.optInt("scale_min"), o.optInt("scale_max"));
            metricsHourHist = hourHistOf(o);
            bars.setHourHist(metricsHourHist);
            bars.setMode(trendMode);
            c.addView(bars, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
            final TextView readout = tv("按住折线，看某一天的分数", T_SUB, MUTED, false);
            readout.setPadding(0, dp(2), 0, 0);
            c.addView(readout);
            final LinearLayout leg = horizontal();
            c.addView(leg);
            addSpace(c, 4);

            final LinearLayout[] analysisSection = new LinearLayout[1];
            final Runnable applyTrendMode = new Runnable() {
                @Override public void run() {
                    bars.setMode(trendMode);
                    ViewGroup.LayoutParams bLp = bars.getLayoutParams();
                    if (bLp != null) {
                        bLp.height = dp(trendMode == 2 ? 150 : 220);
                        bars.setLayoutParams(bLp);
                    }
                    mQer.setBackground(round(trendMode == 0 ? ACCENT_BG : 0x00000000, 999, 0));
                    mIntake.setBackground(round(trendMode == 1 ? ACCENT_BG : 0x00000000, 999, 0));
                    mTime.setBackground(round(trendMode == 2 ? ACCENT_BG : 0x00000000, 999, 0));
                    mQer.setTextColor(trendMode == 0 ? BRAND : MUTED);
                    mIntake.setTextColor(trendMode == 1 ? BRAND : MUTED);
                    mTime.setTextColor(trendMode == 2 ? BRAND : MUTED);
                    mQer.setTypeface(null, trendMode == 0 ? Typeface.BOLD : Typeface.NORMAL);
                    mIntake.setTypeface(null, trendMode == 1 ? Typeface.BOLD : Typeface.NORMAL);
                    mTime.setTypeface(null, trendMode == 2 ? Typeface.BOLD : Typeface.NORMAL);
                    boolean qer = trendMode == 0;
                    boolean intake = trendMode == 1;
                    readout.setText(qer ? "按住折线，看某一天的分数"
                            : intake ? "按住折线，看某一天吃了多少"
                            : timeSummary());
                    bars.setContentDescription(qer
                            ? "QER 趋势折线图，最近 " + metricsDays + " 天，可按住查看每天分数"
                            : intake ? "摄入趋势折线图，最近 " + metricsDays + " 天，可按住查看每天热量"
                            : "用餐时间趋势，最近 " + metricsDays + " 天，可按住查看每天首餐和末餐时间");
                    leg.removeAllViews();
                    if (qer) {
                        leg.addView(plainLegend("Q 质量", BRAND), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        leg.addView(plainLegend("E 能量", SAGE), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        leg.addView(plainLegend("R 节律", INDIGO), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    } else if (intake) {
                        leg.addView(plainLegend("热量", INK), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        leg.addView(plainLegend("蛋白", BRAND), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        leg.addView(plainLegend("碳水", SAGE), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        leg.addView(plainLegend("脂肪", INDIGO), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    } else {
                        leg.addView(plainLegend("进食次数", INK), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    }
                    // 趋势分析是按 QER 算的，其他模式先收起，避免口径对不上。
                    if (analysisSection[0] != null) {
                        analysisSection[0].setVisibility(qer ? View.VISIBLE : View.GONE);
                    }
                }
            };
            mQer.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (trendMode == 0) return;
                    trendMode = 0;
                    readout.setText("按住折线，看某一天的分数");
                    applyTrendMode.run();
                }
            });
            mIntake.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (trendMode == 1) return;
                    trendMode = 1;
                    readout.setText("按住折线，看某一天吃了多少");
                    applyTrendMode.run();
                }
            });
            mTime.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (trendMode == 2) return;
                    trendMode = 2;
                    readout.setText(timeSummary());
                    applyTrendMode.run();
                }
            });
            bars.setOnSelect(new TrendLineView.OnSelect() {
                @Override public void onSelect(int i) {
                    List<DayScore> pts = trendPoints;
                    if (i < 0 || i >= pts.size()) {
                        readout.setText(trendMode == 0 ? "按住折线，看某一天的分数"
                                : trendMode == 1 ? "按住折线，看某一天吃了多少"
                                : timeSummary());
                        return;
                    }
                    readout.setText(trendMode == 0 ? pts.get(i).describe()
                            : trendMode == 1 ? pts.get(i).describeIntake()
                            : String.format(Locale.US, "%02d:00，%d 次", i,
                                    i < metricsHourHist.length ? metricsHourHist[i] : 0));
                }
            });
            applyTrendMode.run();
            trendRepaint = applyTrendMode;

            final LinearLayout section = vert();
            addSpace(section, 10);
            section.addView(divider());
            addSpace(section, 8);
            final LinearLayout insightPanel = vert();
            insightPanel.setVisibility(trendInsightExpanded ? View.VISIBLE : View.GONE);
            final TextView insightToggle2 = tv(trendInsightExpanded ? "收起" : "展开", T_SUB, INDIGO, false);
            insightToggle2.setGravity(Gravity.CENTER);
            insightToggle2.setPadding(dp(8), dp(6), 0, dp(6));
            LinearLayout insightHead2 = horizontal();
            insightHead2.setGravity(Gravity.CENTER_VERTICAL);
            insightHead2.setClickable(true);
            insightHead2.setMinimumHeight(dp(44));
            LinearLayout insightText2 = vert();
            insightText2.addView(tv("趋势分析", T_CARD, INK, true));
            trendRangeSub = tv("最近 " + metricsDays + " 天的整体走势", T_MICRO, MUTED, false);
            insightText2.addView(trendRangeSub);
            insightHead2.addView(insightText2, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            insightHead2.addView(insightToggle2);
            final boolean[] trendLoaded = {false};
            trendPanel = insightPanel;
            trendLoadedFlag = trendLoaded;
            insightHead2.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    trendInsightExpanded = !trendInsightExpanded;
                    insightPanel.setVisibility(trendInsightExpanded ? View.VISIBLE : View.GONE);
                    insightToggle2.setText(trendInsightExpanded ? "收起" : "展开");
                    if (trendInsightExpanded) loadTrendInsight(insightPanel, trendLoaded);
                }
            });
            section.addView(insightHead2);
            section.addView(insightPanel);
            if (trendInsightExpanded) loadTrendInsight(insightPanel, trendLoaded);
            analysisSection[0] = section;
            c.addView(section);
            applyTrendMode.run();

            col.addView(c);

            // 这两块（自动化收益、修正记录）收进「用户画像」页，这里只留一个很轻的入口。
            addSpace(col, 2);
            LinearLayout entry = horizontal();
            entry.setGravity(Gravity.CENTER_VERTICAL);
            entry.setPadding(dp(2), dp(10), dp(2), dp(14));
            entry.setClickable(true);
            entry.addView(tv("数据都用在哪、智能体学到了什么", 11.5f, 0xFF6E7A73, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            entry.addView(tv("›", 14, 0xFF6E7A73, false));
            entry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openProfile(); }
            });
            col.addView(entry);

            addSpace(col, 2);
            TextView fine = tv("今天按你的记录算，历史为演示数据。", 12, MUTED, false);
            fine.setGravity(Gravity.CENTER);
            col.addView(fine);

            setPage(col);
        } catch (Exception ex) {
            showError("数据格式不对：" + ex.getMessage());
        }
    }

    private View dateArrow(String glyph, final int delta) {
        TextView t = tv(glyph, 10, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(SOFT, 12, BORDER));
        t.setClickable(true);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shiftMonth(delta); }
        });
        pressable(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        t.setLayoutParams(lp);
        return t;
    }

    private View datePill(String label) {
        TextView t = tv(label, 12.5f, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(round(SOFT, 12, BORDER));
        t.setClickable(true);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMonthPicker(); }
        });
        pressable(t);
        return t;
    }

    private void shiftMonth(int delta) {
        java.util.Calendar cc = java.util.Calendar.getInstance();
        try {
            String[] ym = metricsMonth.split("-");
            cc.set(Integer.parseInt(ym[0]), Integer.parseInt(ym[1]) - 1, 1);
        } catch (Exception e) {
            return;
        }
        cc.add(java.util.Calendar.MONTH, delta);
        metricsMonth = String.format(java.util.Locale.US, "%04d-%02d",
                cc.get(java.util.Calendar.YEAR), cc.get(java.util.Calendar.MONTH) + 1);
        loadMetrics();
    }

    private void showMonthPicker() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(16));
        box.addView(tv("选择月份", 18, INK, true));
        addSpace(box, 12);

        java.util.Calendar now = java.util.Calendar.getInstance();
        final int curY = now.get(java.util.Calendar.YEAR);
        final int curM = now.get(java.util.Calendar.MONTH) + 1;
        final int[] selY = {curY};
        final int[] selM = {curM};
        try {
            String[] ym = metricsMonth.split("-");
            selY[0] = Integer.parseInt(ym[0]);
            selM[0] = Integer.parseInt(ym[1]);
        } catch (Exception ignored) {
        }
        final int[] year = {selY[0]};

        LinearLayout yearRow = horizontal();
        yearRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView prevY = tv("◀", 10, INK, false);
        prevY.setGravity(Gravity.CENTER);
        prevY.setBackground(round(SOFT, 12, BORDER));
        yearRow.addView(prevY, new LinearLayout.LayoutParams(dp(40), dp(40)));
        final TextView yearLabel = tv(year[0] + " 年", 16, INK, true);
        yearLabel.setGravity(Gravity.CENTER);
        yearRow.addView(yearLabel, new LinearLayout.LayoutParams(
                0, dp(40), 1f));
        TextView nextY = tv("▶", 10, INK, false);
        nextY.setGravity(Gravity.CENTER);
        nextY.setBackground(round(SOFT, 12, BORDER));
        yearRow.addView(nextY, new LinearLayout.LayoutParams(dp(40), dp(40)));
        box.addView(yearRow);
        addSpace(box, 12);

        final LinearLayout grid = vert();
        final TextView[][] cells = new TextView[3][4];
        for (int r = 0; r < 3; r++) {
            LinearLayout row = horizontal();
            for (int c = 0; c < 4; c++) {
                final int m = r * 4 + c + 1;
                TextView cell = tv(m + " 月", T_BODY, MUTED, false);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(0, dp(10), 0, dp(10));
                cell.setClickable(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(cell, lp);
                cells[r][c] = cell;
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        metricsMonth = String.format(java.util.Locale.US, "%04d-%02d", year[0], m);
                        d.dismiss();
                        loadMetrics();
                    }
                });
            }
            grid.addView(row);
        }
        box.addView(grid);

        final Runnable paint = new Runnable() {
            @Override public void run() {
                yearLabel.setText(year[0] + " 年");
                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 4; c++) {
                        int m = r * 4 + c + 1;
                        boolean on = year[0] == selY[0] && m == selM[0];
                        styleChoice(cells[r][c], on);
                    }
                }
            }
        };
        prevY.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                year[0]--;
                paint.run();
            }
        });
        nextY.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (year[0] < curY) {
                    year[0]++;
                    paint.run();
                }
            }
        });
        paint.run();
        prevY.setEnabled(true);

        addSpace(box, 8);
        TextView cancel = smallBtn("取消");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(cancel);

        d.setContentView(box);
        box.setAlpha(0f);
        box.setScaleX(0.95f);
        box.setScaleY(0.95f);
        d.show();
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private LinearLayout.LayoutParams statLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        return lp;
    }

    /** 外层留白：调用方传自己的 LayoutParams 时不会把间距冲掉，格子不会黏在一起。 */
    private View tileGap(View tile) {
        LinearLayout wrap = vert();
        wrap.setPadding(dp(5), dp(4), dp(5), dp(4));
        wrap.addView(tile, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private View statCell(String num, String label, boolean big) {
        LinearLayout box = vert();
        box.setGravity(Gravity.CENTER);
        box.setBackground(round(SOFT, 16, 0));
        box.setPadding(dp(8), dp(10), dp(8), dp(10));
        box.addView(tv(num, big ? 26 : 22, INK, true));
        TextView l = tv(label, 11, MUTED, false);
        l.setGravity(Gravity.CENTER);
        box.addView(l);
        return tileGap(box);
    }

    private void addCloseButton(final Dialog d, LinearLayout box) {
        addSpace(box, 2);
        TextView close = tv("关闭", 13, MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(12), 0, dp(6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showDialogBox(final Dialog d, LinearLayout box) {
        d.setContentView(box);
        box.setAlpha(0f);
        box.setScaleX(0.95f);
        box.setScaleY(0.95f);
        d.show();
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.9f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private void showDayDetail(JSONObject day) {
        Api.get("/api/day/" + day.optString("date"), new Api.Cb() {
            @Override public void ok(JSONObject body) { renderDayDialog(body); }
            @Override public void fail(String message) { toast(message); }
        });
    }

    private void renderDayDialog(JSONObject o) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(14));

        String state = o.optString("state", o.optBoolean("demo") ? "demo" : "recorded");
        String stateTag = "before".equals(state) ? "，注册前"
                : "empty".equals(state) ? "，未记录"
                : "demo".equals(state) ? "，演示数据" : "，今天";
        box.addView(tv(o.optString("date") + stateTag, 11, MUTED, false));
        addSpace(box, 4);

        if ("before".equals(state)) {
            addSpace(box, 6);
            box.addView(tv("这天还没注册 MealLoop，所以没有任何记录。", 14, INK, false));
            addSpace(box, 14);
            addCloseButton(d, box);
            showDialogBox(d, box);
            return;
        }
        if ("empty".equals(state)) {
            addSpace(box, 6);
            box.addView(tv("这天没有记录。", 15, INK, false));
            addSpace(box, 4);
            box.addView(tv("没记上不等于没吃。这天不参与评分，下次拍照记录后会重新有数据。", 12.5f, MUTED, false));
            addSpace(box, 14);
            addCloseButton(d, box);
            showDialogBox(d, box);
            return;
        }

        JSONObject s = o.optJSONObject("summary");
        if (s == null) s = new JSONObject();
        LinearLayout topRow = horizontal();
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(tv(s.optInt("calories") + " kcal", 22, INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        JSONObject q = s.optJSONObject("qer");
        if (q != null) {
            QerPillarView pillars = new QerPillarView(this);
            pillars.setData(q.optInt("q"), q.optInt("e"), q.optInt("r"));
            topRow.addView(pillars, new LinearLayout.LayoutParams(dp(60), dp(56)));
            LinearLayout.LayoutParams helpLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            helpLp.leftMargin = dp(4);
            topRow.addView(qerHelpIcon(), helpLp);
        }
        box.addView(topRow);
        addSpace(box, 2);
        box.addView(tv("蛋白 " + fmt(s.optDouble("protein")) + "g，碳水 "
                + fmt(s.optDouble("carbs")) + "g，脂肪 " + fmt(s.optDouble("fats")) + "g",
                12, INK, false));
        addSpace(box, 10);
        box.addView(divider());
        addSpace(box, 6);

        LinearLayout list = vert();
        JSONArray meals = o.optJSONArray("meals");
        if (meals == null || meals.length() == 0) {
            list.addView(tv("这天没有记录。", 12, MUTED, false));
        } else {
            for (int i = 0; i < meals.length(); i++) {
                final JSONObject m = meals.optJSONObject(i);
                if (m == null) continue;
                LinearLayout row = vert();
                row.setPadding(0, dp(5), 0, dp(5));
                LinearLayout top = horizontal();
                top.setGravity(Gravity.CENTER_VERTICAL);
                top.addView(tv(m.optString("time", ""), 11, MUTED, false),
                        new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
                top.addView(tv(m.optString("title", ""), 14, INK, false),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                top.addView(tv(m.optInt("calories") + " kcal", 11, MUTED, false));
                row.addView(top);
                String detail = "蛋白 " + fmt(m.optDouble("protein")) + "g，碳水 "
                        + fmt(m.optDouble("carbs")) + "g，脂肪 " + fmt(m.optDouble("fats")) + "g";
                String tag = m.optString("meal_type", "");
                if (m.optString("source", "").length() > 0) tag += "，" + m.optString("source");
                if (tag.length() > 0) detail += "，" + tag;
                TextView sub = tv(detail, 10.5f, MUTED, false);
                sub.setPadding(dp(48), dp(1), 0, 0);
                row.addView(sub);
                final int id = m.optInt("id", -1);
                if (id > 0) {
                    row.setClickable(true);
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            d.dismiss();
                            openMeal(id);
                        }
                    });
                }
                list.addView(row);
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(mealsHeight(meals))));

        addCloseButton(d, box);
        showDialogBox(d, box);
    }

    private int mealsHeight(JSONArray meals) {
        int n = meals == null ? 1 : Math.max(1, meals.length());
        // 按屏幕高度给个上限：餐次再多也让列表自己滚，别把弹层撑出屏幕。
        int screenDp = (int) (getResources().getDisplayMetrics().heightPixels / density);
        int cap = (int) (screenDp * 0.42f);
        return Math.min(cap, 24 + n * 88);
    }

    // ---------------------------------------------------------------- 设置

    // ---------------------------------------------------------------- 用户画像

    private void openGoals() {
        pendingScrollY = 0;
        beginLoad(SCREEN_GOALS);
        Api.get("/api/goals", new Api.Cb() {
            @Override public void ok(JSONObject body) { renderGoals(body); }
            @Override public void fail(String message) { showError(message); }
        });
    }

    private void renderGoals(JSONObject o) {
        try {
            JSONObject tg = o.optJSONObject("targets");
            if (tg == null) tg = new JSONObject();
            int kcal = o.optInt("calories");
            String label = o.optString("label", "无特殊");
            boolean training = o.optBoolean("is_training_day");

            LinearLayout col = pageColumn();
            LinearLayout topRow = horizontal();
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout back = new LinearLayout(this);
            back.setGravity(Gravity.CENTER);
            back.setBackground(round(SOFT, 999, 0));
            back.setContentDescription("返回今日");
            back.addView(new ChevronView(this), new LinearLayout.LayoutParams(dp(20), dp(20)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_TODAY); }
            });
            topRow.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView title = tv("目标怎么定的", 22, INK, true);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleLp.leftMargin = dp(10);
            topRow.addView(title, titleLp);
            col.addView(topRow);
            addSpace(col, 6);
            col.addView(tv("不是拍脑袋定的，按你选的目标一步步算出来。", 12.5f, MUTED, false));
            addSpace(col, 16);

            // 当前四个目标
            LinearLayout c1 = card();
            c1.addView(titleRow("今天的目标", null));
            addSpace(c1, 10);
            LinearLayout r1 = horizontal();
            r1.addView(statCell(String.valueOf(kcal), "热量 kcal", true), statLp());
            r1.addView(statCell(fmt(tg.optDouble("protein")) + "g", "蛋白质", true), statLp());
            c1.addView(r1);
            LinearLayout r2 = horizontal();
            r2.addView(statCell(fmt(tg.optDouble("carbs")) + "g", "碳水", true), statLp());
            r2.addView(statCell(fmt(tg.optDouble("fats")) + "g", "脂肪", true), statLp());
            c1.addView(r2);
            addSpace(c1, 6);
            c1.addView(tv("热量是按蛋白 4、碳水 4、脂肪 9 折算出来的。", 11, MUTED, false));
            col.addView(c1);

            // 三步
            LinearLayout c2 = card();
            c2.addView(titleRow("按这个顺序算", null));
            addSpace(c2, 8);
            c2.addView(insightBlock("先给一组基础值",
                    "标准成年人：蛋白 160g、碳水 130g、脂肪 70g。"));
            addSpace(c2, 6);
            c2.addView(insightBlock("再按你选的目标改",
                    "你选的是「" + label + "」：" + o.optString("hint", "")
                            + "现在这组是蛋白 " + fmt(tg.optDouble("protein"))
                            + "g、碳水 " + fmt(tg.optDouble("carbs"))
                            + "g、脂肪 " + fmt(tg.optDouble("fats")) + "g。"));
            addSpace(c2, 6);
            c2.addView(insightBlock("训练日再调",
                    training ? "今天是训练日，蛋白和碳水已经上调。"
                            : "今天不是训练日，按平时的量算。只有「增肌减脂」会在训练日上调。"));
            col.addView(c2);

            // 还没接入的
            LinearLayout c3 = card();
            c3.addView(titleRow("还没算进去的", null));
            addSpace(c3, 6);
            c3.addView(tv("身高、体重、体脂、运动量还没接。现在按标准成年人估，接上以后这里会自动按你的身体情况算。", 12, MUTED, false));
            col.addView(c3);

            // 改的地方
            LinearLayout c4 = card();
            c4.addView(titleRow("想改的话", null));
            addSpace(c4, 6);
            c4.addView(tv("换目标会整套重新算，今天的报告也会跟着更新。", 12, MUTED, false));
            addSpace(c4, 10);
            TextView toSettings = flatAction("去设置改健康目标", BRAND);
            toSettings.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { settingsFocus = 0; selectTab(TAB_SETTINGS); }
            });
            c4.addView(toSettings);
            addSpace(c4, 2);
            TextView toAsk = tv("或找「问问」说一声，它改完会记下来 ›", 12, INDIGO, false);
            toAsk.setPadding(dp(2), dp(10), dp(2), dp(6));
            toAsk.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_ASK); }
            });
            c4.addView(toAsk);
            col.addView(c4);

            setPage(col);
        } catch (Exception ex) {
            showError("数据格式不对：" + ex.getMessage());
        }
    }

    private void renderProfile(JSONObject o) {
        try {
            JSONObject user = o.getJSONObject("user");
            JSONObject stats = o.optJSONObject("stats");
            if (stats == null) stats = new JSONObject();

            LinearLayout col = pageColumn();
            LinearLayout topRow = horizontal();
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout back = new LinearLayout(this);
            back.setGravity(Gravity.CENTER);
            back.setBackground(round(SOFT, 999, 0));
            back.setContentDescription("返回数据");
            back.addView(new ChevronView(this), new LinearLayout.LayoutParams(dp(20), dp(20)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_METRICS); }
            });
            topRow.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView title = tv("用户画像", 22, INK, true);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleLp.leftMargin = dp(10);
            topRow.addView(title, titleLp);
            col.addView(topRow);
            addSpace(col, 6);
            col.addView(tv("你的数据从哪来、用在哪，智能体又从你身上学到了什么。", 12.5f, MUTED, false));
            addSpace(col, 16);

            // 你是谁
            LinearLayout c1 = card();
            c1.addView(titleRow("你是谁", null));
            addSpace(c1, 8);
            String goal = user.optString("health_constraint", "none");
            String goalLabel = "muscle".equals(goal) ? "增肌减脂"
                    : "low_fat".equals(goal) ? "控脂"
                    : "low_sugar".equals(goal) ? "控糖" : "无特殊";
            String rhythm = user.optString("meal_rhythm", "regular");
            String rhythmLabel = "small_meals".equals(rhythm) ? "少食多餐"
                    : "flexible".equals(rhythm) ? "不固定" : "三餐规律";
            c1.addView(kvRow("健康目标", goalLabel));
            c1.addView(kvRow("吃饭节奏", rhythmLabel));
            c1.addView(kvRow("今天", user.optBoolean("training_day") ? "训练日，蛋白和碳水上调" : "普通日"));
            String sources = "—";
            try {
                JSONArray arr = new JSONArray(user.optString("food_sources", "[]"));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    if (i > 0) sb.append("、");
                    sb.append(arr.optString(i));
                }
                if (sb.length() > 0) sources = sb.toString();
            } catch (Exception ignored) {
            }
            c1.addView(kvRow("平时在哪吃", sources));
            col.addView(c1);

            // 数据去哪了
            LinearLayout c2 = card();
            c2.addView(titleRow("数据去哪了", null));
            addSpace(c2, 8);
            c2.addView(insightBlock("算今天的报告",
                    "你吃了什么、多少，只用来算今天的热量、三大营养素和 QER 评分。"));
            addSpace(c2, 6);
            c2.addView(insightBlock("让你少记一步",
                    "拿不准的菜只问一次；你改过的名字会记住，下次同类直接按你改的来。"));
            addSpace(c2, 6);
            c2.addView(insightBlock("数据留在本机",
                    "记录存在本机，不上传、不投广告、不卖给第三方。"));
            addSpace(c2, 8);
            c2.addView(tv("识别结果来自你上传的收据或食物照片；模型不可用时会明确说明，不会用规则结果冒充。", 11, MUTED, false));
            col.addView(c2);

            // 智能体学到了什么
            int total = stats.optInt("total_feedback");
            LinearLayout c3 = card();
            c3.addView(titleRow("智能体学到了什么", null));
            addSpace(c3, 8);
            LinearLayout r1 = horizontal();
            r1.addView(statCell(stats.optInt("auto_reports") + "", "自动出报告", false), statLp());
            r1.addView(statCell(stats.optInt("manual_actions") + "", "你手动点", false), statLp());
            r1.addView(statCell(stats.optInt("saved_steps") + "", "少做步数", false), statLp());
            c3.addView(r1);
            addSpace(c3, 2);
            LinearLayout r2 = horizontal();
            r2.addView(statCell(total + "", "问过你", false), statLp());
            r2.addView(statCell(stats.optInt("confirm") + "", "你说是", false), statLp());
            r2.addView(statCell(stats.optInt("deny") + "", "你改过", false), statLp());
            c3.addView(r2);
            addSpace(c3, 8);
            c3.addView(tv(total > 0
                    ? "改得越多，下次问得越少——现在有 " + stats.optInt("low_conf") + " 餐拿不准。"
                    : "还没有修正记录。遇到拿不准的餐，问一次就会开始学。", 12, MUTED, false));
            col.addView(c3);

            // 修正记录：从设置页挪过来，这里补上设置页没显示的那几项。
            LinearLayout c4 = card();
            c4.addView(titleRow("修正记录", null));
            addSpace(c4, 8);
            if (total > 0) {
                LinearLayout sr = horizontal();
                sr.addView(statCell(stats.optInt("skip") + "", "不想再问", false), statLp());
                sr.addView(statCell(stats.optInt("correction_rate") + "%", "改的比例", false), statLp());
                sr.addView(statCell(stats.optInt("low_conf") + "", "拿不准的餐", false), statLp());
                c4.addView(sr);
                addSpace(c4, 8);
                c4.addView(tv("哪类菜改得多，下次就问得更准。", 12, MUTED, false));
            } else {
                c4.addView(tv("吃不准的餐次问过一次后，这里会累计。", 13, MUTED, false));
                addSpace(c4, 6);
                c4.addView(tv("现在拿不准的餐次：" + stats.optInt("low_conf") + " 个", 13, INK, false));
            }
            addSpace(c4, 6);
            TextView goToday = smallBtn("去看今日待确认");
            goToday.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_TODAY); }
            });
            c4.addView(goToday);
            col.addView(c4);

            setPage(col);
        } catch (Exception ex) {
            showError("数据格式不对：" + ex.getMessage());
        }
    }

    private View kvRow(String label, String value) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(5), 0, dp(5));
        row.addView(tv(label, 13, MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = tv(value, 13, INK, false);
        v.setGravity(Gravity.RIGHT);
        v.setMaxLines(2);
        row.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    // ---------------------------------------------------------------- 高级计划

    private void rerenderPlan() {
        int y = pageScroll == null ? 0 : pageScroll.getScrollY();
        renderPlan(new JSONObject());
        pageScroll.post(new Runnable() {
            @Override public void run() { pageScroll.scrollTo(0, y); }
        });
    }

    private String shortType(String key) {
        if ("train".equals(key)) return "训";
        if ("rest".equals(key)) return "休";
        if ("high".equals(key)) return "高";
        if ("mid".equals(key)) return "中";
        if ("low".equals(key)) return "低";
        return "—";
    }

    /** 训练蓝、休息红；「今天」用墨色描边，不抢红色，免得看成休息。 */
    private void paintWeekCell(View cell, TextView day, TextView type, String key, boolean isToday) {
        boolean train = "train".equals(key) || "high".equals(key);
        boolean rest = "rest".equals(key) || "low".equals(key);
        int color = train ? INDIGO : (rest ? WARN : MUTED);
        int bg = train ? 0xFFE8EEF2 : (rest ? 0xFFF3EDE7 : SOFT);
        // 今天不加描边，靠「周几」那个字的颜色和加粗区分就够了。
        cell.setBackground(round(bg, 12, 0));
        day.setTextColor(isToday ? INK : MUTED);
        day.setTypeface(null, isToday ? Typeface.BOLD : Typeface.NORMAL);
        type.setText(shortType(key));
        type.setTextColor(color);
        type.setTypeface(null, Typeface.BOLD);
    }

    private String weekSummary(JSONArray wk, String[] allowed) {
        int trainDays = 0, highDays = 0;
        for (int i = 0; i < wk.length(); i++) {
            String v = wk.optString(i, "");
            if ("train".equals(v) || "high".equals(v)) {
                trainDays++;
                if ("high".equals(v)) highDays++;
            }
        }
        return "这周 " + trainDays + " 天练得重" + (highDays > 0 ? "，其中 " + highDays + " 天高碳" : "")
                + "。练得重的日子多给碳水。";
    }

    private void openPlan() {
        pendingScrollY = 0;
        beginLoad(SCREEN_PLAN);
        Api.get("/api/plan", new Api.Cb() {
            @Override public void ok(final JSONObject planBody) {
                Api.get("/api/presets", new Api.Cb() {
                    @Override public void ok(JSONObject presetBody) {
                        planPresets = presetBody.optJSONArray("presets");
                        if (planPresets == null) planPresets = new JSONArray();
                        renderPlan(planBody);
                    }
                    @Override public void fail(String m) {
                        planPresets = new JSONArray();
                        renderPlan(planBody);
                    }
                });
            }
            @Override public void fail(String m) { showError(m); }
        });
    }

    private JSONObject defaultPlan() {
        try {
            JSONObject p = new JSONObject();
            p.put("mode", "training_rest");
            JSONArray week = new JSONArray();
            String[] t = {"train", "rest", "train", "rest", "train", "rest", "rest"};
            for (String s : t) week.put(s);
            p.put("week", week);
            JSONObject days = new JSONObject();
            String[] keys = {"train", "rest", "high", "mid", "low"};
            for (String k : keys) {
                JSONObject d = planDefaults == null ? null : planDefaults.optJSONObject(k);
                days.put(k, d == null ? new JSONObject() : d);
            }
            p.put("days", days);
            p.put("cycle_weeks", 4);
            p.put("start_date", new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new java.util.Date()));
            return p;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private String dayTypeLabel(String key) {
        if ("train".equals(key)) return "训练日";
        if ("rest".equals(key)) return "休息日";
        if ("high".equals(key)) return "高碳";
        if ("mid".equals(key)) return "中碳";
        if ("low".equals(key)) return "低碳";
        return "—";
    }

    private void renderPlan(JSONObject o) {
        try {
            JSONObject defs = o.optJSONObject("defaults");
            if (defs != null) planDefaults = defs;
            JSONObject incoming = o.optJSONObject("plan");
            if (incoming != null && incoming.optString("mode", "").length() > 0) {
                planEdit = incoming;
            } else if (planEdit == null) {
                planEdit = defaultPlan();
            }
            planInputs.clear();

            final String mode = planEdit.optString("mode", "training_rest");
            final boolean simple = "simple".equals(mode);
            final String[] allowed = "cycle".equals(mode)
                    ? new String[]{"high", "mid", "low"}
                    : new String[]{"train", "rest"};

            LinearLayout col = pageColumn();
            LinearLayout topRow = horizontal();
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout back = new LinearLayout(this);
            back.setGravity(Gravity.CENTER);
            back.setBackground(round(SOFT, 999, 0));
            back.setContentDescription("返回设置");
            back.addView(new ChevronView(this), new LinearLayout.LayoutParams(dp(20), dp(20)));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_SETTINGS); }
            });
            topRow.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView title = tv("高级计划", 22, INK, true);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleLp.leftMargin = dp(10);
            topRow.addView(title, titleLp);
            col.addView(topRow);
            addSpace(col, 6);
            col.addView(tv("训练日和休息日分开定，或者按高/中/低碳循环。", 12.5f, MUTED, false));
            addSpace(col, 14);

            // 模式
            LinearLayout c1 = card();
            c1.addView(labelHint("怎么排", "可以随时换"));
            addSpace(c1, 6);
            final int[] modeSel = {simple ? 0 : ("cycle".equals(mode) ? 2 : 1)};
            c1.addView(choiceGroup(new String[]{"单一目标", "训练/休息", "碳循环"}, modeSel[0], modeSel,
                    new Runnable() {
                        @Override public void run() {
                            try {
                                planEdit.put("mode",
                                        modeSel[0] == 0 ? "simple" : (modeSel[0] == 1 ? "training_rest" : "cycle"));
                            } catch (Exception ignored) {
                            }
                            rerenderPlan();
                        }
                    }));
            addSpace(c1, 6);
            c1.addView(tv(simple ? "每天用同一套目标，最省心。"
                    : "cycle".equals(mode) ? "高/中/低碳日交替，训练日多碳水、休息日少碳水。"
                    : "练的日子多吃碳水，休息日少吃；蛋白基本不变。", 12, MUTED, false));
            col.addView(c1);

            if (!simple) {
                // 一周安排
                LinearLayout c2 = card();
                c2.addView(labelHint("一周怎么排", "点方块切换"));
                addSpace(c2, 8);
                final JSONArray week = planEdit.optJSONArray("week");
                if (week == null || week.length() != 7) {
                    JSONArray fixed = new JSONArray();
                    for (int i = 0; i < 7; i++) fixed.put(allowed[i % allowed.length]);
                    planEdit.put("week", fixed);
                }
                final JSONArray wk = planEdit.optJSONArray("week");
                LinearLayout row = horizontal();
                String[] wd = {"一", "二", "三", "四", "五", "六", "日"};
                int todayIdx = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;
                final LinearLayout[] cells = new LinearLayout[7];
                final TextView[] dayTexts = new TextView[7];
                final TextView[] typeTexts = new TextView[7];
                final TextView[] weekSum = new TextView[1];
                for (int i = 0; i < 7; i++) {
                    final int idx = i;
                    String cur = wk.optString(i, allowed[0]);
                    LinearLayout cell = vert();
                    cell.setGravity(Gravity.CENTER);
                    cell.setPadding(0, dp(6), 0, dp(6));
                    TextView d = tv(wd[i], 10, MUTED, false);
                    d.setGravity(Gravity.CENTER);
                    TextView t = tv(shortType(cur), 12, MUTED, false);
                    t.setGravity(Gravity.CENTER);
                    cell.addView(d);
                    cell.addView(t);
                    cells[i] = cell;
                    dayTexts[i] = d;
                    typeTexts[i] = t;
                    paintWeekCell(cell, d, t, cur, idx == todayIdx);
                    cell.setClickable(true);
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            try {
                                String cur = wk.optString(idx, allowed[0]);
                                int k = indexOf(allowed, cur);
                                String next = allowed[(k + 1) % allowed.length];
                                wk.put(idx, next);
                                planEdit.put("week", wk);
                                paintWeekCell(cells[idx], dayTexts[idx], typeTexts[idx],
                                        next, idx == todayIdx);
                                weekSum[0].setText(weekSummary(wk, allowed));
                            } catch (Exception ignored) {
                            }
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    lp.setMargins(dp(2), 0, dp(2), 0);
                    row.addView(cell, lp);
                }
                c2.addView(row);
                addSpace(c2, 6);
                weekSum[0] = tv(weekSummary(wk, allowed), 12, MUTED, false);
                c2.addView(weekSum[0]);
                col.addView(c2);

                // 每档目标
                for (int t = 0; t < allowed.length; t++) {
                    final String key = allowed[t];
                    JSONObject d = planEdit.optJSONObject("days");
                    if (d == null) d = new JSONObject();
                    JSONObject tgt = d.optJSONObject(key);
                    if (tgt == null) tgt = new JSONObject();
                    LinearLayout c3 = card();
                    String todayTag = key.equals(wk.optString(todayIdx)) ? "今天用这套" : "";
                    c3.addView(titleRow(dayTypeLabel(key) + "的目标", todayTag));
                    addSpace(c3, 4);
                    EditText[] arr = new EditText[4];
                    arr[0] = addNumField(c3, "热量 kcal", tgt.optDouble("calories"), true);
                    arr[1] = addNumField(c3, "蛋白质 g", tgt.optDouble("protein"), false);
                    arr[2] = addNumField(c3, "碳水 g", tgt.optDouble("carbs"), false);
                    arr[3] = addNumField(c3, "脂肪 g", tgt.optDouble("fats"), false);
                    planInputs.put(key, arr);
                    addSpace(c3, 6);
                    TextView fill = smallBtn("按体重推荐");
                    fill.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            JSONObject def = planDefaults == null ? null : planDefaults.optJSONObject(key);
                            if (def == null) { toast("没有推荐值。"); return; }
                            EditText[] a = planInputs.get(key);
                            if (a == null) return;
                            a[0].setText(String.valueOf((int) def.optDouble("calories")));
                            a[1].setText(fmt(def.optDouble("protein")));
                            a[2].setText(fmt(def.optDouble("carbs")));
                            a[3].setText(fmt(def.optDouble("fats")));
                            toast("已填入按体重算的推荐值。");
                        }
                    });
                    c3.addView(fill);
                    col.addView(c3);
                }
            }

            // 周期
            LinearLayout c4 = card();
            c4.addView(labelHint("一个周期多久", "练 4 周再调一次"));
            addSpace(c4, 6);
            int cw = planEdit.optInt("cycle_weeks", 4);
            String[] weeks = {"1 周", "4 周", "8 周", "12 周"};
            int[] weekVals = {1, 4, 8, 12};
            final int[] cwSel = {Math.max(0, indexOfInt(weekVals, cw))};
            c4.addView(choiceGroup(weeks, cwSel[0], cwSel, new Runnable() {
                @Override public void run() {
                    try {
                        planEdit.put("cycle_weeks", weekVals[cwSel[0]]);
                    } catch (Exception ignored) {
                    }
                }
            }));
            addSpace(c4, 6);
            c4.addView(tv("第 " + currentPlanWeek() + " 周 / 共 " + cw + " 周。每轮结束可以按体重和力量微调，"
                    + "每次别调太多。", 12, MUTED, false));
            col.addView(c4);

            // 预设
            LinearLayout c5 = card();
            c5.addView(titleRow("我的预设", planPresets.length() + " 个"));
            addSpace(c5, 8);
            final EditText nameIn = numEdit("");
            nameIn.setInputType(InputType.TYPE_CLASS_TEXT);
            nameIn.setTextSize(15);
            nameIn.setHint("例如：减脂期 A / 增肌第 1 轮");
            nameIn.setSingleLine(true);
            c5.addView(nameIn);
            addSpace(c5, 8);
            TextView savePreset = smallBtn("存成预设");
            savePreset.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String name = nameIn.getText().toString().trim();
                    if (name.length() == 0) { toast("给预设起个名字。"); return; }
                    JSONObject body = obj("name", name);
                    Api.post("/api/presets", body, new Api.Cb() {
                        @Override public void ok(JSONObject b) { toast("存好了。"); openPlan(); }
                        @Override public void fail(String m) { toast(m); }
                    });
                }
            });
            c5.addView(savePreset);
            if (planPresets.length() > 0) {
                addSpace(c5, 6);
                c5.addView(divider());
                for (int i = 0; i < planPresets.length(); i++) {
                    JSONObject p = planPresets.optJSONObject(i);
                    if (p == null) continue;
                    final int pid = p.optInt("id");
                    LinearLayout row = horizontal();
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(8), 0, dp(8));
                    row.addView(tv(p.optString("name"), 13, INK, false),
                            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView apply = tv("套用", 12, INDIGO, false);
                    apply.setPadding(dp(10), dp(8), dp(10), dp(8));
                    apply.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Api.post("/api/presets/" + pid + "/apply", new JSONObject(), new Api.Cb() {
                                @Override public void ok(JSONObject b) { toast("已套用。"); openPlan(); }
                                @Override public void fail(String m) { toast(m); }
                            });
                        }
                    });
                    row.addView(apply);
                    TextView del = tv("×", 16, MUTED, false);
                    del.setPadding(dp(10), dp(6), dp(4), dp(6));
                    del.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Api.post("/api/presets/" + pid + "/delete", new JSONObject(), new Api.Cb() {
                                @Override public void ok(JSONObject b) { openPlan(); }
                                @Override public void fail(String m) { toast(m); }
                            });
                        }
                    });
                    row.addView(del);
                    c5.addView(row);
                }
            }
            col.addView(c5);

            TextView save = flatAction("保存计划", BRAND);
            save.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { savePlan(); }
            });
            setPagePlain(col, save);
        } catch (Exception ex) {
            showError("数据格式不对：" + ex.getMessage());
        }
    }

    private int indexOfInt(int[] arr, int value) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == value) return i;
        return 0;
    }

    private int currentPlanWeek() {
        try {
            String raw = planEdit.optString("start_date", "");
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
            java.util.Date start = f.parse(raw);
            long days = (System.currentTimeMillis() - start.getTime()) / (24L * 3600 * 1000);
            int weeks = planEdit.optInt("cycle_weeks", 4);
            int w = (int) (days / 7) + 1;
            return Math.max(1, Math.min(Math.max(weeks, 1), w));
        } catch (Exception e) {
            return 1;
        }
    }

    private void savePlan() {
        try {
            JSONObject days = planEdit.optJSONObject("days");
            if (days == null) days = new JSONObject();
            for (java.util.Map.Entry<String, EditText[]> e : planInputs.entrySet()) {
                EditText[] a = e.getValue();
                JSONObject d = new JSONObject();
                d.put("calories", parseIntSafe(a[0].getText().toString(), 0));
                d.put("protein", parseDoubleSafe(a[1].getText().toString(), 0));
                d.put("carbs", parseDoubleSafe(a[2].getText().toString(), 0));
                d.put("fats", parseDoubleSafe(a[3].getText().toString(), 0));
                days.put(e.getKey(), d);
            }
            planEdit.put("days", days);
            Api.post("/api/plan", planEdit, new Api.Cb() {
                @Override public void ok(JSONObject b) {
                    toast("计划已保存，今天的目标跟着变了。");
                    selectTab(TAB_SETTINGS);
                }
                @Override public void fail(String m) { toast(m); }
            });
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 问问

    private void loadAsk() {
        screen = SCREEN_ASK;
        if (navBar != null) navBar.setVisibility(View.VISIBLE);
        renderAsk();
    }

    private static final java.text.SimpleDateFormat HISTORY_TIME =
            new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    /** 连着问的（间隔 15 分钟内）算一组，历史列表按组铺开。 */
    private List<List<JSONObject>> groupHistory(JSONArray items) {
        List<List<JSONObject>> groups = new ArrayList<List<JSONObject>>();
        List<Long> newest = new ArrayList<Long>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            long t = historyTime(it.optString("created_at"));
            int n = groups.size();
            if (n > 0 && t > 0 && newest.get(n - 1) - t <= 15 * 60_000L) {
                groups.get(n - 1).add(it);
                newest.set(n - 1, t);
            } else {
                List<JSONObject> g = new ArrayList<JSONObject>();
                g.add(it);
                groups.add(g);
                newest.add(t);
            }
        }
        return groups;
    }

    private long historyTime(String stamp) {
        try {
            synchronized (HISTORY_TIME) {
                return HISTORY_TIME.parse(stamp).getTime();
            }
        } catch (Exception ignored) {
            return -1;
        }
    }

    private String historyGroupLabel(List<JSONObject> group) {
        String newest = group.get(0).optString("created_at", "");
        String oldest = group.get(group.size() - 1).optString("created_at", "");
        String day = newest.length() >= 10 ? newest.substring(0, 10) : "";
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new java.util.Date());
        String head = day.equals(today) ? "今天"
                : (day.length() >= 10 ? day.substring(5).replace("-", "/") : day);
        String from = newest.length() >= 16 ? newest.substring(11, 16) : "";
        String to = oldest.length() >= 16 ? oldest.substring(11, 16) : "";
        String span = from.equals(to) ? from : from + "–" + to;
        return head + " " + span + "，" + group.size() + " 问";
    }

    private void openAskHistory() {
        Api.get("/api/ask/history", new Api.Cb() {
            @Override public void ok(JSONObject body) {
                JSONArray items = body.optJSONArray("items");
                if (items == null) items = new JSONArray();
                final Dialog d = new Dialog(MainActivity.this);
                d.requestWindowFeature(Window.FEATURE_NO_TITLE);
                LinearLayout box = vert();
                box.setBackground(round(CARD, 22, BORDER));
                box.setPadding(dp(18), dp(16), dp(18), dp(12));
                box.addView(tv("历史问答", 18, INK, true));
                addSpace(box, 4);
                box.addView(tv("连着问的算一组，点其中一问把它放回当前对话。", 11.5f, MUTED, false));
                addSpace(box, 10);

                LinearLayout list = vert();
                if (items.length() == 0) {
                    list.addView(tv("还没有记录。问过之后会自动存这里。", 13, MUTED, false));
                }
                for (final List<JSONObject> group : groupHistory(items)) {
                    LinearLayout g = vert();
                    g.setBackground(round(SOFT, 16, 0));
                    g.setPadding(dp(12), dp(10), dp(12), dp(4));
                    g.addView(tv(historyGroupLabel(group), 10.5f, MUTED, false));
                    addSpace(g, 4);
                    for (final JSONObject it : group) {
                        final int id = it.optInt("id");
                        LinearLayout row = vert();
                        row.setPadding(dp(2), dp(9), dp(2), dp(9));
                        row.setClickable(true);
                        TextView q = tv(it.optString("question", ""), 13.5f, INK, false);
                        q.setTypeface(null, Typeface.BOLD);
                        q.setMaxLines(2);
                        q.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        row.addView(q);
                        TextView a = tv(it.optString("answer", ""), 11.5f, MUTED, false);
                        a.setMaxLines(1);
                        a.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        row.addView(a);
                        if ("action".equals(it.optString("kind"))
                                || "plan".equals(it.optString("kind"))) {
                            addSpace(row, 3);
                            row.addView(tv("• 改了设置或计划", 10.5f, INDIGO, false));
                        }
                        View sep = new View(MainActivity.this);
                        sep.setBackground(round(0xFFD6DDD9, 1, 0));
                        row.addView(sep, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Api.post("/api/ask/history/" + id + "/load",
                                        new JSONObject(), new Api.Cb() {
                                            @Override public void ok(JSONObject b) {
                                                askMessages.add(new AskMessage(true,
                                                        b.optString("question")));
                                                askMessages.add(new AskMessage(false,
                                                        b.optString("answer")));
                                                d.dismiss();
                                                renderAsk();
                                            }
                                            @Override public void fail(String m) { toast(m); }
                                        });
                            }
                        });
                        g.addView(row, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
                    }
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.bottomMargin = dp(10);
                    list.addView(g, lp);
                }
                ScrollView sv = new ScrollView(MainActivity.this);
                sv.setVerticalScrollBarEnabled(false);
                sv.addView(list, new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                box.addView(sv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(420)));
                addSpace(box, 8);
                TextView close = tv("关闭", 13, MUTED, false);
                close.setGravity(Gravity.CENTER);
                close.setPadding(0, dp(10), 0, dp(4));
                close.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { d.dismiss(); }
                });
                box.addView(close);
                d.setContentView(box);
                d.show();
                Window w = d.getWindow();
                if (w != null) {
                    w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    w.setDimAmount(0.34f);
                    w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f),
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    w.setGravity(Gravity.CENTER);
                }
            }
            @Override public void fail(String m) { toast(m); }
        });
    }

    private void askChips(LinearLayout col, String label, String[] samples) {
        col.addView(tv(label, 11, MUTED, false));
        addSpace(col, 8);
        for (String s : samples) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            row.setBackground(round(CARD, 14, BORDER));
            row.setClickable(true);
            row.setPressed(false);
            row.addView(tv(s, 13, INK, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv("›", 14, MUTED, false));
            final String sample = s;
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { sendAsk(sample); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            col.addView(row, lp);
        }
    }

    private void renderAsk() {
        LinearLayout col = pageColumn();
        LinearLayout top = vert();
        top.setPadding(dp(16), dp(10), dp(16), dp(6));
        top.setBackgroundColor(BG);
        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("问问", 26, INK, true);
        title.setIncludeFontPadding(false);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView historyBtn = tv("历史 ›", 12, INDIGO, false);
        historyBtn.setPadding(dp(10), dp(8), dp(2), dp(8));
        historyBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAskHistory(); }
        });
        head.addView(historyBtn);
        top.addView(head);
        addSpace(top, 2);
        top.addView(tv("你问它答；也能让它改目标，或粘贴一段训练/饮食计划让它读成预设。",
                12, MUTED, false));

        if (askMessages.isEmpty() && !asking) {
            askChips(col, "可以这样问", new String[]{
                    "我蛋白够吗？",
                    "这周哪天吃得最好？",
                    "周末是不是吃多了？",
                    "外卖认得准吗？",
                    "把目标改成控糖",
                    "QER 三个分是怎么算的？",
                    "我一小时前吃了根香蕉，帮我记一下",
            });
        } else {
            for (AskMessage m : askMessages) {
                col.addView(askBubble(m.mine, m.text));
            }
            if (asking) col.addView(askBubble(false, "正在看…"));
            // 聊上之后快捷入口不能消失，否则只能靠打字，追问反而变难。
            askChips(col, "接着问 / 让它顺手做", new String[]{
                    "QER 三个分是怎么算的？",
                    "我一小时前吃了根香蕉，帮我记一下",
                    "把目标改成控糖",
            });
        }

        addSpace(col, 4);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = softInput("");
        input.setSingleLine(false);
        input.setHint("问点什么，或粘贴一段计划");
        input.setHintTextColor(MUTED);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean enter = event != null
                        && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_SEND || enter) {
                    String t = v.getText().toString().trim();
                    if (t.length() > 0 && !asking) {
                        v.setText("");
                        hideKeyboard(v);
                        sendAsk(t);
                    }
                    return true;
                }
                return false;
            }
        });
        input.setBackground(round(CARD, 14, BORDER));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.rightMargin = dp(8);
        bar.addView(input, inputLp);
        TextView send = tv("发送", 13, INDIGO, false);
        send.setTypeface(null, Typeface.BOLD);
        send.setPadding(dp(12), dp(10), dp(6), dp(10));
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = input.getText().toString().trim();
                if (t.length() == 0) return;
                input.setText("");
                sendAsk(t);
            }
        });
        bar.addView(send);

        setPagePlain(top, col, bar);
        pageScroll.post(new Runnable() {
            @Override public void run() {
                pageScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private View askBubble(boolean mine, String text) {
        LinearLayout wrap = horizontal();
        wrap.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);
        wrap.setPadding(0, dp(5), 0, dp(5));
        TextView t = tv(text, 13.5f, INK, false);
        t.setBackground(round(mine ? ACCENT_BG : CARD, 16, mine ? 0xFFC4D9D0 : BORDER));
        t.setPadding(dp(13), dp(9), dp(13), dp(9));
        t.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.74f));
        wrap.addView(t);
        return wrap;
    }

    private void sendAsk(final String text) {
        askMessages.add(new AskMessage(true, text));
        asking = true;
        renderAsk();
        Api.post("/api/ask", obj("question", text), new Api.Cb() {
            @Override public void ok(JSONObject b) {
                asking = false;
                askMessages.add(new AskMessage(false, b.optString("reply", "……")));
                if ("meal".equals(b.optString("action"))) toast("已补上这一餐，切到「今日」就能看到。");
                renderAsk();
            }
            @Override public void fail(String m) {
                asking = false;
                askMessages.add(new AskMessage(false, "没连上本机服务：" + m));
                renderAsk();
            }
        });
    }

    private void renderSettings(JSONObject o) {
        try {
            JSONObject user = o.getJSONObject("user");
            JSONObject settings = o.getJSONObject("settings");
            JSONObject stats = o.optJSONObject("stats");
            if (stats == null) stats = new JSONObject();

            LinearLayout col = pageColumn();
            addSpace(col, 2);

            // 目标与节奏：选完立刻保存，没有「保存」按钮。
            LinearLayout c1 = card();
            c1.addView(titleRow("目标与节奏", null));
            addSpace(c1, 6);
            c1.addView(labelHint("健康目标", "会同步到今日报告"));
            addSpace(c1, 4);
            String[] goals = {"无特殊", "控脂", "控糖", "增肌减脂"};
            String[] goalKeys = {"none", "low_fat", "low_sugar", "muscle"};
            final int[] goalSel = {indexOf(goalKeys, user.optString("health_constraint", "none"))};
            String[] rhythms = {"三餐规律", "少食多餐", "不固定"};
            String[] rhythmKeys = {"regular", "small_meals", "flexible"};
            final int[] rhythmSel = {indexOf(rhythmKeys, user.optString("meal_rhythm", "regular"))};
            final Runnable saveProfile = new Runnable() {
                @Override public void run() {
                    JSONObject body = obj("health_constraint", goalKeys[goalSel[0]]);
                    put(body, "meal_rhythm", rhythmKeys[rhythmSel[0]]);
                    Api.post("/api/profile", body, new Api.Cb() {
                        @Override public void ok(JSONObject b) { toast("已保存。"); }
                        @Override public void fail(String m) { toast(m); loadSettings(); }
                    });
                }
            };
            c1.addView(choiceGroup(goals, goalSel[0], goalSel, saveProfile));
            addSpace(c1, 10);
            c1.addView(labelHint("吃饭节奏", "少食多餐看间隔；不固定只看总量"));
            addSpace(c1, 4);
            c1.addView(choiceGroup(rhythms, rhythmSel[0], rhythmSel, saveProfile));
            addSpace(c1, 12);
            LinearLayout adv = horizontal();
            adv.setGravity(Gravity.CENTER_VERTICAL);
            adv.setClickable(true);
            adv.setPadding(0, dp(8), 0, dp(4));
            adv.addView(tv("高级计划", 12.5f, INDIGO, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            adv.addView(tv("›", 14, INDIGO, false));
            adv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openPlan(); }
            });
            c1.addView(adv);
            col.addView(c1);

            // 什么时候问
            LinearLayout c2 = card();
            c2.addView(titleRow("询问方式", null));
            addSpace(c2, 4);

            final int[] limitSel = {Math.max(0, Math.min(3, settings.optInt("ask_daily_limit", 2)))};
            final Switch askSw = new Switch(this);
            askSw.setChecked(settings.optBoolean("ask_enabled", true));
            final Switch gapSw = new Switch(this);
            gapSw.setChecked(settings.optBoolean("gap_check_enabled", true));
            final Runnable saveAsk = new Runnable() {
                @Override public void run() {
                    JSONObject body = obj("ask_enabled", askSw.isChecked());
                    put(body, "ask_daily_limit", limitSel[0]);
                    put(body, "gap_check_enabled", gapSw.isChecked());
                    Api.post("/api/settings", body, new Api.Cb() {
                        @Override public void ok(JSONObject b) { toast("已保存。"); }
                        @Override public void fail(String m) { toast(m); loadSettings(); }
                    });
                }
            };
            c2.addView(switchRow("拿不准的时候问我", "关掉后，吃饭时不会再出现确认卡片，识别结果直接算进报告。", askSw));
            c2.addView(switchRow("漏记了一餐时提醒我", "这一天有缺口时，会在今日页问一次。点「没有」就行。", gapSw));

            addSpace(c2, 4);
            c2.addView(labelHint("一天最多问几次", "不回答按识别结果算"));
            addSpace(c2, 4);
            String[] limits = {"不限制", "1 次", "2 次", "3 次"};
            c2.addView(choiceGroup(limits, limitSel[0], limitSel, saveAsk));
            col.addView(c2);

            android.widget.CompoundButton.OnCheckedChangeListener saveAskL =
                    new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(android.widget.CompoundButton v, boolean c) {
                            saveAsk.run();
                        }
                    };
            askSw.setOnCheckedChangeListener(saveAskL);
            gapSw.setOnCheckedChangeListener(saveAskL);

            // 修正记录挪到「用户画像」页，设置里只留一个入口。
            addSpace(col, 2);
            LinearLayout fixEntry = horizontal();
            fixEntry.setGravity(Gravity.CENTER_VERTICAL);
            fixEntry.setPadding(dp(2), dp(10), dp(2), dp(6));
            fixEntry.setClickable(true);
            fixEntry.addView(tv("它一共改过你几次、还拿不准几餐", 11.5f, 0xFF6E7A73, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            fixEntry.addView(tv("看修正记录 ›", 11.5f, INDIGO, false));
            fixEntry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openProfile(); }
            });
            col.addView(fixEntry);

            addSpace(col, 2);
            LinearLayout askEntry = horizontal();
            askEntry.setGravity(Gravity.CENTER_VERTICAL);
            askEntry.setPadding(dp(2), dp(10), dp(2), dp(6));
            askEntry.setClickable(true);
            askEntry.addView(tv("常见问题、改目标、读计划", 11.5f, 0xFF6E7A73, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            askEntry.addView(tv("去「问问」›", 11.5f, INDIGO, false));
            askEntry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(TAB_ASK); }
            });
            col.addView(askEntry);

            // 清空
            LinearLayout c5 = card();
            c5.addView(titleRow("清空演示数据", null));
            addSpace(c5, 4);
            c5.addView(tv("把现在这些餐次和反馈清掉，恢复成最开始那四条演示餐。", 12, MUTED, false));
            addSpace(c5, 6);
            TextView reset = flatAction("清空并恢复", WARN);
            reset.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmReset(); }
            });
            c5.addView(reset);
            col.addView(c5);

            addSpace(col, 4);
            TextView redo = tv("重新走一遍新手引导 ›", 11.5f, 0xFF6E7A73, false);
            redo.setGravity(Gravity.CENTER);
            redo.setPadding(0, dp(10), 0, dp(12));
            redo.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    obKcal = 0;
                    obManual = false;
                    showOnboarding(0);
                }
            });
            col.addView(redo);

            setPage(col);

            // 从餐次卡的「可在设置里永久关闭」进来时，直接滚到询问设置并闪一下边框。
            if (settingsFocus == 1) {
                settingsFocus = 0;
                final View target = c2;
                pageScroll.post(new Runnable() {
                    @Override public void run() {
                        int y = target.getTop() - dp(10);
                        pageScroll.smoothScrollTo(0, Math.max(0, y));
                        target.setBackground(round(0xFFE7F1EC, 20, BRAND));
                        target.postDelayed(new Runnable() {
                            @Override public void run() {
                                target.setBackground(round(CARD, 20, BORDER));
                            }
                        }, 1800);
                    }
                });
            }
        } catch (Exception ex) {
            showError("数据格式不对：" + ex.getMessage());
        }
    }

    private void confirmReset() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(14));
        box.addView(tv("清空演示数据？", 18, INK, true));
        addSpace(box, 8);
        box.addView(tv("现在的餐次、修正记录都会清掉，恢复成最开始那四条演示餐。这个操作不能撤销。", T_BODY, MUTED, false));
        addSpace(box, 12);
        TextView ok = flatAction("清空并恢复", WARN);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                d.dismiss();
                Api.post("/api/reset-demo", new JSONObject(), new Api.Cb() {
                    @Override public void ok(JSONObject b) {
                        toast("演示数据已恢复。");
                        selectTab(TAB_TODAY);
                    }
                    @Override public void fail(String m) { toast(m); }
                });
            }
        });
        box.addView(ok);
        TextView cancel = flatAction("先不清空", MUTED);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(cancel);
        d.setContentView(box);
        box.setAlpha(0f);
        box.setScaleX(0.95f);
        box.setScaleY(0.95f);
        d.show();
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.86f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private View labelHint(String label, String hint) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(tv(label, 14, INK, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView h = tv(hint, 11, MUTED, false);
        h.setGravity(Gravity.RIGHT);
        row.addView(h);
        return row;
    }

    private View switchRow(String title, String hint, Switch sw) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout text = vert();
        text.addView(tv(title, 15, INK, false));
        text.addView(tv(hint, 12, MUTED, false));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        styleSwitch(sw);
        row.addView(sw);
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.toggle(); }
        });
        return row;
    }

    private void styleSwitch(Switch sw) {
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        sw.setThumbTintList(new ColorStateList(states,
                new int[]{BRAND, 0xFFE4EAE6}));
        sw.setTrackTintList(new ColorStateList(states,
                new int[]{0x66D96C4A, BORDER}));
    }

    private View qa(final String question, final String answer) {
        LinearLayout box = vert();
        box.setPadding(0, dp(6), 0, dp(6));
        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView q = tv(question, 14, INK, false);
        q.setTypeface(null, Typeface.BOLD);
        head.addView(q, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView sign = tv("+", 18, MUTED, false);
        head.addView(sign);
        final TextView a = tv(answer, 13, MUTED, false);
        a.setVisibility(View.GONE);
        a.setPadding(0, dp(6), 0, 0);
        head.setClickable(true);
        head.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean show = a.getVisibility() != View.VISIBLE;
                a.setVisibility(show ? View.VISIBLE : View.GONE);
                sign.setText(show ? "−" : "+");
            }
        });
        box.addView(head);
        box.addView(a);
        return box;
    }

    private Spinner spinner(String[] items, int selection) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(adapter);
        sp.setSelection(Math.max(0, Math.min(items.length - 1, selection)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(2);
        sp.setLayoutParams(lp);
        return sp;
    }

    private View choiceGroup(String[] items, int selected, final int[] out) {
        return choiceGroup(items, selected, out, null);
    }

    private View choiceGroup(String[] items, int selected, final int[] out, final Runnable onChange) {
        LinearLayout row = horizontal();
        final TextView[] chips = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView chip = tv(items[i], 11.5f, MUTED, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(5), dp(4), dp(5));
            styleChoice(chip, i == selected);
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (out[0] == idx) return;
                    out[0] = idx;
                    for (int j = 0; j < chips.length; j++) styleChoice(chips[j], j == idx);
                    if (onChange != null) onChange.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            row.addView(chip, lp);
            chips[i] = chip;
        }
        return row;
    }

    private void styleChoice(TextView chip, boolean on) {
        chip.setBackground(round(on ? ACCENT_BG : SOFT, 999, on ? 0xFFC4D9D0 : BORDER));
        chip.setTextColor(on ? BRAND : MUTED);
        chip.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        chip.setAlpha(on ? 1f : 0.9f);
    }

    private int indexOf(String[] arr, String value) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(value)) return i;
        return 0;
    }

    // ---------------------------------------------------------------- 添加一餐（图片识别）

    private void openNewMeal() {
        screen = SCREEN_NEW;
        newStage = 0;
        newKind = "";
        newError = "";
        recogResult = null;
        newImageBytes = null;
        renderNewSource();
    }

    /** 第一步：选来源。收据走收据 OCR，食物照片走食物 VLM。 */
    private void renderNewSource() {
        newStage = 0;
        LinearLayout col = pageColumn();

        TextView crumb = tv("‹ 今日", 14, INDIGO, false);
        crumb.setPadding(0, 0, 0, dp(10));
        crumb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTab(TAB_TODAY); }
        });
        col.addView(crumb);
        col.addView(tv("添加一餐", T_PAGE + 2, INK, true));
        addSpace(col, 4);
        col.addView(tv("拍一张收据或食物照片，自动识别，不用逐项填写。", 14, MUTED, false));
        addSpace(col, 16);

        col.addView(sourceCard("购买收据", "小票、订单截图。识别商户、时间、商品行和金额，再估营养。", "receipt"));
        col.addView(sourceCard("食物照片", "餐盘、包装或外卖。识别菜名、份量、置信度和营养估算。", "food"));

        TextView manual = flatAction("识别不准？手动补记", INDIGO);
        manual.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openManualMeal(); }
        });
        col.addView(manual);

        setPage(col);
    }

    private View sourceCard(final String title, final String desc, final String kind) {
        LinearLayout c = card();
        c.setClickable(true);
        pressable(c);
        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(title, 17, INK, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(tv("选择", 13, BRAND, true));
        c.addView(head);
        addSpace(c, 6);
        c.addView(tv(desc, 13, MUTED, false));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                newKind = kind;
                newError = "";
                newImageBytes = null;
                recogResult = null;
                newStage = 1;
                renderNewPick();
            }
        });
        return c;
    }

    /** 第二步：选图。系统相册（ACTION_OPEN_DOCUMENT）或内置示例图。 */
    private void renderNewPick() {
        newStage = 1;
        LinearLayout col = pageColumn();

        TextView crumb = tv("‹ 换一种来源", 14, INDIGO, false);
        crumb.setPadding(0, 0, 0, dp(10));
        crumb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { renderNewSource(); }
        });
        col.addView(crumb);
        final boolean receipt = "receipt".equals(newKind);
        col.addView(tv(receipt ? "购买收据" : "食物照片", T_PAGE + 2, INK, true));
        addSpace(col, 4);
        col.addView(tv(receipt ? "选一张小票或订单截图，识别商户、商品和金额。"
                : "选一张餐食照片，识别菜名、份量和营养。", 14, MUTED, false));
        addSpace(col, 16);

        if (newError.length() > 0) {
            LinearLayout err = card();
            err.setBackground(round(0xFFF7EAE8, 12, 0xFFE3C4BF));
            err.addView(tv("这次没识别成功", 14, WARN, true));
            addSpace(err, 4);
            err.addView(tv(newError, 12.5f, INK, false));
            col.addView(err);
        }

        LinearLayout c = card();
        TextView fromGallery = btn("从相册选择", true);
        fromGallery.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickImageFromGallery(); }
        });
        c.addView(fromGallery);
        addSpace(c, 8);
        TextView sample = btn(receipt ? "用内置示例收据" : "用内置示例照片", false);
        sample.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { useSampleImage(); }
        });
        c.addView(sample);
        addSpace(c, 10);
        c.addView(tv("支持 JPG / PNG / WebP，单张不超过 8MB。示例图是合成样例，没带图时可以先试一遍。", 11.5f, MUTED, false));
        col.addView(c);

        setPage(col);
    }

    private void pickImageFromGallery() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_PICK_IMAGE);
        } catch (Exception e) {
            toast("打不开系统相册：" + e.getMessage());
        }
    }

    private void useSampleImage() {
        final boolean receipt = "receipt".equals(newKind);
        String asset = receipt ? "samples/receipt_sample.png" : "samples/food_sample.png";
        byte[] data = readAssetBytes(asset);
        if (data == null || data.length == 0) {
            toast("示例图没找到，换从相册选一张。");
            return;
        }
        newImageBytes = data;
        newImageMime = "image/png";
        newImageName = receipt ? "receipt_sample.png" : "food_sample.png";
        recognizeAndPreview();
    }

    private byte[] readAssetBytes(String name) {
        InputStream in = null;
        try {
            in = getAssets().open(name);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_IMAGE) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            byte[] bytes = bos.toByteArray();
            if (bytes.length == 0) { toast("没读到图片，换一张试试。"); return; }
            if (bytes.length > 8 * 1024 * 1024) { toast("图片超过 8MB，换一张小一点的。"); return; }
            String mime = getContentResolver().getType(uri);
            if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
            newImageBytes = bytes;
            newImageMime = mime;
            newImageName = "image/png".equals(mime) ? "photo.png"
                    : "image/webp".equals(mime) ? "photo.webp" : "photo.jpg";
            recognizeAndPreview();
        } catch (Exception e) {
            toast("读取图片失败：" + e.getMessage());
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    /** 第三步：上传到 /api/recognize，按 kind 走对应模型。 */
    private void recognizeAndPreview() {
        newError = "";
        recogResult = null;
        newStage = 2;
        renderNewLoading();
        Api.postMultipart("/api/recognize", newKind, newImageBytes, newImageName, newImageMime,
                new Api.Cb() {
            @Override public void ok(JSONObject body) {
                recogResult = body;
                newStage = 3;
                renderRecognizePreview();
            }
            @Override public void fail(String message) {
                newStage = 1;
                newError = message;
                renderNewPick();
            }
        });
    }

    private void renderNewLoading() {
        LinearLayout col = pageColumn();
        addSpace(col, 40);
        ProgressBar bar = new ProgressBar(this);
        col.addView(bar, new LinearLayout.LayoutParams(dp(32), dp(32)));
        addSpace(col, 18);
        final boolean receipt = "receipt".equals(newKind);
        col.addView(tv(receipt ? "正在识别这张收据" : "正在识别这张照片", 22, INK, true));
        addSpace(col, 6);
        col.addView(tv(receipt ? "走收据识别模型，抽出商户、商品行和金额。"
                : "走食物识别模型，估算菜名、份量和营养。", 13.5f, MUTED, false));
        addSpace(col, 18);
        col.addView(tv("通常几秒钟；模型不可用时会明确告诉你。", 12, MUTED, false));
        setPage(col);
    }

    /** 第四步：结构化预览，可改标题/餐次/时间/营养，确认后落库。 */
    private void renderRecognizePreview() {
        newStage = 3;
        final JSONObject r = recogResult == null ? new JSONObject() : recogResult;
        final boolean receipt = "receipt".equals(newKind);
        final String source = r.optString("source", "model");
        final String model = r.optString("model", "");
        final double conf = r.optDouble("confidence", 0.0);
        final String uncertainty = r.optString("uncertainty", "");
        final JSONArray items = r.optJSONArray("items") == null ? new JSONArray() : r.optJSONArray("items");
        final JSONArray warnings = r.optJSONArray("warnings") == null ? new JSONArray() : r.optJSONArray("warnings");

        LinearLayout col = pageColumn();

        TextView crumb = tv("‹ 重新选图", 14, INDIGO, false);
        crumb.setPadding(0, 0, 0, dp(10));
        crumb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                newImageBytes = null;
                recogResult = null;
                newStage = 1;
                renderNewPick();
            }
        });
        col.addView(crumb);
        col.addView(tv("核对识别结果", T_PAGE + 2, INK, true));
        addSpace(col, 4);
        String sourceLabel = "model".equals(source)
                ? ((receipt ? "收据识别模型" : "食物识别模型") + (model.length() > 0 ? "：" + model : ""))
                : "规则兜底（不是模型输出）";
        col.addView(tv((receipt ? "购买收据" : "食物照片") + "，" + sourceLabel, 12.5f, MUTED, false));
        addSpace(col, 14);

        if (!"model".equals(source)) {
            LinearLayout warn = card();
            warn.setBackground(round(0xFFF7EAE8, 12, 0xFFE3C4BF));
            warn.addView(tv("这次没有拿到模型结果", 14, WARN, true));
            addSpace(warn, 4);
            warn.addView(tv("下面是规则兜底占位，不代表识别结果。请手动填写菜名和营养，或换个时间再试。", 12.5f, INK, false));
            col.addView(warn);
        }

        Bitmap bmp = decodePreview(newImageBytes);
        if (bmp != null) {
            LinearLayout imgCard = card();
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setBackgroundColor(SOFT);
            imgCard.addView(iv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));
            col.addView(imgCard);
        }

        if (receipt) {
            String merchant = r.optString("merchant", "");
            String occurred = r.optString("occurred_at", "");
            double total = r.optDouble("total", 0);
            LinearLayout sum = card();
            sum.addView(titleRow("收据信息", total > 0 ? String.format(Locale.US, "合计 %.2f 元", total) : null));
            addSpace(sum, 6);
            sum.addView(kvLine("商户", merchant.length() > 0 ? merchant : "未识别"));
            sum.addView(kvLine("时间", occurred.length() > 0 ? occurred : "未识别"));
            col.addView(sum);
        }

        LinearLayout c = card();
        c.addView(titleRow("这一餐", "识别置信度 " + Math.round(conf * 100) + "%"));
        addSpace(c, 8);

        c.addView(tv("菜名 / 标题", 12, MUTED, false));
        final EditText title = new EditText(this);
        title.setSingleLine(true);
        String defaultTitle = r.optString("title", "");
        if ("未识别".equals(defaultTitle)) defaultTitle = "";
        title.setText(defaultTitle);
        title.setHint("例如：牛肉面");
        c.addView(title);

        c.addView(tv("哪一餐", 12, MUTED, false));
        String[] types = {"早餐", "午餐", "晚餐", "加餐"};
        final Spinner type = spinner(types, indexOf(types, r.optString("meal_type", "")));
        c.addView(type);

        Calendar now = Calendar.getInstance();
        String defaultTime = String.format(Locale.US, "%02d:%02d",
                now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE));
        String occurred = r.optString("occurred_at", "");
        if (occurred.length() >= 16) defaultTime = occurred.substring(11, 16);
        c.addView(tv("时间", 12, MUTED, false));
        final EditText time = new EditText(this);
        time.setSingleLine(true);
        time.setText(defaultTime);
        c.addView(time);

        addSpace(c, 8);
        c.addView(tv("营养（识别值可以直接改）", 12, MUTED, false));
        LinearLayout m1 = horizontal();
        m1.addView(numFieldPrefill("热量 kcal", String.valueOf(r.optInt("calories", 0))),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        m1.addView(numFieldPrefill("蛋白质 g", fmt(r.optDouble("protein", 0))),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(m1);
        LinearLayout m2 = horizontal();
        m2.addView(numFieldPrefill("碳水 g", fmt(r.optDouble("carbs", 0))),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        m2.addView(numFieldPrefill("脂肪 g", fmt(r.optDouble("fats", 0))),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(m2);
        final EditText etCal = (EditText) ((LinearLayout) m1.getChildAt(0)).getChildAt(1);
        final EditText etPro = (EditText) ((LinearLayout) m1.getChildAt(1)).getChildAt(1);
        final EditText etCarb = (EditText) ((LinearLayout) m2.getChildAt(0)).getChildAt(1);
        final EditText etFat = (EditText) ((LinearLayout) m2.getChildAt(1)).getChildAt(1);
        col.addView(c);

        if (items.length() > 0) {
            LinearLayout ic = card();
            ic.addView(titleRow(receipt ? "商品行" : "识别到的食物", items.length() + " 项"));
            addSpace(ic, 8);
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                LinearLayout row = horizontal();
                row.setGravity(Gravity.CENTER_VERTICAL);
                String name = it.optString("name", "未命名");
                String portion = it.optString("portion", "");
                LinearLayout left = vert();
                left.addView(tv(name, 13.5f, INK, false));
                left.addView(tv((portion.length() > 0 ? portion + "，" : "") + it.optInt("calories", 0) + " kcal",
                        11.5f, MUTED, false));
                row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (receipt) {
                    row.addView(tv(String.format(Locale.US, "%.2f 元", it.optDouble("amount", 0)), 13, INK, false));
                }
                ic.addView(row);
                if (i < items.length() - 1) { addSpace(ic, 6); ic.addView(divider()); addSpace(ic, 6); }
            }
            addSpace(ic, 8);
            ic.addView(tv("入餐后还能在明细里改单项名称、份量或删掉一项。", 11.5f, MUTED, false));
            col.addView(ic);
        }

        if (uncertainty.length() > 0 || warnings.length() > 0 || r.optBoolean("needs_review", false)) {
            LinearLayout nc = card();
            nc.addView(titleRow("拿不准的地方", null));
            addSpace(nc, 6);
            if (uncertainty.length() > 0 && !"model_fallback".equals(uncertainty)) {
                nc.addView(tv("模型提示：" + uncertainty, 12.5f, INK, false));
                addSpace(nc, 4);
            }
            for (int i = 0; i < warnings.length(); i++) {
                String w = warnings.optString(i, "");
                if (w.length() > 0) {
                    nc.addView(tv("• " + w, 12.5f, MUTED, false));
                    addSpace(nc, 2);
                }
            }
            addSpace(nc, 4);
            nc.addView(tv("确认入餐后，如果置信度偏低，会再问你一次；答错也能撤回。", 11.5f, MUTED, false));
            col.addView(nc);
        }

        LinearLayout actions = card();
        final TextView confirm = btn("确认记入这一餐", true);
        confirm.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = title.getText().toString().trim();
                if (t.length() == 0) { toast("先确认菜名。"); return; }
                double calVal = parseDouble(etCal.getText().toString().trim());
                if (calVal <= 0) { toast("先填一个热量再记。"); return; }
                JSONObject body = new JSONObject();
                put(body, "kind", newKind);
                put(body, "title", t);
                put(body, "meal_type", type.getSelectedItem().toString());
                put(body, "eaten_time", time.getText().toString().trim());
                put(body, "calories", (int) Math.round(calVal));
                putNum(body, "protein", etPro.getText().toString().trim(), false);
                putNum(body, "carbs", etCarb.getText().toString().trim(), false);
                putNum(body, "fats", etFat.getText().toString().trim(), false);
                put(body, "confidence", r.optDouble("confidence", 0.8));
                put(body, "uncertainty", r.optString("uncertainty", ""));
                put(body, "recognition_source", r.optString("source", "model"));
                put(body, "model", r.optString("model", ""));
                put(body, "note", r.optString("note", ""));
                put(body, "items", items);
                confirm.setEnabled(false);
                confirm.setText("正在记入…");
                Api.post("/api/meals/from-image", body, new Api.Cb() {
                    @Override public void ok(JSONObject b) {
                        toast("已记入这一餐。");
                        openMeal(b.optInt("meal_id"));
                    }
                    @Override public void fail(String m) {
                        confirm.setEnabled(true);
                        confirm.setText("确认记入这一餐");
                        toast(m);
                    }
                });
            }
        });
        actions.addView(confirm);
        addSpace(actions, 6);
        TextView retry = flatAction("重新选图", INDIGO);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                newImageBytes = null;
                recogResult = null;
                newStage = 1;
                renderNewPick();
            }
        });
        actions.addView(retry);
        col.addView(actions);

        setPage(col);
    }

    private View numFieldPrefill(String label, String value) {
        LinearLayout box = vert();
        box.setPadding(dp(3), dp(4), dp(3), dp(4));
        box.addView(tv(label, 11, MUTED, false));
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setSingleLine(true);
        et.setText(value);
        box.addView(et);
        return box;
    }

    private View kvLine(String k, String v) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(tv(k, 12.5f, MUTED, false),
                new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(tv(v, 13.5f, INK, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        row.setLayoutParams(lp);
        return row;
    }

    private Bitmap decodePreview(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 720 || bounds.outHeight / sample > 720) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        } catch (Exception e) {
            return null;
        }
    }

    private double parseDouble(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    // ---------------------------------------------------------------- 手动补记

    /** 旧的手动补一餐表单：图片识别不准或没拍照时的兜底入口。 */
    private void openManualMeal() {
        screen = SCREEN_NEW;
        newStage = 0;
        LinearLayout col = pageColumn();

        TextView crumb = tv("‹ 今日", 14, INDIGO, false);
        crumb.setPadding(0, 0, 0, dp(10));
        crumb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectTab(TAB_TODAY); }
        });
        col.addView(crumb);
        col.addView(tv("手动补记", 26, INK, true));
        addSpace(col, 4);
        col.addView(tv("识别不准或没拍照时，在这里手动补一条。", 14, MUTED, false));
        addSpace(col, 14);

        LinearLayout c = card();
        c.addView(tv("时间", 12, MUTED, false));
        final EditText time = new EditText(this);
        Calendar cal = Calendar.getInstance();
        time.setText(String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)));
        time.setSingleLine(true);
        c.addView(time);

        c.addView(tv("哪一餐", 12, MUTED, false));
        final Spinner type = spinner(new String[]{"早餐", "午餐", "晚餐", "加餐"}, 3);
        c.addView(type);

        c.addView(tv("吃了什么", 12, MUTED, false));
        final EditText title = new EditText(this);
        title.setHint("例如：牛肉面");
        title.setSingleLine(true);
        c.addView(title);

        c.addView(tv("在哪吃的", 12, MUTED, false));
        final Spinner source = spinner(new String[]{"自己做", "食堂", "饭店", "外卖", "其他"}, 0);
        c.addView(source);

        addSpace(c, 8);
        c.addView(tv("营养（不确定就空着，按常见一份估）", 12, MUTED, false));
        LinearLayout m1 = horizontal();
        m1.addView(numField("热量 kcal"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        m1.addView(numField("蛋白质 g"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(m1);
        LinearLayout m2 = horizontal();
        m2.addView(numField("碳水 g"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        m2.addView(numField("脂肪 g"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(m2);
        // 实际输入框跟标签是分开的，这里把标签下面的输入框接上
        final EditText etCal = (EditText) ((LinearLayout) m1.getChildAt(0)).getChildAt(1);
        final EditText etPro = (EditText) ((LinearLayout) m1.getChildAt(1)).getChildAt(1);
        final EditText etCarb = (EditText) ((LinearLayout) m2.getChildAt(0)).getChildAt(1);
        final EditText etFat = (EditText) ((LinearLayout) m2.getChildAt(1)).getChildAt(1);

        addSpace(c, 12);
        TextView submit = flatAction("补上这一餐", BRAND);
        submit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = title.getText().toString().trim();
                if (t.length() == 0) { toast("先写吃了什么。"); return; }
                JSONObject body = obj("title", t);
                put(body, "eaten_time", time.getText().toString().trim());
                put(body, "meal_type", type.getSelectedItem().toString());
                put(body, "source", source.getSelectedItem().toString());
                putNum(body, "calories", etCal.getText().toString().trim(), true);
                putNum(body, "protein", etPro.getText().toString().trim(), false);
                putNum(body, "carbs", etCarb.getText().toString().trim(), false);
                putNum(body, "fats", etFat.getText().toString().trim(), false);
                Api.post("/api/meals/new", body, new Api.Cb() {
                    @Override public void ok(JSONObject b) {
                        toast("已补上这一餐，报告已经更新。");
                        openMeal(b.optInt("meal_id"));
                    }
                    @Override public void fail(String m) { toast(m); }
                });
            }
        });
        c.addView(submit);
        col.addView(c);

        setPage(col);
    }

    private View numField(String label) {
        LinearLayout box = vert();
        box.setPadding(dp(3), dp(4), dp(3), dp(4));
        box.addView(tv(label, 11, MUTED, false));
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setSingleLine(true);
        box.addView(et);
        return box;
    }

    private void putNum(JSONObject o, String key, String text, boolean integer) {
        if (text.length() == 0) return;
        try {
            if (integer) o.put(key, Integer.parseInt(text));
            else o.put(key, Double.parseDouble(text));
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- 通用 UI

    private View qerHelpIcon() {
        TextView t = tv("?", 9.5f, MUTED, false);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0f, 1f);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(SOFT, 999, BORDER));
        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(t, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(32), dp(32));
        lp.leftMargin = dp(2);
        wrap.setLayoutParams(lp);
        wrap.setClickable(true);
        wrap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showQerHelp(); }
        });
        return wrap;
    }

    private void showQerHelp() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vert();
        box.setBackground(round(CARD, 22, BORDER));
        box.setPadding(dp(20), dp(18), dp(20), dp(14));

        // 内容变长后必须限高，否则 wrap_content 的 ScrollView 会吃满整屏，把「知道了」挤成 0 高。
        final LinearLayout body = vert();
        body.addView(tv("QER 是什么？", 18, INK, true));
        addSpace(body, 6);
        body.addView(tv("给每餐打的三个分，各满分 100。只按记上的餐算，没记上的不扣分。", 12, MUTED, false));
        addSpace(body, 12);
        body.addView(qerHelpRow("Q", "质量", "每餐按菜库质量分、用热量加权：加工越重、蛋白越稀，分越低。", BRAND));
        addSpace(body, 8);
        body.addView(qerHelpRow("E", "能量", "全天热量离预算差多少：差 10% 扣 12 分，超了缺了都扣。", SAGE));
        addSpace(body, 8);
        body.addView(qerHelpRow("R", "节律", "基准 88：没早餐 −13，末餐过 21:30 −9，一天只两餐 −12，两餐间隔超 6 小时 −8。", INDIGO));

        addSpace(body, 14);
        body.addView(divider());
        addSpace(body, 12);
        TextView ruleHead = tv("详细规则", 13, INK, false);
        ruleHead.setTypeface(null, Typeface.BOLD);
        body.addView(ruleHead);
        addSpace(body, 8);
        body.addView(qerRule("Q 质量", "每餐先取菜库质量分（0-100，按加工程度、蛋白密度、蔬菜与全谷占比打）："
                + "一餐内按各食材热量加权，一天再按各餐热量加权，夹到 42-96。"
                + "手动补的餐没有菜库分，就按蛋白密度、脂肪供能比、碳水占比和来源现算。", BRAND));
        addSpace(body, 8);
        body.addView(qerRule("E 能量", "按天算：100 −（全天热量 − 预算）的绝对值 ÷ 预算 × 120，夹到 40-98。"
                + "预算取你当前目标的总热量。单餐则看它落在该餐次推荐区间内没有："
                + "早餐 280-520、午餐 520-780、晚餐 420-680、加餐 80-260 kcal。", SAGE));
        addSpace(body, 8);
        body.addView(qerRule("R 节律", "基准 88 分，命中一条扣一条：没吃早餐 −13、最后一餐在 21:30 之后 −9、"
                + "全天只吃 2 餐或更少 −12、相邻两餐间隔超过 6 小时 −8；夹到 38-97。"
                + "另有 ±4 分的记录抖动，同一天反复看不会变。", INDIGO));
        addSpace(body, 8);
        body.addView(qerRule("综合分", "（Q + E + R）÷ 3。三天以上的趋势按天算完再平均，整天没有记录的不计入平均。", MUTED));
        addSpace(body, 10);

        int innerW = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f) - dp(40);
        body.measure(View.MeasureSpec.makeMeasureSpec(innerW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int cap = (int) (getResources().getDisplayMetrics().heightPixels * 0.74f);
        int scrollH = Math.min(body.getMeasuredHeight(), cap);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, scrollH));

        TextView close = tv("知道了", 13, MUTED, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dp(10), 0, dp(2));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        box.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(box);
        box.setAlpha(0f);
        box.setScaleX(0.95f);
        box.setScaleY(0.95f);
        d.show();
        box.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.32f);
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
    }

    private View qerHelpRow(String key, String name, String desc, int color) {
        LinearLayout row = horizontal();
        TextView k = tv(key, 12, Color.WHITE, false);
        k.setTypeface(null, Typeface.BOLD);
        k.setGravity(Gravity.CENTER);
        k.setBackground(round(color, 999, 0));
        row.addView(k, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout txt = vert();
        TextView n = tv(name, 13.5f, INK, false);
        n.setTypeface(null, Typeface.BOLD);
        txt.addView(n);
        txt.addView(tv(desc, 11.5f, MUTED, false));
        LinearLayout.LayoutParams txtLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txtLp.leftMargin = dp(10);
        row.addView(txt, txtLp);
        return row;
    }

    private View qerRule(String label, String text, int color) {
        LinearLayout b = vert();
        TextView n = tv(label, 11.5f, color, false);
        n.setTypeface(null, Typeface.BOLD);
        n.setIncludeFontPadding(false);
        b.addView(n);
        TextView body = tv(text, 11.5f, INK, false);
        body.setLineSpacing(0f, 1.18f);
        body.setIncludeFontPadding(false);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.leftMargin = dp(11);
        bLp.topMargin = dp(2);
        b.addView(body, bLp);
        return b;
    }

    private View insightBlock(String label, String text) {
        LinearLayout b = vert();
        b.setBackground(round(SOFT, 10, 0));
        b.setPadding(dp(12), dp(9), dp(12), dp(9));
        b.addView(tv(label, 11, MUTED, false));
        addSpace(b, 2);
        b.addView(tv(text.length() > 0 ? text : "—", 12.5f, INK, false));
        return b;
    }

    private View titleRow(String title, String chipText) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = tv(title, 16, INK, true);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (chipText != null && chipText.length() > 0) {
            TextView c = tv(chipText, 11, MUTED, false);
            c.setPadding(dp(8), 0, 0, 0);
            row.addView(c);
        }
        return row;
    }

    private TextView badge(String text) {
        TextView t = tv(text, 11, MUTED, false);
        t.setBackground(round(0xFFE4EAE6, 8, 0));
        t.setPadding(dp(9), dp(4), dp(9), dp(4));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = vert();
        c.setBackground(round(CARD, 14, BORDER));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout vert() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        v.setLayoutParams(lp);
        return v;
    }

    private View dot(int color, int sizeDp) {
        View v = new View(this);
        v.setBackground(round(color, 999, 0));
        return v;
    }

    private TextView tv(String text, float sp, int color, boolean serif) {
        TextView t;
        if (serif) {
            // 标题统一用无衬线粗体：暖底 + 高对比衬线标题是模板感最重的一类。
            t = new TextView(this);
            t.setTypeface(sansBoldFace);
        } else {
            t = new TextView(this);
            t.setTypeface(sansFace);
        }
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    private class MixedTextView extends TextView {
        private Typeface lat;
        private Typeface cjk;

        MixedTextView(Context c) {
            super(c);
        }

        void setFaces(Typeface latin, Typeface cjk) {
            this.lat = latin;
            this.cjk = cjk;
            CharSequence cur = super.getText();
            if (cur != null) super.setText(mix(cur), BufferType.SPANNABLE);
        }

        @Override
        public void setText(CharSequence text, BufferType type) {
            if (lat == null || cjk == null) {
                super.setText(text, type);
                return;
            }
            super.setText(mix(text), BufferType.SPANNABLE);
        }

        private CharSequence mix(CharSequence src) {
            if (src == null) return null;
            SpannableStringBuilder sb = new SpannableStringBuilder(src);
            int n = src.length();
            int i = 0;
            while (i < n) {
                int cp = Character.codePointAt(src, i);
                boolean latin = cp < 0x2E80;
                int j = i + Character.charCount(cp);
                while (j < n) {
                    int c2 = Character.codePointAt(src, j);
                    if ((c2 < 0x2E80) != latin) break;
                    j += Character.charCount(c2);
                }
                Typeface face = latin ? lat : cjk;
                if (face != null) {
                    sb.setSpan(new FaceSpan(face), i, j, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                i = j;
            }
            return sb;
        }
    }

    private static class FaceSpan extends MetricAffectingSpan {
        private final Typeface face;

        FaceSpan(Typeface face) {
            this.face = face;
        }

        @Override
        public void updateMeasureState(TextPaint p) {
            p.setTypeface(face);
        }

        @Override
        public void updateDrawState(TextPaint p) {
            p.setTypeface(face);
        }
    }

    private TextView btn(String text, boolean primary) {
        TextView t = tv(text, 14, primary ? 0xFFFFFFFF : INK, primary);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(11), dp(16), dp(11));
        t.setBackground(primary ? round(BRAND, 12, 0) : round(CARD, 12, BORDER));
        t.setClickable(true);
        t.setFocusable(true);
        pressable(t);
        return t;
    }

    /** 通栏文字按钮：不再给按钮画框，跟弹窗底部那个「关闭」一个长相。 */
    private TextView flatAction(String text, int color) {
        TextView t = tv(text, 14, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(13), dp(6), dp(13));
        t.setClickable(true);
        t.setFocusable(true);
        pressable(t);
        return t;
    }

    private TextView smallBtn(String text) {        TextView t = tv(text, 12, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(9), dp(6), dp(9));
        t.setBackground(round(CARD, 10, BORDER));
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        t.setLayoutParams(lp);
        pressable(t);
        return t;
    }

    private GradientDrawable round(int color, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp >= 999 ? dp(999) : dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private void addSpace(LinearLayout parent, int dp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(dp)));
    }

    private int dp(int value) {
        return Math.round(value * density);
    }

    private String fmt(double v) {
        if (Math.abs(v - Math.round(v)) < 0.05) return String.valueOf(Math.round(v));
        return String.format(Locale.US, "%.1f", v);
    }

    /** 后端给的错误原因拼成一句可读的话；没有原因就只留前半句。 */
    private String tipOf(String reason) {
        String r = reason == null ? "" : reason.trim();
        return r.length() == 0 ? "" : "：" + r;
    }

    private JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            put(o, String.valueOf(kv[i]), kv[i + 1]);
        }
        return o;
    }

    private void put(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() {
        if (screen == SCREEN_NEW) {
            if (newStage == 1 || newStage == 3) { renderNewSource(); return; }
            loadToday();
            return;
        }
        if (screen == SCREEN_MEAL) {
            loadToday();
            return;
        }
        if (activeTab != TAB_TODAY) {
            selectTab(TAB_TODAY);
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- 分享卡片

    private void shareMealCard(JSONObject meal) {
        try {
            int W = 1080, H = 1080;
            Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.drawColor(BG);

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(CARD);
            c.drawRoundRect(new RectF(56, 56, W - 56, H - 56), 56, 56, p);

            final float padL = 104f;
            final float padR = W - 104f;
            final float contentW = padR - padL;

            p.setTypeface(sansBoldFace);
            p.setTextSize(34);
            p.setColor(BRAND);
            c.drawText("◎", padL, 170, p);
            p.setTypeface(sansBoldFace);
            p.setTextSize(36);
            p.setColor(INK);
            c.drawText("MealLoop", padL + 44, 172, p);

            p.setTypeface(sansFace);
            p.setTextSize(26);
            p.setColor(MUTED);
            p.setTextAlign(Paint.Align.RIGHT);
            String dateText = meal.optString("date") + "，" + meal.optString("meal_type");
            c.drawText(dateText, padR, 170, p);
            p.setTextAlign(Paint.Align.LEFT);

            p.setColor(BORDER);
            p.setStrokeWidth(2);
            c.drawLine(padL, 210, padR, 210, p);

            p.setColor(INK);
            p.setTypeface(sansBoldFace);
            p.setTextSize(76);
            float afterTitle = drawCardText(c, meal.optString("title"), p, padL, 322, contentW, 2, 94);

            String src = meal.optString("source", "");
            String metaLine = meal.optString("time") + (src.length() > 0 ? "，" + src : "");
            p.setTypeface(sansFace);
            p.setTextSize(28);
            p.setColor(MUTED);
            float metaY = afterTitle + 24;
            c.drawText(metaLine, padL, metaY, p);

            float kcalY = Math.max(metaY + 140, 660f);
            p.setColor(INK);
            p.setTypeface(sansBoldFace);
            p.setTextSize(150);
            String kcal = String.valueOf(meal.optInt("calories"));
            c.drawText(kcal, padL, kcalY, p);
            float kcalW = p.measureText(kcal);
            p.setTypeface(sansFace);
            p.setTextSize(30);
            p.setColor(MUTED);
            c.drawText("kcal", padL + kcalW + 12, kcalY - 4, p);

            float labelY = kcalY + 86;
            float valueY = labelY + 54;
            String[] labels = {"蛋白质", "碳水", "脂肪"};
            String[] values = {
                    fmt(meal.optDouble("protein")) + "g",
                    fmt(meal.optDouble("carbs")) + "g",
                    fmt(meal.optDouble("fat", meal.optDouble("fats"))) + "g"};
            int[] colors = {BRAND, SAGE, INDIGO};
            float colW = contentW / 3f;
            for (int i = 0; i < 3; i++) {
                float x = padL + i * colW;
                p.setColor(colors[i]);
                c.drawCircle(x + 6, labelY - 10, 6, p);
                p.setColor(MUTED);
                p.setTypeface(sansFace);
                p.setTextSize(24);
                c.drawText(labels[i], x + 22, labelY, p);
                p.setColor(INK);
                p.setTextSize(42);
                c.drawText(values[i], x + 22, valueY, p);
            }

            p.setColor(BRAND);
            c.drawCircle(padL + 6, 966, 6, p);
            p.setColor(0xFF8A9690);
            p.setTextSize(22);
            c.drawText("MealLoop，吃完就有报告", padL + 22, 974, p);

            final File dir = new File(getCacheDir(), "share");
            if (!dir.exists()) dir.mkdirs();
            final Bitmap card = bmp;

            final Dialog dlg = new Dialog(this);
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout box = vert();
            box.setBackground(round(CARD, 22, BORDER));
            box.setPadding(dp(12), dp(12), dp(12), dp(8));
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(card);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            box.addView(iv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, dp(2));
            TextView saveGal = tv("保存到相册", 12.5f, INDIGO, false);
            saveGal.setGravity(Gravity.CENTER);
            saveGal.setPadding(0, dp(10), 0, dp(10));
            saveGal.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { saveCardToGallery(card); }
            });
            row.addView(saveGal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView send = tv("分享", 13, INDIGO, false);
            send.setTypeface(null, Typeface.BOLD);
            send.setGravity(Gravity.CENTER);
            send.setPadding(0, dp(10), 0, dp(10));
            send.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        File out = new File(dir, "meal-" + System.currentTimeMillis() + ".png");
                        FileOutputStream fos = new FileOutputStream(out);
                        card.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        fos.close();
                        Uri uri = ShareFileProvider.uriFor(out);
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("image/png");
                        intent.putExtra(Intent.EXTRA_STREAM, uri);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        dlg.dismiss();
                        startActivity(Intent.createChooser(intent, "分享这一餐"));
                    } catch (Exception e) {
                        toast("分享失败：" + e.getMessage());
                    }
                }
            });
            row.addView(send, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView cancel = tv("取消", 13, MUTED, false);
            cancel.setGravity(Gravity.CENTER);
            cancel.setPadding(0, dp(10), 0, dp(10));
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); }
            });
            row.addView(cancel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(row);
            dlg.setContentView(box);
            dlg.show();
            Window dw = dlg.getWindow();
            if (dw != null) {
                dw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                dw.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                dw.setDimAmount(0.36f);
                dw.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.84f),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                dw.setGravity(Gravity.CENTER);
            }
        } catch (Exception e) {
            toast("生成卡片失败：" + e.getMessage());
        }
    }

    private float drawCardText(Canvas c, String text, Paint p, float x, float y,
                               float maxWidth, int maxLines, float lineHeight) {
        if (text == null) text = "";
        int start = 0;
        int lines = 0;
        while (start < text.length() && lines < maxLines) {
            int count = p.breakText(text, start, text.length(), true, maxWidth, null);
            if (count <= 0) break;
            int end = Math.min(text.length(), start + count);
            boolean last = lines == maxLines - 1 && end < text.length();
            String line = last ? text.substring(start, Math.max(start, end - 1)) + "…"
                    : text.substring(start, end);
            c.drawText(line, x, y, p);
            start = end;
            lines++;
            y += lineHeight;
        }
        return y;
    }

    private void saveCardToGallery(Bitmap card) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME,
                        "mealloop-" + System.currentTimeMillis() + ".png");
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/MealLoop");
                Uri uri = getContentResolver().insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) {
                    toast("保存失败。");
                    return;
                }
                OutputStream os = getContentResolver().openOutputStream(uri);
                card.compress(Bitmap.CompressFormat.PNG, 100, os);
                if (os != null) os.close();
                toast("已保存到相册 Pictures/MealLoop。");
                return;
            }
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                pendingSaveCard = card;
                requestPermissions(
                        new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1001);
                return;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "MealLoop");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "mealloop-" + System.currentTimeMillis() + ".png");
            FileOutputStream fos = new FileOutputStream(out);
            card.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            android.media.MediaScannerConnection.scanFile(this,
                    new String[]{out.getAbsolutePath()}, new String[]{"image/png"}, null);
            toast("已保存到相册 Pictures/MealLoop。");
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 1001) return;
        if (results.length > 0
                && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                && pendingSaveCard != null) {
            saveCardToGallery(pendingSaveCard);
        } else {
            toast("没有存储权限，存不了相册。");
        }
        pendingSaveCard = null;
    }

    private void toast(String message) {
        View root = getWindow().getDecorView().findViewById(android.R.id.content);
        if (!(root instanceof ViewGroup)) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        final ViewGroup host = (ViewGroup) root;
        final TextView tip = new TextView(this);
        tip.setText(message);
        tip.setTextSize(13);
        tip.setTextColor(Color.WHITE);
        tip.setBackground(round(0xE61E1C18, 999, 0));
        tip.setPadding(dp(16), dp(10), dp(16), dp(10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(96);
        tip.setLayoutParams(lp);
        tip.setAlpha(0f);
        tip.setTranslationY(dp(12));
        host.addView(tip);
        tip.animate().alpha(1f).translationY(0f).setDuration(180).start();
        tip.postDelayed(new Runnable() {
            @Override public void run() {
                tip.animate().alpha(0f).translationY(dp(12)).setDuration(180)
                        .withEndAction(new Runnable() {
                            @Override public void run() { host.removeView(tip); }
                        }).start();
            }
        }, 2200);
    }

    // ---------------------------------------------------------------- 图标

    private class IconView extends View {
        private final int type;
        private int color = MUTED;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(android.content.Context context, int type) {
            super(context);
            this.type = type;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(1.7f);
        }

        void setIconColor(int c) {
            color = c;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float s = getWidth() / 24f;
            canvas.save();
            canvas.scale(s, s);
            p.setColor(color);

            if (type == 0) {
                canvas.drawArc(new android.graphics.RectF(4, 10, 20, 22), 0, 180, false, p);
                canvas.drawLine(9, 8, 9, 4, p);
                canvas.drawLine(13, 8, 13, 4, p);
            } else if (type == 1) {
                canvas.drawLine(5, 19, 5, 12, p);
                canvas.drawLine(12, 19, 12, 6, p);
                canvas.drawLine(19, 19, 19, 14, p);
                canvas.drawLine(3, 19, 21, 19, p);
            } else if (type == 2) {
                // 对话气泡
                canvas.drawRoundRect(new android.graphics.RectF(4, 5, 20, 16), 4, 4, p);
                canvas.drawLine(8, 16, 7, 20, p);
                canvas.drawLine(7, 20, 12, 16, p);
            } else {
                canvas.drawLine(4, 8, 13, 8, p);
                canvas.drawLine(17, 8, 20, 8, p);
                canvas.drawCircle(15, 8, 2, p);
                canvas.drawLine(4, 16, 8, 16, p);
                canvas.drawLine(12, 16, 20, 16, p);
                canvas.drawCircle(10, 16, 2, p);
            }
            canvas.restore();
        }
    }
}
