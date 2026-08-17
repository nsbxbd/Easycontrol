package top.saymzx.easycontrol.app.server;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.regex.Pattern;

import top.saymzx.easycontrol.app.entity.AppData;
import top.saymzx.easycontrol.app.entity.Device;
import top.saymzx.easycontrol.app.helper.DbHelper;
import top.saymzx.easycontrol.app.helper.LogManager;

public class NtfySyncManager {
    private static final String TAG = "NtfySyncManager";

    // topic → 设备名 映射
    private static final String TOPIC_XIAOMI11 = "easycontrol_zhouwei_2024";
    private static final String TOPIC_REDMI_K60 = "easycontrol_redmi_k60";
    private static final String DEVICE_XIAOMI11 = "小米11";
    private static final String DEVICE_REDMI_K60 = "红米K60";

    private static final String NTFY_URL = "https://ntfy.sh/";
    private static final String NTFY_PARAMS = "/json?poll=1&since=";
    private static final long FIRST_SYNC_BACKTRACK_SEC = 3600; // 首次启动回溯1小时

    // IPv6 正则
    private static final Pattern IPV6_PATTERN = Pattern.compile("^[0-9a-fA-F:]+$");

    // IPv6 缓存（设备未入库时先缓存，连接时再取用）
    private static final String IPV6_CACHE_PREFS = "ntfy_ipv6_cache";
    private static final String IPV6_CACHE_PREFIX = "ntfy_ipv6_";

    // 时间戳增量拉取（key: ntfy_since_<topic>）
    private static final String SINCE_PREFS = "ntfy_since";
    private static final String SINCE_PREFIX = "ntfy_since_";

    /**
     * 开始同步（在 APP 启动时调用）
     */
    public void start() {
        new Thread(() -> {
            Log.d(TAG, "══════════════════════════════════════════");
            Log.d(TAG, "【IPv6同步】开始");
            Log.d(TAG, "【IPv6同步】设备数: " + AppData.dbHelper.getAll().size());

            // 检查网络
            if (!isNetworkAvailable()) {
                Log.d(TAG, "【IPv6同步】❌ 无网络，跳过同步");
                return;
            }
            Log.d(TAG, "【IPv6同步】✓ 网络可用");

            // 同步两个设备
            syncDevice(TOPIC_XIAOMI11, DEVICE_XIAOMI11);
            syncDevice(TOPIC_REDMI_K60, DEVICE_REDMI_K60);

            Log.d(TAG, "【IPv6同步】✓ 同步完成");
            Log.d(TAG, "══════════════════════════════════════════");
        }).start();
    }

    /**
     * 同步单个设备的 IPv6 地址
     */
    private void syncDevice(String topic, String deviceName) {
        try {
            LogManager.log("NtfySyncManager", "【同步开始】topic=" + topic + " device=" + deviceName);
            Log.d(TAG, "──────────────────────────────────");
            Log.d(TAG, "【IPv6同步】开始拉取 " + deviceName + " 的 IPv6");

            // 读取上次时间戳；首次启动回溯1小时
            long lastSince = AppData.applicationContext.getSharedPreferences(SINCE_PREFS, Context.MODE_PRIVATE)
                .getLong(SINCE_PREFIX + topic, -1);
            long since = lastSince > 0 ? lastSince : System.currentTimeMillis() / 1000 - FIRST_SYNC_BACKTRACK_SEC;
            Log.d(TAG, "【IPv6同步】使用增量拉取，since=" + since);
            Log.d(TAG, "【IPv6同步】URL: " + NTFY_URL + topic + NTFY_PARAMS + since);

            // HTTP GET 获取消息
            String response = httpGet(NTFY_URL + topic + NTFY_PARAMS + since);
            if (response == null) {
                Log.d(TAG, "【IPv6同步】⚠️ 请求失败");
                return;
            }

            // 拉取成功即推进时间戳（无新消息也推进，避免重复拉取同一窗口）
            updateSince(topic, since);

            if (response.isEmpty()) {
                Log.d(TAG, "【IPv6同步】⚠️ 无消息返回");
                return;
            }

            Log.d(TAG, "【IPv6同步】收到数据: " + response.length() + " 字节");
            Log.d(TAG, "【IPv6同步】原始数据: " + response.substring(0, Math.min(500, response.length())));

            // 倒序遍历消息，取最新一条
            String ipv6 = parseLatestIPv6(response);
            if (ipv6 == null || ipv6.isEmpty()) {
                Log.d(TAG, "【IPv6同步】⚠️ 未找到有效 IPv6");
                return;
            }

            Log.d(TAG, "【IPv6同步】✓ " + deviceName + " 的 IPv6: " + ipv6);
            LogManager.log("NtfySyncManager", "【同步成功】" + deviceName + "=" + ipv6);

            // 更新数据库；设备未入库则缓存 IPv6，等设备添加后再取用
            if (!updateDeviceAddress(deviceName, ipv6)) {
                cacheIPv6(deviceName, ipv6);
            }

        } catch (Exception e) {
            LogManager.log("NtfySyncManager", "【同步失败】" + deviceName + " 错误=" + e.getMessage());
            Log.d(TAG, "【IPv6同步】同步 " + deviceName + " 失败: " + e.getMessage());
        }
    }

    /**
     * 解析最新的 IPv6 地址
     */
    private String parseLatestIPv6(String response) {
        try {
            // 按行分割
            String[] lines = response.split("\n");
            // 倒序遍历
            for (int i = lines.length - 1; i >= 0; i--) {
                String line = lines[i].trim();
                if (line.isEmpty()) continue;
                try {
                    JSONObject json = new JSONObject(line);
                    String message = json.optString("message", "");
                    if (message.isEmpty()) continue;
                    Log.d(TAG, "【IPv6同步】解析消息: " + message);

                    // 方式1：整条消息就是 IPv6
                    if (IPV6_PATTERN.matcher(message).matches()) {
                        Log.d(TAG, "【IPv6同步】解析成功(方式1): 整条消息即IPv6");
                        return message;
                    }

                    // 方式2：消息中包含 IPv6（如 "IPv6: 2409:..." 或 JSON格式）
                    // 用正则从消息中提取连续的 IPv6 格式
                    java.util.regex.Matcher matcher = Pattern.compile("([0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}").matcher(message);
                    if (matcher.find()) {
                        String ipv6 = matcher.group();
                        Log.d(TAG, "【IPv6同步】解析成功(方式2): 提取IPv6: " + ipv6);
                        return ipv6;
                    }

                    // 方式3：冒号分割，取冒号后的部分
                    int colonIndex = message.indexOf(':');
                    if (colonIndex > 0 && colonIndex < message.length() - 1) {
                        String possibleIpv6 = message.substring(colonIndex + 1).trim();
                        if (IPV6_PATTERN.matcher(possibleIpv6).matches()) {
                            Log.d(TAG, "【IPv6同步】解析成功(方式3): 冒号后IPv6: " + possibleIpv6);
                            return possibleIpv6;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            Log.d(TAG, "【IPv6同步】解析失败: " + e.getMessage());
        }
        return null;
    }

    /**
     * 更新数据库中设备的地址
     */
    private boolean updateDeviceAddress(String deviceName, String newIPv6) {
        DbHelper dbHelper = AppData.dbHelper;
        ArrayList<Device> devices = dbHelper.getAll();

        Log.d(TAG, "【IPv6同步】数据库设备总数: " + devices.size());

        for (Device device : devices) {
            Log.d(TAG, "【IPv6同步】  设备[" + device.name + "] 当前地址: " + device.address);

            if (device.name.equals(deviceName)) {
                if (newIPv6.equals(device.address)) {
                    Log.d(TAG, "【IPv6同步】  地址未变化，跳过更新");
                    clearCachedIPv6(deviceName);
                    return true;
                }

                String oldAddress = device.address;
                device.address = newIPv6;
                dbHelper.update(device);

                // 刷新内存列表（关键：否则连接会用旧地址）
                for (Device d : top.saymzx.easycontrol.app.client.tools.AdbTools.devicesList) {
                    if (d.uuid.equals(device.uuid)) {
                        d.address = newIPv6;
                        Log.d(TAG, "【IPv6同步】  ✓ 内存列表已刷新");
                        break;
                    }
                }

                Log.d(TAG, "【IPv6同步】  ✓ 更新: " + deviceName + "  [" + oldAddress + "] → [" + newIPv6 + "]");

                // 刷新 UI
                AppData.uiHandler.post(() -> {
                    if (AppData.mainActivity != null && AppData.mainActivity.deviceListAdapter != null) {
                        AppData.mainActivity.deviceListAdapter.notifyDataSetChanged();
                        Log.d(TAG, "【IPv6同步】  ✓ UI已刷新");
                    }
                });

                clearCachedIPv6(deviceName);
                return true;
            }
        }

        Log.d(TAG, "【IPv6同步】  ⚠️ 未找到设备: " + deviceName);
        return false;
    }

    /**
     * 设备未入库时，缓存 IPv6 到 SharedPreferences
     */
    private void cacheIPv6(String deviceName, String ipv6) {
        AppData.applicationContext.getSharedPreferences(IPV6_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString(IPV6_CACHE_PREFIX + deviceName, ipv6).apply();
        Log.d(TAG, "【IPv6同步】  📦 设备未入库，IPv6已缓存: " + deviceName + " -> " + ipv6);
    }

    /**
     * 读取缓存的 IPv6（连接时使用）
     */
    public static String getCachedIPv6(String deviceName) {
        return AppData.applicationContext.getSharedPreferences(IPV6_CACHE_PREFS, Context.MODE_PRIVATE)
            .getString(IPV6_CACHE_PREFIX + deviceName, null);
    }

    /**
     * 清除缓存的 IPv6
     */
    public static void clearCachedIPv6(String deviceName) {
        AppData.applicationContext.getSharedPreferences(IPV6_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().remove(IPV6_CACHE_PREFIX + deviceName).apply();
    }

    /**
     * 推进增量拉取的时间戳（key: ntfy_since_<topic>）
     */
    private void updateSince(String topic, long oldSince) {
        long newSince = System.currentTimeMillis() / 1000;
        AppData.applicationContext.getSharedPreferences(SINCE_PREFS, Context.MODE_PRIVATE)
            .edit().putLong(SINCE_PREFIX + topic, newSince).apply();
        Log.d(TAG, "【IPv6同步】时间戳已更新：" + oldSince + " → " + newSince);
    }

    /**
     * HTTP GET 请求
     */
    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "Easycontrol/1.0");

            int responseCode = conn.getResponseCode();
            if (responseCode != 200) {
                Log.d(TAG, "【IPv6同步】HTTP错误: " + responseCode);
                return null;
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            reader.close();
            return sb.toString();
        } catch (Exception e) {
            Log.d(TAG, "【IPv6同步】HTTP请求失败: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 检查网络是否可用
     */
    private boolean isNetworkAvailable() {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL("https://ntfy.sh/").openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(3000);
            conn.setRequestMethod("HEAD");
            int code = conn.getResponseCode();
            conn.disconnect();
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }
}
