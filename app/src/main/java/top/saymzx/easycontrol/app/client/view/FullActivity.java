/*
 * 本文件基于 Easycontrol 项目修改，遵循 GPLv3 协议
 * 修改日期：2026-08-17
 * 原始项目：https://github.com/mingzhixian/Easycontrol
 */

package top.saymzx.easycontrol.app.client.view;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.Objects;

import top.saymzx.easycontrol.app.R;
import top.saymzx.easycontrol.app.client.Client;
import top.saymzx.easycontrol.app.client.tools.ClientController;
import top.saymzx.easycontrol.app.client.tools.AdbTools;
import top.saymzx.easycontrol.app.client.tools.ClientPlayer;
import top.saymzx.easycontrol.app.client.tools.ControlPacket;
import top.saymzx.easycontrol.app.databinding.ActivityFullBinding;
import top.saymzx.easycontrol.app.entity.AppData;
import top.saymzx.easycontrol.app.entity.Device;
import top.saymzx.easycontrol.app.helper.PublicTools;
import top.saymzx.easycontrol.app.helper.KeepAliveService;
import top.saymzx.easycontrol.app.helper.LogManager;
import top.saymzx.easycontrol.app.helper.ViewTools;

public class FullActivity extends Activity implements SensorEventListener {
  private boolean isClose = false;
  private Device device;
  private ClientController clientController;
  private ActivityFullBinding activityFullBinding;
  private boolean autoRotate;
  private boolean light = true;
  private Handler fpsHandler = new Handler(Looper.getMainLooper());
  private Runnable fpsUpdater;
  private boolean fpsVisible = false;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    ViewTools.setStatusAndNavBar(this);
    ViewTools.setFullScreen(this);
    activityFullBinding = ActivityFullBinding.inflate(this.getLayoutInflater());
    setContentView(activityFullBinding.getRoot());
    String uuid = getIntent().getStringExtra("uuid");
    device = Client.getDevice(uuid);
    clientController = Client.getClientController(uuid);
    if (device == null || clientController == null) {
      finish();
      return;
    }
    clientController.setFullView(this);
    // 初始化
    activityFullBinding.barView.setVisibility(View.GONE);
    setNavBarHide(device.showNavBarOnConnect);
    autoRotate = AppData.setting.getAutoRotate();
    // FPS叠加层（INVISIBLE才能接收点击）
    activityFullBinding.fpsOverlay.setVisibility(View.INVISIBLE);
    activityFullBinding.fpsOverlay.setOnClickListener(v -> {
      fpsVisible = !fpsVisible;
      activityFullBinding.fpsOverlay.setVisibility(fpsVisible ? View.VISIBLE : View.INVISIBLE);
    });
    fpsUpdater = new Runnable() {
      @Override
      public void run() {
        if (fpsVisible && !isFinishing()) {
          int fps = ClientPlayer.currentFps;
          TextView fpsView = activityFullBinding.fpsOverlay;
          fpsView.setText(fps + " FPS");
          if (fps >= 50) fpsView.setTextColor(0xFF00FF00);
          else if (fps >= 30) fpsView.setTextColor(0xFFFFFF00);
          else fpsView.setTextColor(0xFFFF0000);
        }
        fpsHandler.postDelayed(this, 1000);
      }
    };
    fpsHandler.postDelayed(fpsUpdater, 1000);
    if (!Objects.equals(device.startApp, "")) {
      activityFullBinding.buttonHome.setVisibility(View.GONE);
      activityFullBinding.buttonSwitch.setVisibility(View.GONE);
      activityFullBinding.buttonApp.setVisibility(View.GONE);
    }
    // 按键监听
    setButtonListener();
    setKeyEvent();
    // 更新textureView
    activityFullBinding.textureViewLayout.addView(clientController.getTextureView(), 0);
    activityFullBinding.textureViewLayout.post(this::updateMaxSize);
    // 页面自动旋转
    AppData.sensorManager.registerListener(this, AppData.sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_NORMAL);
  }

  @Override
  protected void onPause() {
    if (AppData.sensorManager != null) AppData.sensorManager.unregisterListener(this);
    if (device != null && clientController != null) {
      if (isChangingConfigurations()) activityFullBinding.textureViewLayout.removeView(clientController.getTextureView());
      // 进入后台时启动前台保活服务，保持连接不断
      if (!isChangingConfigurations() && !isClose) {
        Intent serviceIntent = new Intent(this, KeepAliveService.class);
        serviceIntent.putExtra("uuid", device.uuid);
        startService(serviceIntent);
      }
    }
    LogManager.log("FullActivity", "【暂停】");
    super.onPause();
  }

  @Override
  protected void onResume() {
    // 回到前台时停止保活服务
    stopService(new Intent(this, KeepAliveService.class));
    super.onResume();
    LogManager.log("FullActivity", "【恢复】");
  }

  @Override
  protected void onDestroy() {
    fpsHandler.removeCallbacks(fpsUpdater);
    LogManager.log("FullActivity", "【销毁】");
    super.onDestroy();
  }

  @Override
  public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
    if (clientController != null) activityFullBinding.textureViewLayout.post(this::updateMaxSize);
    super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
  }

  @Override
  public void onBackPressed() {
  }

  private void updateMaxSize() {
    if (clientController == null || device == null) return;
    int width = activityFullBinding.textureViewLayout.getMeasuredWidth();
    int height = activityFullBinding.textureViewLayout.getMeasuredHeight();
    ByteBuffer byteBuffer = ByteBuffer.allocate(8);
    byteBuffer.putInt(width);
    byteBuffer.putInt(height);
    byteBuffer.flip();
    clientController.handleAction("updateMaxSize", byteBuffer, 0);
    if (!device.customResolutionOnConnect && device.changeResolutionOnRunning) clientController.handleAction("writeByteBuffer", ControlPacket.createChangeResolutionEvent((float) width / height), 0);
  }

  public void hide() {
    if (device == null || clientController == null) return;
    try {
      isClose = true;
      activityFullBinding.textureViewLayout.removeView(clientController.getTextureView());
      finish();
    } catch (Exception ignored) {
    }
  }

  // 设置按钮监听
  private void setButtonListener() {
    activityFullBinding.buttonBack.setOnClickListener(v -> clientController.handleAction("buttonBack", null, 0));
    activityFullBinding.buttonHome.setOnClickListener(v -> clientController.handleAction("buttonHome", null, 0));
    activityFullBinding.buttonSwitch.setOnClickListener(v -> clientController.handleAction("buttonSwitch", null, 0));
    activityFullBinding.buttonSwitchDevice.setOnClickListener(v -> showSwitchDeviceDialog());
    activityFullBinding.buttonApp.setOnClickListener(v -> {
      clientController.handleAction("changeToApp", null, 0);
      changeBarView();
    });
    activityFullBinding.buttonMini.setOnClickListener(v -> clientController.handleAction("changeToMini", null, 0));
    activityFullBinding.buttonSmall.setOnClickListener(v -> clientController.handleAction("changeToSmall", null, 0));
    activityFullBinding.buttonClose.setOnClickListener(v -> Client.sendAction(device.uuid, "close", null, 0));
    activityFullBinding.buttonRotate.setOnClickListener(v -> {
      clientController.handleAction("buttonRotate", null, 0);
      changeBarView();
    });
    activityFullBinding.buttonNavBar.setOnClickListener(v -> {
      setNavBarHide(activityFullBinding.navBar.getVisibility() == View.GONE);
      changeBarView();
    });
    activityFullBinding.buttonPower.setOnClickListener(v -> {
      clientController.handleAction("buttonPower", null, 0);
      changeBarView();
    });
    activityFullBinding.buttonLight.setOnClickListener(v -> {
      light = !light;
      activityFullBinding.buttonLight.setImageResource(light ? R.drawable.lightbulb_off : R.drawable.lightbulb);
      clientController.handleAction(light ? "buttonLight" : "buttonLightOff", null, 0);
      changeBarView();
    });
    activityFullBinding.buttonMore.setOnClickListener(v -> changeBarView());
    activityFullBinding.buttonAutoRotate.setOnClickListener(v -> {
      autoRotate = !autoRotate;
      AppData.setting.setAutoRotate(autoRotate);
      activityFullBinding.buttonAutoRotate.setImageResource(autoRotate ? R.drawable.un_auto : R.drawable.auto);
    });
  }

  // 导航栏隐藏
  private void setNavBarHide(boolean isShow) {
    activityFullBinding.navBar.setVisibility(isShow ? View.VISIBLE : View.GONE);
    activityFullBinding.buttonNavBar.setImageResource(isShow ? R.drawable.not_equal : R.drawable.equals);
    activityFullBinding.textureViewLayout.post(this::updateMaxSize);
    activityFullBinding.buttonMore.setImageTintList(ColorStateList.valueOf(getResources().getColor(isShow ? R.color.onCardBackground : R.color.onBlackBacnground)));
  }

  // 切换设备
  private void showSwitchDeviceDialog() {
    java.util.List<Device> devices = new java.util.ArrayList<>();
    for (Device d : AdbTools.devicesList) {
      if (!d.uuid.equals(device.uuid)) devices.add(d);
    }
    if (devices.isEmpty()) {
      PublicTools.logToast("switch", "没有其他可用设备", true);
      return;
    }
    String[] names = new String[devices.size()];
    for (int i = 0; i < devices.size(); i++) names[i] = devices.get(i).name;
    new android.app.AlertDialog.Builder(this)
      .setTitle("切换到设备")
      .setItems(names, (dialog, which) -> {
        Device target = devices.get(which);
        String oldUuid = device.uuid;
        String newUuid = target.uuid;
        // 先关闭旧连接
        Client.sendAction(oldUuid, "close", null, 0);
        // 延迟启动新连接，确保旧连接资源释放
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
          Client.startDevice(target);
          // 通知KeepAliveService更新连接
          KeepAliveService.updateConnection(newUuid);
        }, 300);
      })
      .setNegativeButton("取消", null)
      .show();
  }

  private void changeBarView() {
    boolean toShowView = activityFullBinding.barView.getVisibility() == View.GONE;
    boolean isLandscape = lastOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE || lastOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
    ViewTools.viewAnim(activityFullBinding.barView, toShowView, 0, PublicTools.dp2px(40f) * (isLandscape ? -1 : 1), (isStart -> {
      if (isStart && toShowView) activityFullBinding.barView.setVisibility(View.VISIBLE);
      else if (!isStart && !toShowView) activityFullBinding.barView.setVisibility(View.GONE);
    }));
  }

  private int lastOrientation = -1;

  @Override
  public void onSensorChanged(SensorEvent sensorEvent) {
    if (!autoRotate || Sensor.TYPE_ACCELEROMETER != sensorEvent.sensor.getType()) return;
    float[] values = sensorEvent.values;
    float x = values[0];
    float y = values[1];
    int newOrientation = lastOrientation;

    if (x > -3 && x < 3 && y >= 4.5) newOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    else if (y > -3 && y < 3 && x >= 4.5) newOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
    else if (y > -3 && y < 3 && x <= -4.5) newOrientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
    else if (x > -3 && x < 3 && y <= -4.5) newOrientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;

    if (lastOrientation != newOrientation) {
      lastOrientation = newOrientation;
      setRequestedOrientation(newOrientation);
    }
  }

  @Override
  public void onAccuracyChanged(Sensor sensor, int i) {

  }

  // 设置键盘监听
  private void setKeyEvent() {
    activityFullBinding.editText.requestFocus();
    activityFullBinding.editText.setInputType(InputType.TYPE_NULL);
    activityFullBinding.editText.setOnKeyListener((v, keyCode, event) -> {
      if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
        clientController.handleAction("writeByteBuffer", ControlPacket.createKeyEvent(event.getKeyCode(), event.getMetaState()), 0);
        return true;
      }
      return false;
    });
  }
}