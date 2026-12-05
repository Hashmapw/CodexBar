# CodexBar 移动配额中转

需要已验证的 SSH 主机、公网信任的 HTTPS 证书、现有 nginx TLS 站点和 systemd。安装脚本适用于单个 server 块的站点文件，远端账号需要能通过免密 sudo 配置 nginx。示例在 Mac 上的仓库根目录运行：

```sh
python3 server/install.py USER@HOST https://HOST /path/to/tls-vhost.conf \
  --cli /path/to/CodexBar.app/Contents/Helpers/CodexBarCLI
```

脚本在服务器上安装一个只监听本机端口的小型中转服务（`codexbar-mobile.service`，Python 标准库，以独立的 `codexbar-mobile` 系统账号运行），在站点里加入两个精确匹配的路径 `/codexbar-mobile/v1/pair` 和 `/codexbar-mobile/v1/snapshot` 并反向代理到它，测试 nginx 配置后重载，失败则恢复原配置。随后在 Mac 创建用户 LaunchAgent，每 2 分钟通过 SSH 原子替换服务器上的 `/var/lib/codexbar-mobile/snapshot.json`。重复运行脚本会更新中转服务，已配对的手机不受影响。

## 配对手机

1. 在手机 CodexBar 输入服务器地址（如 `HOST` 或 `https://HOST`）。
2. 在服务器上运行 `codexbar pair`，或在 Mac 上运行 `ssh -t USER@HOST codexbar pair`。终端显示 8 位配对码（数字和大写字母，不含容易混淆的 I、L、O、U），10 分钟内有效，只能用一次。
3. 在手机上输入这 8 位字符，手机显示配对成功、服务器终端显示「已配对」即完成。

如果服务器上已经有其他 `codexbar` 命令（例如 CodexBar CLI），安装脚本不会覆盖它，配对命令改为 `codexbar-mobile pair`。安装用户会加入 `codexbar-mobile` 组，重新登录后无需 sudo；在此之前命令会自动通过 sudo 运行。安装时加上 `--pair` 可在安装完成后直接显示配对码。

| 命令 | 作用 |
| --- | --- |
| `codexbar pair` | 生成一次性配对码，等待手机输入 |
| `codexbar devices` | 列出已配对的手机和最近同步时间 |
| `codexbar revoke ID` | 撤销一台手机的访问（`all` 撤销全部） |
| `codexbar status` | 查看中转服务和最近一次 Mac 快照 |

## 安全设计

- 配对码只在 `pair` 命令运行期间存在于内存中；按 Ctrl+C 或 SSH 断开即作废。配对码有效期间累计 10 次错误尝试会让它提前作废，每个来源地址每分钟最多尝试 5 次、每小时 30 次。
- 每台手机配对后得到自己的随机令牌，用 Android Keystore 加密保存。服务器只保存令牌的 SHA-256 摘要（`/var/lib/codexbar-mobile-relay/devices.json`），不保存可用的凭据。手机里「断开这台手机」和重新配对都会在服务器上撤销旧令牌。
- 快照只保留已启用的服务、窗口、余额、剩余比例、测量时间和重置时间。账号身份、原始错误、成本历史和服务商凭据不进入快照，中转服务也不经手 Mac 上的任何登录信息。
- 旧版本生成的 `pairing.json` 不再需要。再次运行安装脚本时，它的令牌会迁移为服务器上名为「旧配对文件」的设备（ID `legacy`），用旧文件配对的手机继续可用，Mac 上的文件随后删除。可用 `codexbar revoke legacy` 撤销。

## Mac 离线时

服务器保留最后一次成功上传的快照。手机仍显示这份数据里的额度，并依据服务器时间判断数据新旧：快照超过 15 分钟未更新时标记「Mac 离线」，桌面卡片以删除线显示过时的数值。某个服务在 Mac 上读取失败时，手机保留它上次成功读取的额度并标记为过时，其他服务照常更新。

## 维护

用 `launchctl print "gui/$(id -u)/com.codexbar.mobile.publish"` 查看 Mac 上报任务，`sudo systemctl status codexbar-mobile` 和 `journalctl -u codexbar-mobile` 查看中转服务。中止上报可执行 `launchctl bootout "gui/$(id -u)/com.codexbar.mobile.publish"` 并移走对应的 LaunchAgents plist。停用手机访问可移除 nginx 站点里的 `include /etc/codexbar-mobile/snapshot.conf;`，测试并重载 nginx，再执行 `sudo systemctl disable --now codexbar-mobile`。发布者继承安装时的 CLI 搜索路径和已设置的 Claude/Codex 配置目录；更换本机 CLI 路径或登录目录后可重新运行安装脚本。

使用 ReClaude 时，先在 Mac 配置[本地配额读取](../docs/claude.md#reclaude-local-quota-cache-macos)，再给上述安装命令加上 `--reclaude`。手机会跟随 ReClaude 当前绑定的账号，保留配额原始测量时间和各窗口的重置时间。当前账号暂时无法读取时，手机显示该账号上次成功读取的额度并标记为过时。

Android 客户端和小组件见[使用说明](../app/README.md)。
