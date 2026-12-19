# PixelDesk · Manual setup

[Back to PixelDesk](../README.md) · [Configuration reference (中文)](configuration.zh-CN.md)

Only using the clock? [Install on your phone](../README.md#install-with-just-a-phone) and skip this guide. For direct pairing, keep the host service reachable on TCP 13774 by default, on a trusted LAN or Tailscale only.

只用时钟请看[手机安装说明](../README.zh-CN.md)，无需执行以下步骤。直连时需在主机运行状态服务，默认端口 TCP 13774，只在可信局域网或 Tailscale 内使用。

## One phone and one computer

[中文手动配对步骤](#无线手动配对)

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

4. Open the private link on the phone or tap **连接电脑 / Connect host** in PixelDesk and paste it, then tap **Connect**. A laptop appears with a pending request. From the same repository in another terminal, run `echo '{"tasks":[]}' > private/tasks.json` to see it go idle.

Use a trusted network. The status protocol sends its reusable read-only token over TCP; Tailscale provides encrypted transport. Keep the link private. Open the APK link in the phone browser and share the private pairing link with your own phone. Both steps work without USB. For access over cellular or from another location, use the host’s Tailscale address and keep the host service and both Tailscale clients online. App updates only need internet access to GitHub and work even while the host is off.

## Connect your own agent

- **T3 Code** — Replace `task_snapshot_path` in your host config with `"t3_database_path":"~/.t3/userdata/statev2.sqlite"` and restart the host service.
- **Other agents** — Publish task snapshots from your runner or start with the [example command wrapper](../examples/publish_task.py).
- **More devices and usage sources** — Start with the [desk example](../examples/desk.json) and [host config example](../host/status.config.sample.json).

## Refresh and switch connections

Tap **Refresh** beside the online count for all devices, or open a device and tap **Refresh** or **Retry** by the title. A failed device shows which routes failed and when it last fetched tasks.

Add another address of the same host in the device's **Connection** settings. To make both LAN and Tailscale available, pass both IPs to `host/status.py` and add the second address with `host/pair.py HOST CONFIG --also-host OTHER_HOST`. A missing listener is retried independently of the other addresses.

For **T3 Connect**, enable it on the host and copy the HTTPS MCP URL from T3 Code's **Sharing & access** settings. Paste that URL into PixelDesk on the first connection screen or in the device's **Connection** settings. In the browser, approve **Read only** and return to PixelDesk. This route reads T3 tasks through T3 Connect when the PixelDesk status service is down. Usage quotas and T3's synced unread markers need the status service.

PixelDesk checks the available routes when opened, when the phone switches networks, and on a manual refresh. It displays the first valid response, uses one route for normal updates, and periodically checks for a faster backup. If the active route fails, it tries the others automatically.

## 无线手动配对

手机需要 Android 9 或更新版本，电脑需要 Python 3.9 或更新版本。上面的命令在 macOS 和 Linux 上可直接演示一个等待答复的任务。

1. 用手机浏览器打开 [APK 下载链接](https://github.com/LucioLiu/PixelDesk/releases/latest/download/PixelDesk.apk)，按 Android 提示安装。把本仓库克隆到运行 Agent 的电脑。
2. 在仓库根目录执行上面的第 2 步，生成私有设备令牌、主机配置和示例任务。接入自己的 Agent 时，按[配置参考](configuration.zh-CN.md)调整任务来源。
3. 将上面的 `HOST` 改为电脑的 Tailscale 地址或可信局域网地址。运行上面的第 3 步，生成配对链接并启动状态服务。
4. 通过私密渠道把配对链接传到手机，直接打开链接，或在 PixelDesk 点「连接电脑」后粘贴链接，点「连接」。首页应出现一台等待答复的电脑。

配对链接含可重复使用的只读令牌，请仅交给自己的设备。状态服务使用 TCP，请在可信局域网或 Tailscale 私网内使用。要通过蜂窝网络查看状态，请让手机和主机接入同一 Tailscale 私网，保持主机开机并运行状态服务。应用更新只需要手机访问 GitHub。
