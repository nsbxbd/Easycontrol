package top.saymzx.easycontrol.app.helper;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;

public class LogManager {
    private static final String TAG = "LogManager";
    private static final String PREFS_NAME = "ec_settings";
    private static final String PREFS_KEY = "log_enabled";
    private static Context context;
    private static File logFile;
    private static boolean enabled = true;
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault());
    private static BufferedWriter writer;

    // 滚动缓冲区：最多保留最近300行（约30KB）
    private static final int MAX_LINES = 300;
    private static final LinkedBlockingQueue<String> lineBuffer = new LinkedBlockingQueue<>(MAX_LINES);

    public static void init(Context context) {
        LogManager.context = context.getApplicationContext();
        File dir = context.getExternalFilesDir(null);
        if (dir == null) dir = context.getFilesDir();
        logFile = new File(dir, "easycontrol_client.log");
        try {
            writer = new BufferedWriter(new FileWriter(logFile, false));
            enabled = isEnabled(); // 从 SharedPreferences 读取初始值
            log(TAG, "日志系统初始化完成（滚动缓冲 300 行）");
        } catch (IOException e) {
            Log.e(TAG, "初始化日志失败: " + e.getMessage());
        }
    }

    public static void log(String tag, String message) {
        if (!isEnabled() || writer == null) return;
        try {
            String line = String.format("[%s] [%s] %s", TIME_FMT.format(new Date()), tag, message);
            // 维护滚动缓冲区
            if (!lineBuffer.offer(line)) {
                lineBuffer.poll();
                lineBuffer.offer(line);
            }
            // 直接写入（flush 后由 readAll 读取时重写文件）
            writer.write(line);
            writer.newLine();
            writer.flush();
            // 检查文件大小，超过 50KB 则重写
            if (logFile.length() > 50 * 1024) {
                rewriteFromBuffer();
            }
        } catch (IOException e) {
            Log.e(TAG, "写入日志失败: " + e.getMessage());
        }
    }

    // 从缓冲区重写日志文件，只保留最近 300 行
    private static synchronized void rewriteFromBuffer() throws IOException {
        writer.close();
        writer = new BufferedWriter(new FileWriter(logFile, false));
        for (String l : lineBuffer) {
            writer.write(l);
            writer.newLine();
        }
        writer.flush();
    }

    public static String readAll() {
        if (logFile == null) return "";
        try {
            // 如果文件大于 50KB，先从缓冲区重写一次
            if (logFile.length() > 50 * 1024) {
                rewriteFromBuffer();
            }
            BufferedReader reader = new BufferedReader(new FileReader(logFile));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append("\n");
            reader.close();
            return sb.toString();
        } catch (IOException e) {
            return "读取日志失败: " + e.getMessage();
        }
    }

    public static void clear() {
        lineBuffer.clear();
        if (writer != null) {
            try { writer.close(); } catch (IOException ignored) {}
        }
        try {
            writer = new BufferedWriter(new FileWriter(logFile, false));
            log(TAG, "日志已清除");
        } catch (IOException e) {
            Log.e(TAG, "清除日志失败: " + e.getMessage());
        }
    }

    public static void setEnabled(boolean enabled) {
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREFS_KEY, enabled).apply();
        }
        LogManager.enabled = enabled;
        if (enabled) log(TAG, "日志已开启");
        else log(TAG, "日志已关闭");
    }

    public static boolean isEnabled() {
        return context != null && context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREFS_KEY, true);
    }

    public static void close() {
        if (writer != null) {
            try { writer.close(); } catch (IOException ignored) {}
        }
    }
}
