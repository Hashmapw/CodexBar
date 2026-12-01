# CodexBar Android

原生 Android 客户端和可滚动、可调整大小的主屏幕小组件，支持 Android 8.0 及以上。首页汇总 Mac 上启用的 AI 服务。同一张桌面卡片按供应商分区，随快照增减和排序。首页「筛选」可选择在手机和桌面上显示的供应商。

## 手机上使用

1. 安装 APK。将 Mac 上的 `~/Library/Application Support/CodexBar Mobile/pairing.json` 私下传到手机。
2. 打开 CodexBar，选择「导入配对文件」。也可以在「连接设置」输入 HTTPS 快照地址和读取令牌。导入后可删除手机上的文件副本，应用用 Android Keystore 加密保存令牌。
3. 在应用里点「小组件」确认添加，或长按桌面空白处，在小组件列表里选择 **CodexBar · AI 配额**。
4. 每列对应一个供应商，常规宽度并排三列，宽卡片并排四列。更多供应商依次换排，在卡片内上下滑动即可查看配额和重置倒计时。右上角播放键可以按同样的分栏布局自动翻页。点暂停回到手动滚动列表。已有卡片覆盖安装后会自动使用分区视图。

Mac 登录用户的 LaunchAgent 每 2 分钟调用一次 `CodexBarCLI dashboard --no-cost`，按配置发布配额。服务器仅保存最后一次成功上传的快照。Android 通过 HTTPS 获取快照，后台请求间隔约 15 分钟，由系统调度；ColorOS 省电模式可能延后请求。点「刷新」可手动同步。桌面倒计时由系统 Chronometer 驱动。离线或 Mac 休眠时，客户端保留快照并显示其生成时间；经过重置时间后等待下一次有效快照，不推算新额度。

## 构建

在 Android Studio 打开此目录，或使用 Gradle 8.7 和 JDK 17 运行 `gradle assembleDebug`。本项目使用 Android SDK 34。也可以用同一份源代码和本机 SDK 工具构建 APK：

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
python3 build-apk.py
adb install -r build/CodexBar.apk
```

脚本需要 JDK、SDK Platform 34 和 Build Tools 34.0.0。APK 保存在 `build/CodexBar.apk`，本地签名密钥保存在 `~/.android/codexbar-local.p12`。升级时使用相同的签名密钥。

中转部署和 Mac 上报设置见[服务器说明](../server/README.md)。
