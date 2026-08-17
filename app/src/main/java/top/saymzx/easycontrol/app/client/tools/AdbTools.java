/*
 * 本文件基于 Easycontrol 项目修改，遵循 GPLv3 协议
 * 修改日期：2026-08-17
 * 原始项目：https://github.com/mingzhixian/Easycontrol
 */

package top.saymzx.easycontrol.app.client.tools;

import android.hardware.usb.UsbDevice;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import java.util.regex.Pattern;

import top.saymzx.easycontrol.app.adb.Adb;
import top.saymzx.easycontrol.app.entity.AppData;
import top.saymzx.easycontrol.app.entity.Device;
import top.saymzx.easycontrol.app.entity.MyInterface;
import top.saymzx.easycontrol.app.helper.LogManager;
import top.saymzx.easycontrol.app.helper.PublicTools;

public class AdbTools {
  private static final HashMap<String, Adb> allAdbConnect = new HashMap<>();
  public static final ArrayList<Device> devicesList = new ArrayList<>();
  public static final HashMap<String, UsbDevice> usbDevicesList = new HashMap<>();

  // 连接ADB
  public static Adb connectADB(Device device) throws Exception {
    String addressId = device.isLinkDevice() ? device.address : device.address + ":" + device.adbPort;
    Adb adb = allAdbConnect.get(addressId);
    if (adb == null || adb.isClosed()) {
      LogManager.log("AdbTools", "【ADB连接】" + device.name + " 地址=" + device.address);
      try {
        if (device.isLinkDevice()) adb = new Adb(usbDevicesList.get(addressId), AppData.keyPair);
        else {
          // 先连接IPv6(address)
          try {
            adb = new Adb(PublicTools.getIp(device.address), device.adbPort, AppData.keyPair);
            LogManager.log("AdbTools", "【ADB IPv6成功】" + device.name + " 地址=" + device.address);
          } catch (Exception ignored) {
            LogManager.log("AdbTools", "【ADB IPv6失败】" + device.name + " 地址=" + device.address);
          }
          // IPv6失败则连接固定IP(lanIp)
          if (adb == null && !device.lanIp.isEmpty()) {
            try {
              adb = new Adb(PublicTools.getIp(device.lanIp), device.adbPort, AppData.keyPair);
              LogManager.log("AdbTools", "【ADB固定IP成功】" + device.name + " IP=" + device.lanIp);
            } catch (Exception ignored) {
              LogManager.log("AdbTools", "【ADB固定IP失败】" + device.name + " IP=" + device.lanIp);
            }
          }
        }
        allAdbConnect.put(addressId, adb);
        LogManager.log("AdbTools", "【ADB连接成功】" + device.name);
      } catch (Exception e) {
        LogManager.log("AdbTools", "【ADB连接失败】" + device.name + " 错误=" + e.getMessage());
        throw e;
      }
    }
    return adb;
  }

  public static void runOnceCmd(Device device, String cmd, MyInterface.MyFunctionBoolean handle) {
    new Thread(() -> {
      try {
        Adb adb = connectADB(device);
        adb.runAdbCmd(cmd);
        handle.run(true);
      } catch (Exception ignored) {
        handle.run(false);
      }
    }).start();
  }

  public static void restartOnTcpip(Device device, MyInterface.MyFunctionBoolean handle) {
    new Thread(() -> {
      try {
        Adb adb = connectADB(device);
        String output = adb.restartOnTcpip(5555);
        handle.run(output.contains("restarting"));
      } catch (Exception ignored) {
        handle.run(false);
      }
    }).start();
  }

  public static void pushFile(Device device, InputStream file, String fileName, MyInterface.MyFunctionInt handleProcess) {
    new Thread(() -> {
      try {
        String tempFileName = fileName;
        Adb adb = connectADB(device);
        // 因为糟糕的ADB，如果使用中文名的话，会崩溃，所以此处使用随机名词
        if (!Pattern.compile("^[a-zA-Z0-9\\(\\)\\-\\_\\[\\]\\.]+$").matcher(tempFileName).matches()) {
          int dotIndex = tempFileName.lastIndexOf(".");
          tempFileName = UUID.randomUUID() + (dotIndex == -1 ? "" : tempFileName.substring(dotIndex));
        }
        adb.pushFile(file, "/sdcard/Download/Easycontrol/" + tempFileName, handleProcess);
      } catch (Exception ignored) {
        handleProcess.run(-1);
      }
    }).start();
  }
}
