package com.mealloop.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 原生客户端到 FastAPI 的薄封装。
 *
 * BASE / TOKEN 都是构建期注入的：值来自 build/gen/com/mealloop/app/BuildConfig.java，
 * 由 build-apk.ps1 按 -Base / -Token 生成，源码树里不保存固定值。
 */
public final class Api {
    /** 后端地址：本地演示是 http://127.0.0.1:8010，云端版是 https://<部署域名>。 */
    public static final String BASE = BuildConfig.BASE;

    /** 访问口令：空 = 不带头（本地演示）；非空 = 每个请求都带 X-MealLoop-Token。 */
    private static final String TOKEN = BuildConfig.TOKEN;

    public interface Cb {
        void ok(JSONObject body);
        void fail(String message);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Api() {}

    public static void get(final String path, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject body = request("GET", path, null);
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.ok(body); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.fail(readable(e)); }
                    });
                }
            }
        });
    }

    public static void post(final String path, final JSONObject body, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject out = request("POST", path, body);
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.ok(out); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.fail(readable(e)); }
                    });
                }
            }
        });
    }

    /**
     * multipart/form-data 上传：给 /api/recognize 用。
     * 表单字段 kind=receipt|food，文件字段 file（带文件名与 MIME）。
     * 识别要走模型，读超时放宽到 60 秒。
     */
    public static void postMultipart(final String path, final String kind, final byte[] image,
                                     final String filename, final String mime, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject out = requestMultipart(path, kind, image, filename, mime);
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.ok(out); }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() { cb.fail(readable(e)); }
                    });
                }
            }
        });
    }

    private static JSONObject requestMultipart(String path, String kind, byte[] image,
                                               String filename, String mime) throws Exception {
        String boundary = "----MealLoopBoundary" + System.currentTimeMillis();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"kind\"\r\n\r\n"
                + kind + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\""
                + filename + "\"\r\n"
                + "Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(image);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        byte[] data = body.toByteArray();

        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(60000);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        if (TOKEN != null && TOKEN.length() > 0) {
            conn.setRequestProperty("X-MealLoop-Token", TOKEN);
        }
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(data.length);
        OutputStream os = conn.getOutputStream();
        os.write(data);
        os.close();

        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = readAll(is);
        conn.disconnect();
        if (code >= 400) throw new Exception(errorText(code, text));
        return new JSONObject(text == null ? "{}" : text);
    }

    /** 后端错误体形如 {"detail":"..."} 或 {"message":"..."}，优先取可读文案。 */
    private static String errorText(int code, String text) {
        try {
            JSONObject o = new JSONObject(text == null ? "{}" : text);
            String d = o.optString("detail", "");
            if (d.length() == 0) d = o.optString("message", "");
            if (d.length() > 0) return d;
        } catch (Exception ignored) {
        }
        return "服务返回 " + code + "：" + (text == null ? "" : text);
    }

    private static String readable(Exception e) {
        String m = e.getMessage();
        return (m == null || m.length() == 0) ? "网络连接失败" : m;
    }

    private static JSONObject request(String method, String path, JSONObject body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(12000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Accept", "application/json");
        // 设了访问口令才加头：本地演示保持原来的请求形态不变
        if (TOKEN != null && TOKEN.length() > 0) {
            conn.setRequestProperty("X-MealLoop-Token", TOKEN);
        }

        if (body != null) {
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setFixedLengthStreamingMode(data.length);
            OutputStream os = conn.getOutputStream();
            os.write(data);
            os.close();
        }

        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = readAll(is);
        conn.disconnect();

        if (code >= 400) {
            throw new Exception(errorText(code, text));
        }
        return new JSONObject(text == null ? "{}" : text);
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return bos.toString("UTF-8");
    }
}
