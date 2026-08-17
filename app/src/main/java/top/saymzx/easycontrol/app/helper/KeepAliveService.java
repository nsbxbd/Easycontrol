/*
 * 本文件基于 Easycontrol 项目修改，遵循 GPLv3 协议
 * 修改日期：2026-08-17
 * 原始项目：https://github.com/mingzhixian/Easycontrol
 */

package top.saymzx.easycontrol.app.helper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import top.saymzx.easycontrol.app.client.tools.ClientController;
import top.saymzx.easycontrol.app.client.Client;
import top.saymzx.easycontrol.app.helper.LogManager;

public class KeepAliveService extends Service {
  private PowerManager.WakeLock wakeLock;
  private String uuid;
  private Thread heartbeatThread;
  private volatile boolean running = false;
  private int failCount = 0;
  private static final int MAX_FAIL = 3;
  private static final long MIN_NOTIFY_INTERVAL_MS = 500;
  private long lastNotifyTime = 0;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private static KeepAliveService instance;

  @Override
  public void onCreate() {
    super.onCreate();
    instance = this;
    LogManager.log("KeepAliveService", "【服务启动】");
    String channelId = "easycontrol_keep_alive";
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel channel = new NotificationChannel(channelId, "后台运行", NotificationManager.IMPORTANCE_MIN);
      NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      if (manager != null) manager.createNotificationChannel(channel);
    }
    // 初始通知
    updateNotification("已连接", "投屏后台运行中");
    if (Build.VERSION.SDK_INT >= 34) {
      startForeground(1, buildNotification("已连接", "投屏后台运行中"), 1);
    } else {
      startForeground(1, buildNotification("已连接", "投屏后台运行中"));
    }
    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "easycontrol:keepalive");
    wakeLock.acquire();
  }

  public static void updateConnection(String newUuid) {
    if (instance != null) {
      instance.uuid = newUuid;
      instance.failCount = 0;
      instance.running = false;
      if (instance.heartbeatThread != null) instance.heartbeatThread.interrupt();
      // 重新启用心跳
      new Handler(Looper.getMainLooper()).postDelayed(() -> {
        if (instance != null) {
          instance.running = true;
          instance.startHeartbeat();
        }
      }, 500);
    }
  }

  private Notification buildNotification(String status, String text) {
    return new Notification.Builder(this, "easycontrol_keep_alive")
      .setContentTitle("易控 - " + status)
      .setContentText(text)
      .setSmallIcon(android.R.drawable.ic_menu_camera)
      .setOngoing(true)
      .build();
  }

  private void updateNotification(String status, String text) {
    long now = SystemClock.elapsedRealtime();
    if (now - lastNotifyTime < MIN_NOTIFY_INTERVAL_MS) return;
    lastNotifyTime = now;
    Context ctx = getApplicationContext();
    Notification notification = buildNotification(status, text);
    mainHandler.post(() -> {
      NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm != null) nm.notify(1, notification);
    });
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null) {
      uuid = intent.getStringExtra("uuid");
    }
    if (uuid == null || uuid.isEmpty()) {
      LogManager.log("KeepAliveService", "【错误】uuid为空，停止服务");
      stopSelf();
      return START_NOT_STICKY;
    }
    if (!running) {
      running = true;
      startHeartbeat();
    }
    return START_STICKY;
  }

  private void startHeartbeat() {
    heartbeatThread = new Thread(() -> {
      while (running) {
        try {
          ClientController controller = Client.getClientController(uuid);
          if (controller != null) {
            controller.sendKeepAliveDirectly();
            failCount = 0;
            updateNotification("已连接", "投屏后台运行中");
            LogManager.log("KeepAliveService", "【心跳】直接发送成功");
          } else {
            failCount++;
            updateNotification("重连中(" + failCount + "/" + MAX_FAIL + ")", "连接中断，正在重试");
            LogManager.log("KeepAliveService", "【心跳】controller为null，失败次数=" + failCount);
            if (failCount >= MAX_FAIL) {
              updateNotification("已断开", "投屏连接已断开，请检查网络");
              break;
            }
          }
          Thread.sleep(2000);
        } catch (InterruptedException e) {
          break;
        } catch (Exception e) {
          failCount++;
          updateNotification("重连中(" + failCount + "/" + MAX_FAIL + ")", "心跳异常: " + e.getMessage());
          LogManager.log("KeepAliveService", "【心跳】异常: " + e.getMessage());
          if (failCount >= MAX_FAIL) {
            updateNotification("已断开", "投屏连接已断开，请检查网络");
            break;
          }
        }
      }
      running = false;
    });
    heartbeatThread.setDaemon(true);
    heartbeatThread.start();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  @Override
  public void onDestroy() {
    running = false;
    if (heartbeatThread != null) heartbeatThread.interrupt();
    LogManager.log("KeepAliveService", "【服务销毁】");
    if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
    super.onDestroy();
  }
}
