# PixelDesk · Turn an old Android phone into an AI agent dashboard

[中文 · 闲置手机变 AI 工作台](README.zh-CN.md) · [Download the Android APK](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk)

Repurpose a spare phone as an always-on desk display for your AI coding agents. See which computer is working, which session needs your input, and how much of your AI subscription or API balance remains. Touch a device to see its tasks. Keep working on your main screen until something needs attention.

**PixelDesk 像素工作台**让旧手机、闲置安卓备用机变成桌面 AI 编程助手状态屏。把它放在电脑旁，就能查看 Agent 任务状态、待答复请求、套餐剩余额度和 API 余额。

<img src="docs/pixel-desk.png" width="340" alt="Pixel art laptop and handheld on an Android desk display, both outlined in amber for pending agent requests">

*Xiaomi 9 running a demo with two pending requests. Each device keeps its own indicator until its request clears.*

## What can I connect?

| Source | What appears on the phone |
| --- | --- |
| T3 Code | Running tasks, requests for input, failures and unread completions from the host's local database. Open the installed T3 app to respond. |
| Another agent CLI or harness | Publish a small JSON task snapshot from your own hook or wrapper. An optional same-origin task URL opens a web session when its control URL is configured on the phone. |
| Usage and quotas | Show configured Codex or OpenCode Go usage windows, Antigravity quota snapshots, DeepSeek API balance and more. Add a host-side quota plugin without rebuilding the APK. |

The header shows the phone’s battery percentage and charging state, even when hosts are offline. Set `header.battery` to `false` to hide it.

The phone displays status. Replies and approvals happen in the original tool. Choose pixel faces or a tiny terminal, preview all seven states, and switch between English and Chinese in Settings.

**App updates.** While PixelDesk is open, it periodically checks GitHub Releases. A dot on the settings gear indicates a newer version. Open **Settings → Check for updates → Download and install**. Android asks you to allow installation from PixelDesk the first time and confirm each upgrade. Devices running 4.0.1 or earlier need one APK upgrade to get this feature.

## Try it with one phone and one computer

You need Android 9+ and Python 3.9+ on the computer. The following macOS/Linux example works with a sample task and requires no T3 installation or API keys.

1. Install the [PixelDesk APK](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk) on the phone. Clone this repository on the computer and open a terminal in it.
2. Create a private configuration and a sample request:

    ```sh
    umask 077
    mkdir -p private
    python3 -c 'import secrets; print(secrets.token_hex(32))' > private/device.key
    echo '{"device_key_path":"private/device.key","task_snapshot_path":"private/tasks.json"}' > private/status.json
    echo '{"tasks":[{"id":"hello","agent":"Local agent","title":"Review the first draft","status":"waiting"}]}' > private/tasks.json
    ```

3. Set `HOST` to this computer's Tailscale IP or trusted LAN IP. Generate the private pairing link and start the service from the repository root:

    ```sh
    HOST=192.168.1.20  # replace with your computer's address
    python3 host/pair.py "$HOST" private/status.json
    MI9_STATUS_CONFIG=private/status.json python3 host/status.py "$HOST"
    ```

4. Open the private link on the phone or paste it into PixelDesk, then tap **Connect**. A laptop appears with a pending request. From the same repository in another terminal, run `echo '{"tasks":[]}' > private/tasks.json` to see it go idle.

Use a trusted network. The status protocol sends its reusable read-only token over TCP; Tailscale provides encrypted transport. Keep the link private. Open the APK link in the phone browser and share the private pairing link with your own phone. Both steps work without USB. For access over cellular or from another location, use the host’s Tailscale address and keep the host service and both Tailscale clients online. App updates only need internet access to GitHub and work even while the host is off.

## Make it your desk

- **Use T3 directly.** Replace `task_snapshot_path` with `"t3_database_path":"~/.t3/userdata/statev2.sqlite"` and restart the host service.
- **Connect another agent.** Use the [command wrapper](examples/publish_task.py) or write task updates from your runner. A waiting signal must come from the integration.
- **Add computers or change the artwork.** Start with the [multi-device configuration](examples/desk.json). Device skins, room layout, quota meters and shortcuts are configurable.
- **Connect quota sources.** The [host configuration example](host/status.config.sample.json) lists supported sources. Credentials stay on the host.
- **Build from source.** Install JDK 17 or 21, Android SDK Platform 30 and Build Tools 35.0.0. Set `JAVA_HOME`, `ANDROID_HOME` and your Java path, then run `./build.sh`. The APK is written to `build/PixelDesk.apk`.

Tested on a Xiaomi 9 and Redmi K60 Ultra. See the [configuration and protocol reference (Chinese)](README.zh-CN.md) for plugin contracts, task links and custom skins.
