# CodexBar 移动配额中转

需要已验证的 SSH 主机、公网信任的 HTTPS 证书与现有 nginx TLS 站点。安装脚本适用于单个 server 块的站点文件，远端账号需要有权限通过 sudo 配置 nginx。示例在 Mac 上的仓库根目录运行：

```sh
python3 server/install.py USER@HOST https://HOST /path/to/tls-vhost.conf --nginx-group www-data \
  --cli /path/to/CodexBar.app/Contents/Helpers/CodexBarCLI
```

脚本添加一个精确匹配的只读路径 `/codexbar-mobile/v1/snapshot`，测试 nginx 配置后重载，并在 Mac 创建用户 LaunchAgent。Mac 使用 SSH 上传，在服务器上原子替换 `/var/lib/codexbar-mobile/snapshot.json`。手机只需 HTTPS 读取令牌。投影保留已启用的服务、窗口、余额、剩余比例、测量时间和重置时间。账号身份、原始错误、成本历史和服务商凭据不进入快照。发布者继承安装时的 CLI 搜索路径和已设置的 Claude/Codex 配置目录；更换本机 CLI 路径或登录目录后可重新运行安装脚本。

用 `launchctl print "gui/$(id -u)/com.codexbar.mobile.publish"` 查看执行状态。中止上报可执行 `launchctl bootout "gui/$(id -u)/com.codexbar.mobile.publish"` 并移走对应的 LaunchAgents plist。撤销手机访问可移除 nginx 站点里的 `include /etc/codexbar-mobile/snapshot.conf;` 并测试、重载 nginx。配对文件和服务器读取令牌应私下保存。

使用 ReClaude 时，先在 Mac 配置[本地配额读取](../docs/claude.md#reclaude-local-quota-cache-macos)，再给上述安装命令加上 `--reclaude`。手机会跟随 ReClaude 当前绑定的账号，保留配额原始测量时间和各窗口的重置时间。测量超过 15 分钟或当前账号无法读取时，手机显示配额暂不可用。

Android 客户端和小组件见[使用说明](../app/README.md)。
