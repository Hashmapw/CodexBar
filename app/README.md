# CodexBar Android

原生 Android 客户端与专为 **OPPO / ColorOS 水生设计**优化的多尺寸桌面卡片（支持 Android 8.0 及以上）。首页汇总 Mac 上启用的 AI 服务配额，默认突出展示**周限重置**倒计时，并提供横向筛选标签与余量预警。

## 手机与 OPPO 桌面卡片使用

1. 安装 APK。将 Mac 上的 `~/Library/Application Support/CodexBar Mobile/pairing.json` 私下传到手机（首次引导页支持一键复制路径）。
2. 打开 CodexBar，选择「导入 pairing.json 配对文件」，或在「连接设置」手动输入 HTTPS 快照地址和读取令牌。应用使用 Android Keystore 加密保存令牌，导入后可删除手机上的文件副本。
3. 在首页点「OPPO 桌面卡片」（或长按 OPPO 桌面空白处进入「卡片 / 插件中心」找到 **CodexBar**），提供三种原生规格：
   - **2×2 紧凑方形卡**（`CodexBar · 2×2 速览`）：无滚动冲突扁平布局，同屏紧凑容纳多达 **4 款 Agent**，自动展示各服务当前剩余最少的最紧缺窗口（Antigravity 默认展示 Gemini 5 小时额度；超过 4 款支持右上角翻页），原生支持 OPPO **2×2 叠放卡片**。
   - **4×2 横向双栏/三栏卡**（`CodexBar · 4×2 双栏`）：并排展示周限与会话/5 小时配额，服务较多时支持右上角翻页切换，原生支持 OPPO **4×2 叠放卡片**。
   - **4×3 全景配额大卡**（`CodexBar · AI 配额`）：自适应 2/3/4 栏分组卡片，支持卡片内上下滑动或点右上角播放键自动轮播。
4. **按尺寸与按 Agent 自由配置显示行为**：点击首页右上角卡片图标（或「卡片与显示设置」）可分别针对 **`2×2`、`4×2`、`4×3` 三个尺寸**配置：
   - 每个 Agent 的显示/隐藏与排列顺序；
   - 对于无法滚动或高度受限的卡片（`2×2` 单窗口、`4×2` 主/副双窗口），可为每个 Agent 单独指定具体配额窗口（如 `5 小时`、`每周`、`Gemini · 5 小时`、`Claude/GPT · 5 小时`）或智能策略（`剩余最少` / `5h优先` / `周限优先`），以及行数、列数、翻页键开关与 `4×3` 自动轮播/窗口精简。所有修改实时同步至桌面卡片，无需重新安装应用。
   - 在 OPPO 桌面长按任意一张卡片点「编辑」，还可开启「单独定制此卡片」使同尺寸的多张桌面卡片展示不同服务或窗口。
5. **ColorOS 后台保活建议**：若省电策略延后 15 分钟定时同步，可在应用「OPPO 桌面卡片」面板底部一键打开「应用详情 → 耗电管理」，开启「允许完全后台行为」。

## 构建

在 Android Studio 打开此目录，或使用 Gradle 8.7 和 JDK 17 运行 `gradle assembleDebug`。也可以直接使用本机 SDK 工具零依赖构建签名 APK：

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
python3 build-apk.py
adb install -r build/CodexBar.apk
```

脚本需要 JDK、SDK Platform 34 和 Build Tools 34.0.0。APK 保存在 `build/CodexBar.apk`，本地签名密钥保存在 `~/.android/codexbar-local.p12`。升级时使用相同的签名密钥。

中转部署和 Mac 上报设置见[服务器说明](../server/README.md)。
