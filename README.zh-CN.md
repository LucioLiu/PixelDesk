# PixelDesk 像素工作台 · 旧手机 AI Agent 状态屏

[English](README.md) · [下载 Android APK](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk)

把闲置安卓手机放在电脑旁，就能看到 AI Agent 正在做什么、什么时候等你答复、哪些任务已经完成。也可以显示套餐剩余额度和 API 余额。

## 独立使用

从 4.5.0 起，新安装打开后就能看时间、日期、电量和像素桌景。按手机主页键或使用系统手势可随时离开。应用只在前台保持常亮，可在齿轮设置中关闭。已有配对会继续使用。

## 可选操作 · 连接电脑查看任务和额度

**建议先用 USB 数据线把安卓手机连到电脑，直接让你平时用的 Agent 接入和配置 PixelDesk。** 手机需要 Android 9 或更新版本。Agent 可以通过 ADB 安装应用，并配置电脑上的状态服务。手机弹出 USB 调试授权时，按提示确认。

可以直接把这句话发给 Agent：

> 帮我把 [PixelDesk](https://github.com/LucioLiu/PixelDesk) 配到这台电脑和用数据线连着的安卓手机上。安装最新版 APK，接入我现在用的 Agent，配置 Wi-Fi 或 Tailscale 配对。先确认手机能显示任务状态，再告诉我可以拔线。

<img src="docs/pixel-desk.png" width="340" alt="PixelDesk 首页：上方电脑完成任务后歪嘴笑，下方掌机正在睡觉">

*PixelDesk 首页，使用演示数据。*

配好就可以拔线。PixelDesk 通过 Wi-Fi 或 Tailscale 更新状态，点桌上的像素设备就能看任务。支持 T3 Code，也可以用 JSON 快照接入其他 Agent。

[无线手动配对](docs/setup.md#无线手动配对) · [配置、构建与接入参考](docs/configuration.zh-CN.md)
