# CodexBar Android

原生 Android 客户端与专为 **OPPO / ColorOS 水生设计**优化的多尺寸桌面卡片（支持 Android 8.0 及以上）。首页汇总 Mac 上启用的 AI 服务配额，默认突出展示**周限重置**倒计时，并提供横向筛选标签与余量预警。

## 手机与 OPPO 桌面卡片使用

1. 安装 APK，打开 CodexBar，输入中转服务器地址（如 `quota.example.com`）。
2. 在服务器上运行 `codexbar pair`（服务器已有 CodexBar CLI 时为 `codexbar-mobile pair`），把终端显示的 8 位配对码输入手机。配对码只含数字和大写字母，输错的 O、I、L 会自动按 0、1 处理，输满 8 位自动提交。每台手机持有自己的只读令牌，用 Android Keystore 加密保存，不再需要传输 `pairing.json`。右上角「连接设置」可重新配对或断开这台手机，两者都会在服务器上撤销旧令牌。
3. 在首页「服务配额」右侧点「桌面卡片」（或长按 OPPO 桌面空白处进入「卡片 / 插件中心」找到 **CodexBar**），提供三种原生规格：
   - **2×2 紧凑方形卡**（`CodexBar · 2×2 速览`）：无滚动冲突扁平布局，同屏紧凑容纳多达 **4 款 Agent**，自动展示各服务当前剩余最少的最紧缺窗口（Antigravity 默认展示 Gemini 5 小时额度；超过 4 款支持右上角翻页），原生支持 OPPO **2×2 叠放卡片**。
   - **4×2 横向双栏/三栏卡**（`CodexBar · 4×2 双栏`）：并排展示周限与会话/5 小时配额，服务较多时支持右上角翻页切换，原生支持 OPPO **4×2 叠放卡片**。
   - **4×3 全景配额大卡**（`CodexBar · AI 配额`）：自适应 2/3/4 栏分组卡片，支持卡片内上下滑动或点右上角播放键自动轮播。
4. **按尺寸与按 Agent 自由配置显示行为**：在「桌面卡片」面板点「自定义各尺寸卡片与各 Agent 显示行为」，可分别针对 **`2×2`、`4×2`、`4×3` 三个尺寸**配置：
   - 每个 Agent 的显示/隐藏与排列顺序；
   - 对于无法滚动或高度受限的卡片（`2×2` 单窗口、`4×2` 主/副双窗口），可为每个 Agent 单独指定具体配额窗口（如 `5 小时`、`每周`、`Gemini · 5 小时`、`Claude/GPT · 5 小时`）或智能策略（`剩余最少` / `5h优先` / `周限优先`），以及行数、列数、翻页键开关与 `4×3` 自动轮播/窗口精简。所有修改实时同步至桌面卡片，无需重新安装应用。
   - 在 OPPO 桌面长按任意一张卡片点「编辑」，还可开启「单独定制此卡片」使同尺寸的多张桌面卡片展示不同服务或窗口。
5. **流体云轻量化状态反馈与弹窗减负**：界面遵循 **OPPO ColorOS 水生设计（Aquamorphic Design）** 与 **流体云（Fluid Cloud）** 交互准则——首页不堆砌常驻告警横幅或冗余「正常」角标。Mac 离线、部分服务读取受限、同步完成或配置保存时，通过顶部自动消失的**流体云胶囊浮窗**提示；轻点右上角状态胶囊或任意服务卡片，即可打开底部悬浮弹窗查看详细同步诊断、精确重置时刻或单服务配置。过时数值在首页与桌面卡片上均以柔和灰阶与删除线标示。
6. **ColorOS 后台保活建议**：若省电策略延后 15 分钟定时同步，可在右上角「连接与同步状态」弹窗或「桌面卡片设置」底部一键打开「应用详情 → 耗电管理」，开启「允许完全后台行为」。

## 构建

在 Android Studio 打开此目录，或使用 Gradle 8.7 和 JDK 17 运行 `gradle assembleDebug`。也可以直接使用本机 SDK 工具零依赖构建签名 APK：

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
python3 build-apk.py
adb install -r build/CodexBar.apk
```

脚本需要 JDK、SDK Platform 34 和 Build Tools 34.0.0。APK 保存在 `build/CodexBar.apk`，本地签名密钥保存在 `~/.android/codexbar-local.p12`。升级时使用相同的签名密钥。

`ANDROID_DEBUGGABLE=1 python3 build-apk.py` 生成仅供测试的 `build/CodexBar-debuggable.apk`。它额外信任用户安装的 CA，便于在模拟器上连接使用自签名证书的本地中转（`python3 server/relay.py serve` 前面加一层 TLS）；正式版只信任系统 CA。

中转部署和 Mac 上报设置见[服务器说明](../server/README.md)。
