# PixelDesk 配置参考

[返回中文首页](../README.zh-CN.md) · [手动配对示例](setup.md)

## 独立使用和退出

4.5.0 起，PixelDesk 作为普通应用打开，保留系统导航。没有设备配置时直接显示本机时钟、电量和桌景，点「连接电脑」可配对。已有配置的设备继续按原配置加载。连接中断时，保留上次取得的缓存。

点齿轮可以关闭「使用时保持屏幕常亮」，也可点「回到手机桌面」。切换到其他应用后，手机恢复系统的自动息屏设置。旧版用户如果按主页键反复回到 PixelDesk，可从通知栏进入系统设置，搜索「默认桌面」并选择系统桌面。升级后若系统提示选择主屏应用，选择原手机桌面。

## 配置一张工作桌

房间背景由项目的像素绘图脚本生成。安装 Python 和 Pillow 后，运行 `python3 art/render_studio.py room.png` 可重绘默认桌景。

复制 `examples/desk.json` 到项目外，将每个设备的 `host` 设为局域网或 Tailscale 地址，`key` 填对应状态服务的设备令牌。设备可以增删、改名、换皮肤；`id` 是设备和本地缓存的标识，请为每台机器设置稳定且唯一的值。每页显示皮肤定义的工位数，多出的设备左右滑动换页。

## 刷新和备用连接

首页在线数旁的「刷新」立即检查所有设备。点进一台设备，也可在任务标题旁单独刷新或重试。连接失败时，任务页会显示每条线路的检查结果和上次更新时间。之前取得的任务会标为上次状态。

- **同一台主机有多个地址。** 在设备任务页打开「连接设置」，每行填一个地址，沿用同一状态服务的端口和令牌。初始配置也可在 `host` 之外填写 `"addresses": ["computer.local", "你的 Tailscale 地址"]`。
- **T3 Connect。** 在 T3 Code 主机启用 T3 Connect，从「共享与访问」复制同一个 T3 环境的 HTTPS MCP URL。在 PixelDesk 首次连接页或该设备的「连接设置」粘贴，按 T3 Code 页面提示选择「只读」并返回 PixelDesk。云连接直接读取 T3 任务，可以在 PixelDesk 主机状态服务不可用时继续工作。余额和 T3 的未读标记需要状态服务。其他 Agent 通过状态服务接入。云授权过期后，可从「连接设置」重新授权。

打开应用、切换网络和手动刷新时，PixelDesk 同时检查已配好的线路，先显示最早拿到的有效任务状态。平时使用当前线路，每约 30 秒比较一次备用线路。备用线路连续两次明显更快时会接管。当前线路失败时，应用会试其余线路。

默认皮肤含笔记本、掌机和显示器三种原创 PNG。房间、设备摆位、精灵、屏幕文字和触摸区域在 `android/assets/skins/studio.json` 定义，坐标单位为原画像素。可以把自定义主题 JSON 和图片放进手机应用配置目录，再修改 `desk.json` 的 `theme`。相对路径优先读取该目录里的文件，其次读 APK 自带素材；改配置后重新启动应用即可。

### 可替换组件

**应用更新。** PixelDesk 打开时会定期检查 GitHub 正式版。齿轮出现小圆点时，点 **设置 → 检查更新 → 下载并安装**。首次安装需按 Android 提示允许来自 PixelDesk 的安装请求，之后每次升级只需确认安装。4.0.1 及以前的版本需要先覆盖安装一次才能获得此入口。

默认首页顶部显示时钟、日期、手机电量及充电状态和在线主机数。在 `desk.json` 的 `header` 中可独立关闭 `clock`、`date`、`battery` 或 `connections`。底部快捷键可用 `actions` 数组排序或替换，字段见 `android/assets/layout.json`；其中 `agents` 打开设备任务页，`app` 接受应用包名，`inbox` 打开未读列表，`sleep` 手动息屏。

要单独安装一种设备外形，可在 `desk.json` 添加 `"deviceSkins":{"my-laptop":"skins/my-laptop.json"}`，再把设备的 `skin` 设置为 `my-laptop`。组件文件包含 `image`、`screen`、`hit`，格式与主题文件中的单个精灵相同；PNG 与 JSON 都可放在应用配置目录。主题负责摆位，设备组件负责外形、文字区域和点击范围。

### 点设备后去哪里

点像素设备进入该主机的任务页。任务按上报的 Agent 名称分组，显示待答复、运行中、完成和失败。可以在手机配置的每台设备下声明控制入口，例如：

```json
"agentEntries": {
  "Build Agent": {"url": "https://build.example.net/"},
  "T3": {"package": "com.t3tools.t3code"}
}
```

组名与主机上报的 `agent` 完全匹配。组标题旁的「打开」进入该工具；如果任务附带与配置网址同源的 `web_url`，点带箭头的任务卡可直接进入对应会话。手机沿用目标工具自己的登录和权限。只有状态的来源可以省略入口。T3 默认打开已安装的 Android 应用。首页快捷键和设备页入口独立配置。

## Android 构建与安装

需要 JDK 17 或 21、Android SDK Platform 30、Build Tools 35.0.0、zip 和 adb。设置 `JAVA_HOME`、`PATH` 和 `ANDROID_HOME` 后执行：

```sh
./build.sh
adb install -r build/PixelDesk.apk
adb shell mkdir -p /sdcard/Android/data/home.desk.clock/files
adb push /path/to/your/desk.json /sdcard/Android/data/home.desk.clock/files/desk.json
adb shell am force-stop home.desk.clock
adb shell am start -n home.desk.clock/.Panel
```

首次构建会在 build 里生成本地测试签名。升级已有安装需使用同一签名，通过 `SIGNING_KEYSTORE` 与 `PIXELDESK_STORE_PASS` 指定。手动息屏使用可选的 Android 无障碍服务。常亮和返回手机桌面均无需该权限。

## 用量卡片消失或没有数字

1. 在手机上点「套餐与余额」旁的「管理」，或点齿轮 →「用量管理」。勾选要放回首页的服务。这里只列出电脑已提供的服务。
2. 卡片上有「点此查看步骤」时，点开查看电脑端要做什么。比如在 T3 Code 设置里找到 OpenCode，开启「用量访问」，或更新 Antigravity。电脑能看到额度后，点手机的「刷新主机」。刷新只会重读主机数据，无法代替第三方登录或授权。
3. 如果列表里没有这项服务，先确认已连接 PixelDesk 状态服务。只连 T3 Connect 无法取得额度。再检查电脑的 `quota_sources`，删除对应项的 `show_unavailable: false` 并重启服务，让故障时也能看到卡片。

旧版主机要显示详细原因，请更新主机的 `host/quota_sources.py`，保留自己的配置和设备令牌，重启状态服务。Antigravity 可按[样例配置](../host/status.config.sample.json)使用 `antigravity_auto`，同时检查 T3 和 Tokei。仅对同一账号使用这两种来源。如使用不同账号，请分别配置为两个不同名称的 `t3` 和 `tokei_antigravity` 服务。

## 每台主机的状态服务

`host/status.py` 需要 Python 3.9+，默认通过 SQLite 读取 T3 的本地状态库，也可以读取其他 Agent 发布的 JSON 快照。复制 `host/status.config.sample.json` 到项目外，删掉不用的额度源，调整剩下的路径。每个主机单独配置，未配置任何额度源时也能显示任务。

```sh
umask 077
openssl rand -hex 32 > /path/to/private/device.key
MI9_STATUS_CONFIG=/path/to/private/status.config.json python3 host/status.py YOUR_TAILSCALE_IP
```

在该配置中将 `device_key_path` 指向刚生成的文件，手机端对应设备使用同一令牌。默认 TCP 端口 13774，可通过主机配置的 `port` 和手机设备的 `port` 同步改变。只在可信局域网或 Tailscale 私网内开放此服务。主机可用 `python3 host/status.py LAN_IP TAILSCALE_IP` 同时监听两个地址。某个地址暂时不可用时，状态服务会保留其他监听并定期重试。用户空间模式的 Tailscale 可让服务监听回环地址，再使用 tailnet 内的 TCP Serve 转发。

数据源支持 T3 窗口百分比、Tokei Antigravity、GoGauge 授信余额及 DeepSeek 官方余额查询。后两者金额与订阅百分比分开显示。DeepSeek API 凭据留在主机环境变量或本地私有配置指向的凭据文件；手机只接收显示值、观测时间和状态。首页用像素卡显示每家一个代表额度或账户余额。点卡片查看全部时间窗和采样时间，同名套餐合并显示。每页最多六项；有更多来源时点页码切换。图标、颜色、简称和优先显示的窗口可用 desk.json 的 meters 字段指定 JSON 文件覆盖（格式见 android/assets/skins/meters.json）。

### 接入其他 Agent

在主机配置里设置 `task_snapshot_path`。设置后，任务数据全部来自该文件，主机可以没有 T3 和 T3 数据库。额度源仍按 `quota_sources` 独立配置。最小配置如下。

```json
{
  "device_key_path": "/path/to/private/device.key",
  "task_snapshot_path": "/path/to/private/tasks.json"
}
```

让 Agent 的生命周期回调、自动化脚本或调度器在任务开始、等待答复及结束时写入完整的 UTF-8 JSON 快照。先写同目录下的临时文件，再原子替换正式文件。首次启动前可写入 `{"tasks":[]}` 表示空闲。服务在每次手机查询时重读文件。文件丢失或无效时，已通过令牌验证的手机会收到 `{"error":"task_source_unavailable"}`。

```json
{
  "tasks": [
    {
      "id": "build-42",
      "agent": "My CI",
      "title": "请确认发布版本",
      "status": "waiting",
      "web_url": "https://ci.example.com/builds/42"
    },
    {
      "id": "build-41",
      "agent": "My CI",
      "title": "运行测试",
      "status": "completed",
      "completed_at": "2026-11-29T09:00:00+08:00"
    }
  ]
}
```

| 字段 | 要求 |
| --- | --- |
| `id` | 稳定且在该主机上唯一，同一任务变更状态时保留原值，最多 200 字符。 |
| `agent`、`title` | 非空的可打印文本，分别最多 80、100 字符。 |
| `status` | `waiting` 等待答复、`running` 运行中、`completed` 完成、`failed` 失败。 |
| `completed_at` | 完成和失败时必填，接受带时区的 ISO 8601 或 Unix 秒数。 |
| `web_url` | 可选。手机可以打开的完整 HTTP(S) 链接，最多 2048 字符。使用你自己工具的登录页面或任务链接，避免在链接中携带令牌。 |

[示例命令包装器](../examples/publish_task.py) 在真实命令启动和退出时发布状态，并返回命令的退出码。把最后的 Python 命令换成自己使用的 Agent CLI 即可。示例每次写入一个任务，适合单进程独占一个快照文件。多任务集成由一个发布者汇总各任务后写入同一文件。对于人机交互事件，可由 Agent 的回调写入 `waiting`，收到答复后写回 `running`。

```sh
python3 examples/publish_task.py --id example-1 --agent "Local CLI" --title "本地任务" \
  /path/to/private/tasks.json -- python3 -c 'import time; time.sleep(15); print("finished")'
```

### 手机端状态协议

客户端通过 TCP（默认 13774）发送 UTF-8 设备令牌加换行，服务返回一行 UTF-8 JSON。返回值保留 `state`、`live`、`recent`、`quotas`。旧客户端从 `live` 的 `[title, waitingFlag]` 和 `recent` 的 `[id, status, completed_at, title]` 显示任务，其中等待标记为整数 1 或 0。

新客户端可读取顶层 `tasks` 数组，元素使用上面的任务对象字段。顺序为等待、运行、最近结束，前两类合计最多 16 条，结束任务最多 16 条。主机统一输出 UTC 的 ISO 8601 完成时间。T3 来源的 `agent` 为 `T3`。早期主机可能没有 `tasks`，客户端可继续读取 `live` 和 `recent`。

### 外部命令额度插件

将 `kind` 为 `external_command` 的条目加入主机配置的 `quota_sources`。样例配置里的「外部额度演示」用 Python 输出模拟数据，无需密钥。接入实际来源时，将 `command` 换成主机上可信的脚本及其参数，例如 `["python3", "~/.local/bin/my_quota.py"]`，并修改 `name`。状态服务在主机上直接执行参数数组，展开 `~`，使用服务进程的环境和权限。脚本需要凭据时，可从主机环境变量或私有文件读取。

命令须在 6 秒内正常退出，并在标准输出写入一份不超过 64 KiB 的 UTF-8 JSON 对象。每次返回一种额度。若同一供应商同时有订阅窗口和账户余额，可配置两个来源。

```json
{
  "observed_at": "2026-11-29T09:00:00+08:00",
  "windows": [
    {"label": "Weekly", "remaining_percent": 68.5, "resets_at": "2026-11-30T09:00:00+08:00"},
    {"label": "Monthly", "remaining_percent": 42}
  ]
}
```

```json
{
  "observed_at": "2026-11-29T09:00:00+08:00",
  "balance": {"currency": "USD", "amount": "12.34", "expires_at": "2026-12-31T09:00:00+08:00"},
  "stale": false
}
```

| 字段 | 要求 |
| --- | --- |
| `observed_at` | 必填，填写实际采样时间。接受带时区的 ISO 8601 字符串或 Unix 秒数。快于主机时钟 5 分钟以上的采样无效。 |
| `windows` | 包含 1 至 16 个窗口。`label` 为最多 40 个可打印字符的非空标签，`remaining_percent` 为 0 至 100 的剩余百分比，显示时舍入成整数。可选 `resets_at` 使用同样的时间格式。 |
| `balance` | `currency` 支持 `CNY` 和 `USD`。`amount` 为非负金额，可用数字或十进制字符串，最多 12 位整数和 2 位小数。可选 `expires_at` 使用同样的时间格式。 |
| `stale` | 可选布尔值，插件返回缓存数据时可设为 `true`。 |

`poll_every_seconds` 默认 60 秒，`stale_after_seconds` 指定采样多久后标记为「数据过期」。命令失败或输出无效时，服务保留上次有效采样并标记过期。首次采样失败时，默认显示「暂不可用」，可用 `show_unavailable: false` 隐藏。手机只接收校验后的显示字段。扩展字段和标准错误均留在主机。

### 无 USB 首次连接

安装 APK 后，手机与主机连同一可信 Wi-Fi 或 Tailscale 网络。启动主机状态服务，然后运行 `python3 host/pair.py 主机地址 /path/to/status.config.json`。同一台电脑的备用地址可用 `--also-host 备用地址` 一起写入链接。把输出的私密链接传给自己的手机，打开链接或点 PixelDesk 的「连接电脑」后粘贴，点「连接」。链接包含可重复使用的只读设备令牌，请勿公开。连接成功后下次打开会自动重连。手机只需安装 PixelDesk，有网页入口的 Agent 可以交给浏览器操作。
