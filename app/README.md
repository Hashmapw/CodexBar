# CodexBar Android

原生 Android 客户端与多尺寸桌面卡片，针对 OPPO / ColorOS 优化（支持 Android 8.0 及以上）。首页汇总 Mac 上启用的 AI 服务配额，顶部概览卡默认显示最先重置的每周配额，并提供服务筛选和余量提醒。

## 手机与 OPPO 桌面卡片使用

1. 安装 APK，打开 CodexBar，输入服务器地址（如 `quota.example.com`）。
2. 在服务器上运行 `codexbar pair`（服务器已有 CodexBar CLI 时为 `codexbar-mobile pair`），把终端显示的 8 位配对码输入手机。配对码只含数字和大写字母，输错的 O、I、L 会自动按 0、1 处理，输满 8 位自动提交。每台手机持有自己的只读令牌，用 Android Keystore 加密保存，不再需要传输 `pairing.json`。右上角「连接与同步」可重新配对或断开这台手机，两者都会在服务器上撤销旧令牌。
3. 在首页「服务配额」右侧点「桌面卡片」，或长按桌面空白处，在「卡片」中找到 **CodexBar**。共有三种尺寸：
   - **2×2 速览**（`CodexBar · 2×2 速览`）：最多显示 4 个服务，每个服务显示一项配额（默认是余量最少的一项，Antigravity 默认显示 Gemini 5 小时）。服务更多时可在右上角翻页，支持 ColorOS 卡片叠放。
   - **4×2 双栏**（`CodexBar · 4×2 双栏`）：并排显示 2–3 个服务，每个服务显示主配额和副配额，服务较多时可在右上角翻页，支持叠放。
   - **4×3 全景**（`CodexBar · 4×3 全景`）：按 2–4 列显示全部配额，可在卡片内上下滑动，或轻点右上角播放键自动轮播。
4. **自定义卡片内容**：在「桌面卡片」面板点「自定义卡片内容」，可以分别为 `2×2`、`4×2`、`4×3` 设置：
   - 每个服务的显示/隐藏和排列顺序；
   - `2×2` 每个服务显示哪项配额，`4×2` 的主配额和副配额：可指定具体配额（如 `5 小时`、`每周`、`Gemini · 5 小时`、`Claude/GPT · 5 小时`），或使用规则（`余量最少` / `5 小时优先` / `周限优先`）；还可设置行数、列数、翻页和 `4×3` 的浏览方式。修改会立即同步到桌面卡片。
   - 在桌面长按一张卡片点「编辑」，选择「单独设置」，可让同尺寸的多张卡片显示不同的服务或配额。
5. **状态提示**：首页不显示常驻告警。Mac 离线、部分服务未更新、同步完成或设置保存时，顶部会弹出自动消失的提示；轻点右上角状态标签或任意服务卡片，可查看同步详情、精确重置时间或单个服务的设置。过时的数值在首页和桌面卡片上以灰色和删除线显示，并标注「过时」。
6. **后台同步**：桌面卡片每 15 分钟更新一次。如果省电策略导致更新延迟，可在右上角「连接与同步」或「桌面卡片设置」底部打开「应用详情 → 耗电管理」，开启「允许完全后台行为」。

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
