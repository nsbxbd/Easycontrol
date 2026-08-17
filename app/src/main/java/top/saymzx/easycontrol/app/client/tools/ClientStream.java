/*
 * 本文件基于 Easycontrol 项目修改，遵循 GPLv3 协议
 * 修改日期：2026-08-17
 * 原始项目：https://github.com/mingzhixian/Easycontrol
 */

package top.saymzx.easycontrol.app.client.tools;

import android.content.Context;
import java.io.DataInputStream;
import java.util.List;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

import top.saymzx.easycontrol.app.BuildConfig;
import top.saymzx.easycontrol.app.R;
import top.saymzx.easycontrol.app.adb.Adb;
import top.saymzx.easycontrol.app.buffer.BufferStream;
import top.saymzx.easycontrol.app.client.decode.DecodecTools;
import top.saymzx.easycontrol.app.entity.AppData;
import top.saymzx.easycontrol.app.entity.Device;
import top.saymzx.easycontrol.app.entity.MyInterface;
import top.saymzx.easycontrol.app.helper.LogManager;
import top.saymzx.easycontrol.app.helper.PublicTools;

public class ClientStream {
  private boolean isClose = false;
  private boolean connectDirect = false;
  private Adb adb;
  private Socket mainSocket;
  private Socket videoSocket;
  private OutputStream mainOutputStream;
  private DataInputStream mainDataInputStream;
  private DataInputStream videoDataInputStream;
  private BufferStream mainBufferStream;
  private BufferStream videoBufferStream;
  private BufferStream shell;
  private Thread connectThread = null;
  private static final String serverName = "/data/local/tmp/easycontrol_server_" + BuildConfig.VERSION_CODE + ".jar";
  private static final boolean supportH265 = DecodecTools.isSupportH265();
  private static final boolean supportOpus = DecodecTools.isSupportOpus();

  private static final int timeoutDelay = 1000 * 15;
  private static final int connectTimeout = 3000; // Socket连接超时3秒
  private List<String> connectLog = new java.util.ArrayList<>();

  public ClientStream(Device device, MyInterface.MyFunctionBoolean handle) {
    // 超时
    Thread timeOutThread = new Thread(() -> {
      try {
        Thread.sleep(timeoutDelay);
        LogManager.log("ClientStream", "【超时】" + timeoutDelay / 1000 + "秒未连接，强制终止");
        handle.run(false);
        if (connectThread != null) connectThread.interrupt();
      } catch (InterruptedException ignored) {
      }
    });
    // 连接
    connectThread = new Thread(() -> {
      try {
        adb = AdbTools.connectADB(device);
        startServer(device);
        connectServer(device);
        handle.run(true);
        LogManager.log("ClientStream", "【连接成功】" + device.name);
      } catch (Exception e) {
        LogManager.log("ClientStream", "【连接失败】" + device.name + " 错误=" + e.getMessage());
        diagnoseConnectionFailure(device);
        PublicTools.logToast("stream", e.toString(), true);
        handle.run(false);
      } finally {
        timeOutThread.interrupt();
      }
    });
    connectThread.start();
    timeOutThread.start();
    LogManager.log("ClientStream", "【连接】设备=" + device.name + " 地址=" + device.address);
  }

  // 连接失败智能诊断
  private void diagnoseConnectionFailure(Device device) {
    StringBuilder sb = new StringBuilder();
    sb.append("连接诊断：\n");
    
    // 分析连接日志
    boolean hasLanFailure = false;
    boolean hasIpv6Failure = false;
    boolean hasAdbFailure = false;
    boolean hasTimeout = false;
    
    for (String log : connectLog) {
      if (log.contains("固定IP失败") || log.contains("固定IP")) hasLanFailure = true;
      if (log.contains("IPv6失败") || log.contains("IPv6")) hasIpv6Failure = true;
      if (log.contains("ADB中转失败") || log.contains("ADB中转重试")) hasAdbFailure = true;
      if (log.contains("超时")) hasTimeout = true;
    }
    
    if (hasLanFailure && !hasIpv6Failure) {
      sb.append("• 固定IP不可达，IPv6正常\n");
      sb.append("• 建议：检查设备WiFi是否变化，在设置中更新固定IP\n");
    } else if (hasIpv6Failure && !hasLanFailure) {
      sb.append("• IPv6不可达，固定IP正常\n");
      sb.append("• 建议：检查路由器IPv6是否开启，或切换至固定IP连接\n");
    } else if (hasLanFailure && hasIpv6Failure) {
      sb.append("• 固定IP和IPv6都不可达\n");
      sb.append("• 建议：\n");
      sb.append("  1. 检查设备是否开机并联网\n");
      sb.append("  2. 检查ADB端口是否正确\n");
      sb.append("  3. 检查设备ADB调试是否开启\n");
    } else if (hasTimeout) {
      sb.append("• 连接超时\n");
      sb.append("• 建议：检查网络质量，或尝试ADB中转连接\n");
    } else {
      sb.append("• 未知连接失败\n");
      sb.append("• 建议：查看日志获取详细信息\n");
    }
    
    LogManager.log("ClientStream", "【诊断】\n" + sb.toString());
    PublicTools.logToast("stream", sb.toString(), true);
  }

  // 启动Server
  private void startServer(Device device) throws Exception {
    if (BuildConfig.ENABLE_DEBUG_FEATURE || !adb.runAdbCmd("ls /data/local/tmp/easycontrol_*").contains(serverName)) {
      adb.runAdbCmd("rm /data/local/tmp/easycontrol_* ");
      adb.pushFile(AppData.applicationContext.getResources().openRawResource(R.raw.easycontrol_server), serverName, null);
    }
    shell = adb.getShell();
    shell.write(ByteBuffer.wrap(("app_process -Djava.class.path=" + serverName + " / top.saymzx.easycontrol.server.Server"
      + " serverPort=" + device.serverPort
      + " listenClip=" + (device.listenClip ? 1 : 0)
      + " isAudio=" + (device.isAudio ? 1 : 0)
      + " maxSize=" + device.maxSize
      + " maxFps=" + device.maxFps
      + " maxVideoBit=" + device.maxVideoBit
      + " keepAwake=" + (device.keepWakeOnRunning ? 1 : 0)
      + " supportH265=" + ((device.useH265 && supportH265) ? 1 : 0)
      + " supportOpus=" + (supportOpus ? 1 : 0)
      + " startApp=" + device.startApp + " \n").getBytes()));
  }

  // 连接Server
  private void connectServer(Device device) throws Exception {
    try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    int reTry = 40;
    int reTryTime = connectTimeout;
    if (!device.isLinkDevice()) {
      // 获取上次成功连接类型，智能排序
      String lastType = getLastConnectType(device.uuid);
      boolean ipv6First = !"lan".equals(lastType); // 上次不是固定IP才IPv6优先

      if (ipv6First) {
        // IPv6优先
        LogManager.log("ClientStream", "【连接】IPv6=" + device.address);
        connectLog.add("IPv6尝试=" + device.address);
        try {
          if (tryConnectDirect(device, device.address, 2, 300)) {
            saveLastConnectType(device.uuid, "ipv6");
            LogManager.log("ClientStream", "【连接】IPv6成功");
            return;
          }
        } catch (Exception e) {
          connectLog.add("IPv6失败=" + e.getMessage());
          LogManager.log("ClientStream", "【连接】IPv6失败: " + e.getMessage());
        }
        // 固定IP兜底
        LogManager.log("ClientStream", "【连接】固定IP=" + device.lanIp);
        connectLog.add("固定IP尝试=" + device.lanIp);
        try {
          if (tryConnectDirect(device, device.lanIp, 1, 0)) {
            saveLastConnectType(device.uuid, "lan");
            LogManager.log("ClientStream", "【连接】固定IP成功");
            return;
          }
        } catch (Exception e) {
          connectLog.add("固定IP失败=" + e.getMessage());
          LogManager.log("ClientStream", "【连接】固定IP失败: " + e.getMessage());
        }
      } else {
        // 固定IP优先
        LogManager.log("ClientStream", "【连接】固定IP=" + device.lanIp);
        connectLog.add("固定IP尝试=" + device.lanIp);
        try {
          if (tryConnectDirect(device, device.lanIp, 1, 0)) {
            saveLastConnectType(device.uuid, "lan");
            LogManager.log("ClientStream", "【连接】固定IP成功");
            return;
          }
        } catch (Exception e) {
          connectLog.add("固定IP失败=" + e.getMessage());
          LogManager.log("ClientStream", "【连接】固定IP失败: " + e.getMessage());
        }
        // IPv6兜底
        LogManager.log("ClientStream", "【连接】IPv6=" + device.address);
        connectLog.add("IPv6尝试=" + device.address);
        try {
          if (tryConnectDirect(device, device.address, 2, 300)) {
            saveLastConnectType(device.uuid, "ipv6");
            LogManager.log("ClientStream", "【连接】IPv6成功");
            return;
          }
        } catch (Exception e) {
          connectLog.add("IPv6失败=" + e.getMessage());
          LogManager.log("ClientStream", "【连接】IPv6失败: " + e.getMessage());
        }
      }
    }
    // 直连失败尝试ADB中转
    LogManager.log("ClientStream", "【连接】尝试ADB中转...");
    for (int i = 0; i < reTry; i++) {
      try {
        if (mainBufferStream == null) mainBufferStream = adb.tcpForward(device.serverPort);
        if (videoBufferStream == null) videoBufferStream = adb.tcpForward(device.serverPort);
        saveLastConnectType(device.uuid, "adb");
        LogManager.log("ClientStream", "【连接】ADB中转成功");
        return;
      } catch (Exception ignored) {
        LogManager.log("ClientStream", "【连接】ADB中转重试 " + (i + 1) + "/" + reTry);
        Thread.sleep(reTryTime);
      }
    }
    throw new Exception(AppData.applicationContext.getString(R.string.toast_connect_server));
  }

  private String getLastConnectType(String uuid) {
    return AppData.applicationContext.getSharedPreferences("ec_connect", Context.MODE_PRIVATE)
      .getString("last_type_" + uuid, "");
  }

  private void saveLastConnectType(String uuid, String type) {
    AppData.applicationContext.getSharedPreferences("ec_connect", Context.MODE_PRIVATE)
      .edit().putString("last_type_" + uuid, type).apply();
  }

  // 直连尝试，成功返回true
  private boolean tryConnectDirect(Device device, String address, int reTry, int reTryTime) throws Exception {
    if (address.isEmpty()) return false;
    long startTime = System.currentTimeMillis();
    boolean mainConn = false;
    InetSocketAddress inetSocketAddress = new InetSocketAddress(PublicTools.getIp(address), device.serverPort);
    LogManager.log("ClientStream", "【直连】开始 " + address + " 重试" + reTry + "次 超时" + connectTimeout + "ms");
    for (int i = 0; i < reTry; i++) {
      try {
        if (!mainConn) {
          mainSocket = new Socket();
          mainSocket.connect(inetSocketAddress, connectTimeout);
          mainConn = true;
        }
        videoSocket = new Socket();
        videoSocket.connect(inetSocketAddress, connectTimeout);
        mainOutputStream = mainSocket.getOutputStream();
        mainDataInputStream = new DataInputStream(mainSocket.getInputStream());
        videoDataInputStream = new DataInputStream(videoSocket.getInputStream());
        connectDirect = true;
        LogManager.log("ClientStream", "【直连】成功 " + address + " 用时" + (System.currentTimeMillis() - startTime) + "ms");
        return true;
      } catch (Exception ignored) {
        if (mainSocket != null) mainSocket.close();
        if (videoSocket != null) videoSocket.close();
        LogManager.log("ClientStream", "【直连】第" + (i + 1) + "次失败 " + address);
        // 如果超时，直接跳出循环
        if (System.currentTimeMillis() - startTime >= connectTimeout * 2) i = reTry;
        else Thread.sleep(reTryTime);
      }
    }
    LogManager.log("ClientStream", "【直连】全部失败 " + address);
    return false;
  }

  public String runShell(String cmd) throws Exception {
    return adb.runAdbCmd(cmd);
  }

  public byte readByteFromMain() throws IOException, InterruptedException {
    if (connectDirect) return mainDataInputStream.readByte();
    else return mainBufferStream.readByte();
  }

  public byte readByteFromVideo() throws IOException, InterruptedException {
    if (connectDirect) return videoDataInputStream.readByte();
    else return videoBufferStream.readByte();
  }

  public int readIntFromMain() throws IOException, InterruptedException {
    if (connectDirect) return mainDataInputStream.readInt();
    else return mainBufferStream.readInt();
  }

  public int readIntFromVideo() throws IOException, InterruptedException {
    if (connectDirect) return videoDataInputStream.readInt();
    else return videoBufferStream.readInt();
  }

  public ByteBuffer readByteArrayFromMain(int size) throws IOException, InterruptedException {
    if (connectDirect) {
      byte[] buffer = new byte[size];
      mainDataInputStream.readFully(buffer);
      return ByteBuffer.wrap(buffer);
    } else return mainBufferStream.readByteArray(size);
  }

  public ByteBuffer readByteArrayFromVideo(int size) throws IOException, InterruptedException {
    if (connectDirect) {
      byte[] buffer = new byte[size];
      videoDataInputStream.readFully(buffer);
      return ByteBuffer.wrap(buffer);
    }
    return videoBufferStream.readByteArray(size);
  }

  public ByteBuffer readFrameFromMain() throws Exception {
    if (!connectDirect) mainBufferStream.flush();
    return readByteArrayFromMain(readIntFromMain());
  }

  public ByteBuffer readFrameFromVideo() throws Exception {
    if (!connectDirect) videoBufferStream.flush();
    int size = readIntFromVideo();
    return readByteArrayFromVideo(size);
  }

  public void writeToMain(ByteBuffer byteBuffer) throws Exception {
    if (connectDirect) mainOutputStream.write(byteBuffer.array());
    else mainBufferStream.write(byteBuffer);
  }

  public void close() {
    if (isClose) return;
    isClose = true;
    if (shell != null) PublicTools.logToast("server", new String(shell.readByteArrayBeforeClose().array()), false);
    if (connectDirect) {
      try {
        mainOutputStream.close();
        videoDataInputStream.close();
        mainDataInputStream.close();
        mainSocket.close();
        videoSocket.close();
      } catch (Exception ignored) {
      }
    } else {
      mainBufferStream.close();
      videoBufferStream.close();
    }
  }
}
