package top.saymzx.easycontrol.app.entity;

import android.annotation.SuppressLint;
import android.content.ClipboardManager;
import android.content.Context;
import android.hardware.SensorManager;
import android.hardware.usb.UsbManager;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.view.WindowManager;

import top.saymzx.easycontrol.app.MainActivity;
import top.saymzx.easycontrol.app.adb.AdbKeyPair;
import top.saymzx.easycontrol.app.helper.DbHelper;
import top.saymzx.easycontrol.app.helper.PublicTools;
import top.saymzx.easycontrol.app.server.NtfySyncManager;
import top.saymzx.easycontrol.app.helper.LogManager;

public class AppData {
  @SuppressLint("StaticFieldLeak")
  public static Context applicationContext;
  public static MainActivity mainActivity;
  public static Handler uiHandler;

  // 数据库工具库
  public static DbHelper dbHelper;

  // IPv6 同步管理器
  public static NtfySyncManager ntfySyncManager;

  // 密钥文件
  public static AdbKeyPair keyPair;

  // 系统服务
  public static ClipboardManager clipBoard;
  public static WifiManager wifiManager;
  public static UsbManager usbManager;
  public static WindowManager windowManager;
  public static SensorManager sensorManager;

  // 设置值
  public static Setting setting;

  public static void init(MainActivity m) {
    mainActivity = m;
    applicationContext = m.getApplicationContext();
    uiHandler = new android.os.Handler(m.getMainLooper());
    dbHelper = new DbHelper(applicationContext);
    clipBoard = (ClipboardManager) applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
    wifiManager = (WifiManager) applicationContext.getSystemService(Context.WIFI_SERVICE);
    usbManager = (UsbManager) applicationContext.getSystemService(Context.USB_SERVICE);
    windowManager = (WindowManager) applicationContext.getSystemService(Context.WINDOW_SERVICE);
    sensorManager = (SensorManager) applicationContext.getSystemService(Context.SENSOR_SERVICE);
    setting = new Setting(applicationContext.getSharedPreferences("setting", Context.MODE_PRIVATE));
    // 读取密钥
    keyPair = PublicTools.readAdbKeyPair();
    // IPv6 同步管理器
    ntfySyncManager = new NtfySyncManager();
    // 日志系统
    LogManager.init(applicationContext);
    // 首次启动插入默认设备
    insertDefaultDevices();
  }

  private static void insertDefaultDevices() {
    if (dbHelper.getAll().isEmpty()) {
      // 红米K60
      Device k60 = new Device(java.util.UUID.randomUUID().toString(), Device.TYPE_NETWORK);
      k60.name = "红米K60";
      k60.address = "";
      k60.lanIp = "192.168.3.35";
      k60.ntfyTopic = "easycontrol_redmi_k60";
      k60.isAudio = true;
      k60.changeToFullOnConnect = true;
      k60.lightOffOnConnect = true;
      k60.lockOnClose = false;
      dbHelper.insert(k60);
      // 小米11
      Device mi11 = new Device(java.util.UUID.randomUUID().toString(), Device.TYPE_NETWORK);
      mi11.name = "小米11";
      mi11.address = "";
      mi11.lanIp = "192.168.3.237";
      mi11.ntfyTopic = "easycontrol_zhouwei_2024";
      mi11.isAudio = true;
      mi11.changeToFullOnConnect = true;
      mi11.lightOffOnConnect = true;
      mi11.lockOnClose = false;
      dbHelper.insert(mi11);
    }
  }

}
