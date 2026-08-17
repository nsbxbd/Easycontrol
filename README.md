# 易控修改版（Easycontrol Modified）

基于 [mingzhixian/Easycontrol](https://github.com/mingzhixian/Easycontrol) 的修改版本。

## 原始项目

易控 - 帮助你方便的使用手机远程控制手机。基于 Scrcpy 大量魔改，实现了安卓端控制安卓端。

## 修改说明

本作品基于 Easycontrol 修改，遵循 GNU General Public License v3.0 (GPLv3) 协议。

### 修改内容（2026-08-17）

相比原始版本，本修改版增加了以下功能：

#### 核心功能
- **去激活** - 移除官方激活验证，直接使用
- **后台保活** - 息屏后保持连接不断开
- **IPv6同步** - 通过 ntfy.sh 自动同步 IPv6 地址
- **IP回退** - IPv6 → 固定IP → ADB 中继，智能回退

#### 新增功能
- **连接状态通知** - 实时显示连接状态（已连接/重连中/已断开）
- **智能连接排序** - 记住上次成功类型，下次优先尝试
- **一键切换设备** - 浮动按钮快速切换多台设备
- **连接失败诊断** - 自动分析连接失败原因并提示
- **FPS性能显示** - 实时显示帧率、延迟等性能数据
- **低延迟解码** - 优化视频/音频解码延迟

## 开源协议

本项目遵循 **GNU General Public License v3.0 (GPLv3)** 协议。

您可以：
- ✅ 个人使用
- ✅ 学习研究
- ✅ 修改分发（需继续使用 GPLv3 协议开源）
- ✅ 商用（需开源修改代码）

您不能：
- ❌ 闭源分发修改版本

完整的许可证文本见 [LICENSE](LICENSE) 文件。

## 构建方法

```bash
./gradlew :server:copyRelease :app:assembleRelease
```

APK 输出路径：`app/build/outputs/apk/release/app-release-unsigned.apk`

## 致谢

- [mingzhixian/Easycontrol](https://github.com/mingzhixian/Easycontrol) - 原始项目
- [Genymobile/Scrcpy](https://github.com/Genymobile/scrcpy) - 底层投屏引擎
