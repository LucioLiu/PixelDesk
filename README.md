# PixelDesk · Android pixel clock and AI task dashboard

[中文说明](README.zh-CN.md)

**A phone alone gives you the clock, date, battery level and a pixel scene that changes with local time.** Live AI tasks, usage limits and API balances require a connected host and additional setup.

## Install with just a phone

1. On Android 9 or later, [download PixelDesk.apk](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk) in your phone browser. No computer, cable or USB debugging is needed.
2. Open the APK from Downloads. If Android asks, verify the download came from this project's GitHub release before allowing installs from that browser. You can revoke that permission afterwards.
3. A fresh install opens the clock. Skip host pairing, tap the window to preview different times of day, or use Settings to toggle **Keep screen on while open**. Use Home or system gestures to switch apps.

To upgrade, use Settings → **Check for updates** or install over the previous version to keep existing pairings. If an older version took over Home, select your original launcher in Android's default home app settings.

## When do I need a host?

- **T3 tasks** can use T3 Connect with read-only authorization and an online T3 Code host. This route needs no PixelDesk status service and does not supply balances or quotas.
- **Other agents, synced T3 unread markers, quotas and balances** require a computer or server running the PixelDesk status service with the relevant data sources configured. Use a trusted LAN or Tailscale network. The default is TCP port 13774 on the host. Do not expose it to the public internet. Phone-only AI account balance queries are not supported.
- **Away from home**, keep both devices on the same Tailscale network. When a host sleeps, shuts down or loses connectivity, its data stops updating. Cached values are historical. The clock still works.

## Missing a usage card?

Tap **Manage** beside **Plans & balances** to restore a hidden card. Tap a failed card for instructions. Detailed diagnostics require the updated host module `host/quota_sources.py`. Restart the service after updating and remove `show_unavailable: false` for sources you want to keep visible. Installing the APK alone does not update the host.

## Optional setup for tasks and usage

**Connect your Android phone to your computer with a USB data cable and ask your coding agent to set up PixelDesk.** Android 9 or later is required. The agent can install the app with ADB and set up the status service on your computer. Follow the prompts on your phone to authorize USB debugging.

Give your agent this prompt:

> Set up [PixelDesk](https://github.com/LucioLiu/PixelDesk) on this computer and my USB-connected Android phone. Install the latest APK, configure the host status service for the agent I use, pair the phone over Wi-Fi or Tailscale, and verify that a task status appears before I unplug the cable.

<img src="docs/pixel-desk.png" width="340" alt="PixelDesk showing a smiling laptop with a completed task and a sleeping handheld">

*Connected host demo. Tasks and quotas are absent in standalone mode.*

Once paired, PixelDesk receives updates over Wi-Fi or Tailscale. Tap a device to see its tasks. You can connect T3 Code or publish task updates from another agent using a JSON snapshot.

[Manual setup without USB](docs/setup.md) · [Configuration and build reference (中文)](docs/configuration.zh-CN.md)
