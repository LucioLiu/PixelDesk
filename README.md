# PixelDesk · An AI agent dashboard for your old Android phone

[中文](README.zh-CN.md) · [Download the Android APK](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk)

Turn a spare Android phone into a pixel-art desk. See when your AI agents are working, need your input, or have finished. You can also display usage limits and API balances.

## Use the clock on its own

Starting with 4.5.0, a fresh install opens the clock, date, battery and pixel scene without pairing. Use Home or system gestures to switch apps. The screen stays awake while PixelDesk is visible unless you turn this off in Settings. Existing pairings are preserved.

## Optional setup for tasks and usage

**Connect your Android phone to your computer with a USB data cable and ask your coding agent to set up PixelDesk.** Android 9 or later is required. The agent can install the app with ADB and set up the status service on your computer. Follow the prompts on your phone to authorize USB debugging.

Give your agent this prompt:

> Set up [PixelDesk](https://github.com/LucioLiu/PixelDesk) on this computer and my USB-connected Android phone. Install the latest APK, configure the host status service for the agent I use, pair the phone over Wi-Fi or Tailscale, and verify that a task status appears before I unplug the cable.

<img src="docs/pixel-desk.png" width="340" alt="PixelDesk showing a smiling laptop with a completed task and a sleeping handheld">

*PixelDesk home screen with demo data.*

Once paired, PixelDesk receives updates over Wi-Fi or Tailscale. Tap a device to see its tasks. You can connect T3 Code or publish task updates from another agent using a JSON snapshot.

[Manual setup without USB](docs/setup.md) · [Configuration and build reference (中文)](docs/configuration.zh-CN.md)
