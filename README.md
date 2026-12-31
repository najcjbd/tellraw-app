# Tellraw Generator Android App

**中文** | [English](README.en.md)

## 项目简介

这是一个将原Python版tellraw.py转换为Android应用程序的项目，完整实现了所有原版功能，包括选择器转换、文本格式化、命令生成等。应用支持自动检查GitHub仓库的新版本发布，提供完整的版本管理体验。

## 🚀 主要功能

### 核心功能
- **🔄 选择器转换**: Java版与基岩版选择器互转
- **🎨 文本格式化**: 支持§颜色代码和格式代码
- **⚡ 命令生成**: 生成Java版和基岩版tellraw命令
- **🔍 智能检测**: 自动检测选择器类型和文本格式
- **⚠️ 提醒系统**: 转换警告和提示信息

### 版本管理功能
- **🔄 自动更新检查**: 自动检查GitHub仓库的最新Release版本
- **🧠 智能版本比较**: 使用语义化版本比较，避免误判相同版本
- **📢 更新通知**: 发现新版本时弹出详细通知对话框
- **🌐 一键下载**: 直接打开GitHub Releases页面下载新版本
- **⚙️ 检查控制**: 支持禁用版本检查功能，配置保存在本地沙盒

### 用户体验功能
- **📋 复制分享**: 一键复制命令到剪贴板或分享到其他应用
- **📚 历史记录**: 本地命令历史保存和管理
- **🎨 颜色代码快速输入**: 内置颜色代码快速选择器
- **📱 响应式设计**: 适配不同屏幕尺寸的设备
- **💾 文件导出**: 支持将历史记录写入自定义目录（直接文件路径）或应用沙盒

## 🏗️ 技术架构

### 技术栈
- **语言**: Kotlin 1.9.22
- **UI框架**: Jetpack Compose
- **架构**: MVVM + Repository模式
- **依赖注入**: Hilt 2.48
- **持久化**: JSON/TXT 文件（无数据库）
- **网络**: Retrofit 2.9.0 + OkHttp 4.12.0 + GitHub API
- **JSON处理**: Gson 2.10.1
- **构建工具**: Gradle 8.5 + Android Gradle Plugin 8.1.2

### 项目架构图
```
📱 Android App
├── 🎯 UI Layer (Jetpack Compose)
│   ├── 📱 MainScreen (主界面)
│   ├── 📱 HelpScreen (帮助页面)
│   └── 🎨 Components (UI组件)
│       ├── 🔔 UpdateDialog (更新通知)
│       ├── 📋 CommandResults (命令显示)
│       ├── 🎨 ColorCodeQuickInput (颜色代码输入)
│       ├── 📱 MNCodeDialog (§m§n代码处理)
│       ├── 📁 HistoryStorageSettingsDialog (历史记录存储设置)
│       └── 📝 FilenameInputDialog (文件名输入)
│
├── 🧠 ViewModel Layer (MVVM)
│   └── 📱 TellrawViewModel (主业务逻辑)
│       ├── 🔄 命令生成逻辑
│       ├── 📋 复制分享功能
│       ├── 🔄 版本检查管理
│       └── 💾 历史记录管理
│
├── 📊 Repository Layer (数据仓库)
│   ├── 📱 TellrawRepository (命令数据)
│   ├── 🔄 VersionCheckRepository (版本检查)
│   └── ⚙️ SettingsRepository (设置管理)
│
├── 🌐 Remote Layer (网络层)
│   ├── 📡 ApiService (自定义API)
│   └── 🐙 GithubApiService (GitHub API)
│
├── 💾 Local Layer (本地存储)
│   └── 🗄️ JSON/TXT 文件
│       └── 📝 CommandHistory (历史记录)
│
└── ⚙️ Util Layer (工具类)
    ├── 🔄 TextFormatter (文本格式化)
    ├── 🔄 SelectorConverter (选择器转换)
    └── 🎨 Components (UI组件工具)
```

## 🔄 版本检查功能详解

### 检查机制
应用启动时会自动检查GitHub仓库的最新Release版本：

1. **🕐 智能频率控制**: 24小时内只检查一次，避免频繁网络请求
2. **🔢 语义化版本比较**: 准确比较版本号（主版本.次版本.修订号）
3. **💾 本地配置存储**: 检查设置和版本信息保存在应用沙盒中
4. **🌐 网络错误处理**: 优雅处理网络异常和服务器错误
5. **🚫 用户控制**: 支持完全禁用版本检查功能

### 配置管理
- **✅ 启用/禁用**: 用户可以随时启用或禁用版本检查
- **💾 本地存储**: 配置保存在SharedPreferences和JSON文件中
- **📝 版本记录**: 记录当前版本和最后检查时间
- **⏰ 间隔控制**: 默认24小时检查间隔

## 🎯 核心功能实现

### 选择器转换
完整实现了Python版的选择器转换逻辑：

#### Java版特有参数
```kotlin
JAVA_SPECIFIC_PARAMS = listOf(
    "distance", "x_rotation", "y_rotation", "nbt", "team", "limit", "sort", 
    "predicate", "advancements", "level", "gamemode", "attributes"
)
```

#### 基岩版特有参数
```kotlin
BEDROCK_SPECIFIC_PARAMS = listOf(
    "r", "rm", "rx", "rxm", "ry", "rym", "hasitem", "family", "l", "lm", 
    "m", "haspermission", "has_property", "c"
)
```

### 文本格式化
支持所有Minecraft颜色代码和格式代码：

#### 颜色代码映射
```kotlin
TEXT_COLOR_CODES = mapOf(
    "§g" to "§6",  // minecoin_gold -> 金色
    "§h" to "§f",  // material_quartz -> 白色 
    "§i" to "§7",  // material_iron -> 灰色
    "§j" to "§8",  // material_netherite -> 深灰色
    "§m" to "§4",  // material_redstone -> 深红色 (特殊处理)
    "§n" to "§c",  // material_copper -> 红色 (特殊处理)
    "§p" to "§6",  // material_gold -> 金色
    "§q" to "§a",  // material_emerald -> 绿色
    "§s" to "§b",  // material_diamond -> 青色
    "§t" to "§1",  // material_lapis -> 深蓝色
    "§u" to "§d",  // material_amethyst -> 粉色
    "§v" to "§6",  // material_resin -> 金色
    // ... 更多颜色代码
)
```

#### 格式代码
- **§l**: 粗体
- **§m**: 删除线 (仅Java版)
- **§n**: 下划线 (仅Java版)
- **§o**: 斜体
- **§k**: 混乱字
- **§r**: 重置

### §m§n代码处理
提供了三种§m§n代码处理方式：

#### 方式一：字体方式（默认）
- **Java版**: 使用字体格式化代码（删除线/下划线）
- **基岩版**: 使用颜色代码（深红色/红色）
- **适用场景**: Java版需要保留字体效果，基岩版兼容

#### 方式二：颜色代码方式
- **Java版**: 使用颜色代码（深红色/红色）
- **基岩版**: 使用颜色代码（深红色/红色）
- **适用场景**: 两版都需要颜色效果

#### 方式三：§m/§n_c/f模式
- **使用格式**: §m_f（字体方式）、§m_c（颜色方式）、§n_f（字体方式）、§n_c（颜色方式）
- **特点**: 为每个§m/§n代码单独指定处理方式
- **适用场景**: 需要精细控制每个代码的处理方式

### 混合模式
混合模式允许为每个§m/§n代码单独选择处理方式：
- 输入框显示原始§m/§n代码
- 后台自动转换为§m_f/§m_c/§n_f/§n_c
- 每次输入§m/§n时弹出对话框选择处理方式

## ⚠️ JAVA基岩混合模式提示

当前JAVA基岩混合模式并不健全，可能存在以下问题：
- 转换结果可能不完全准确
- 某些参数组合可能无法正确处理
- 提醒信息可能不完整

建议在正式使用前先测试转换结果，确保符合预期。

## 🔄 合并模式说明

当选择器参数出现多次时，应用会根据参数类型进行合并：

### 合并逻辑选择

应用支持两种合并逻辑模式：

**模式一：源代码合并逻辑（混合模式）**
- 适用于同时包含Java版和基岩版特有参数的复杂场景
- 范围参数（distance, x_rotation, y_rotation, level）：取所有最小值的最小值和所有最大值的最大值
- 示例：distance=5..7, distance=3..9 → distance=3..9

**模式二：新合并逻辑（默认）**
- 适用于大多数场景
- 范围参数（distance, x_rotation, y_rotation, level）：选取差的绝对值最大的范围
- 示例：distance=5..7 (差2), distance=3..9 (差6) → distance=3..9

### 参数合并规则

**选取最大值的参数**：x, y, z, dx, dy, dz, r, rx, ry, l, c, limit
- 示例：x=8, x=9.5, y=5, y=6 → x=9.5, y=6

**选取最小值的参数**：rm, rxm, rym, lm
- 示例：rm=1, rm=3.5, rxm=-5.5, rxm=-1 → rm=1, rxm=-5.5

**范围参数（JAVA版）**：distance, x_rotation, y_rotation, level
- 根据所选合并逻辑进行处理

**负数支持**：
- 可以触及负数的参数（范围相关）：rx, rxm, ry, rym, x_rotation, y_rotation
- 可以是负数的参数（值相关）：c, x, y, z, dx, dy, dz

### 合并时机

应用会在以下时机进行参数合并：
1. **转换前合并**：在参数转换之前合并输入的重复参数
2. **转换后合并**：在参数转换之后合并可能产生的重复参数

## 📚 历史记录管理

### 本地存储
- 使用 TXT 文件存储命令历史（设置存 JSON）
- 支持搜索、加载、删除历史记录
- 自动保存每次生成的命令

### 文件导出
- **SAF支持**: 支持通过存储访问框架（SAF）选择导出位置
- **沙盒存储**: 未选择位置时默认保存到应用沙盒
- **文件处理**:
  - 文件不存在时自动创建
  - 文件存在时提示用户选择（追加或自定义文件名）
  - 支持自定义文件名（默认：TellrawCommand.txt）
- **格式规范**: 使用txt文本格式，包含命令、时间等信息

### 存储位置
- **选择目录**: 用户可通过内置目录选择器选择可写目录
- **应用沙盒**: 默认保存在`Android/data/[包名]/files/`目录
- **配置持久化**: 存储设置保存在本地，下次启动自动加载

## 🛠️ 构建说明

### 环境要求
- **IDE**: Android Studio Ladybug | 2024.2.1 或更高版本
- **JDK**: JDK 8 或更高版本（推荐 JDK 17+）
- **Android SDK**: API 24+ (Android 7.0)
- **Gradle**: 8.5+
- **Kotlin**: 1.9.22+

### 构建步骤
1. 📥 克隆项目到本地
   ```bash
   git clone https://github.com/najcjbd/tellraw-app.git
   ```
2. 📱 使用Android Studio打开项目
3. ⏳ 等待Gradle同步完成
4. 📱 连接Android设备或启动模拟器
5. ▶️ 点击运行按钮构建并安装应用

### 构建命令
```bash
# 调试版本
./gradlew assembleDebug

# 发布版本
./gradlew assembleRelease

# 运行测试
./gradlew test
```

### 文件访问
应用集成了 MTDataFilesProvider，允许 MT 管理器访问应用私有目录文件：

**使用方式**：
1. 编译并安装应用（debug 版本已自动集成）
2. 打开 MT 管理器
3. 在侧拉栏点击「添加本地存储」
4. 在应用列表中找到并选中此应用
5. 点击「选择」即可访问应用私有目录

**注意**：文件提供器仅在 debug 版本中注入。如需在 release 版本中也注入，在 `app/build.gradle` 中将 `debugImplementation` 改为 `implementation`。

### 云端构建配置
项目支持GitHub Actions云端构建：

```yaml
name: Android CI
on: [push, pull_request]
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
    - uses: actions/checkout@v4
    - name: Set up JDK 17
      uses: actions/setup-java@v4
      with:
        java-version: '17'
        distribution: 'temurin'
    - name: Grant execute permission for gradlew
      run: chmod +x gradlew
    - name: Build with Gradle
      run: ./gradlew test
```

## 🧪 测试

### 单元测试
```bash
./gradlew test
```

### 集成测试
```bash
./gradlew connectedAndroidTest
```

## ⚠️ 已知限制（非 UI）

> 这里记录"已经知道但暂未实现/无法完全等价"的能力边界。UI 交互问题不在此列。

- **实体 / 物品 / 方块 ID**：实体 ID 有对照表并按目标版本校验（Java 1.8.9–26.4 / 基岩 1.14.60.5–1.26.71.1）；物品/方块 ID 已接入跨版本可用性校验与 Java 已知原版重命名对照（Java 1.7–26.4、基岩 1.16.201–1.26.60 数据；覆盖 `grass`/`short_grass`、`chain`/`iron_chain`、1.13 扁平化常见别名、1.14 染料/告示牌、1.16 刷怪蛋等）。未收录的模组/自定义 ID 不告警，基岩 1.16.201 以下不校验以免误报。
- **items 谓词**：支持 id/`*`、`#物品标签`（内置 Java 26.3 原版物品标签表，如 `#minecraft:swords`）、`count`/`count~{min,max}`、`damage`、`custom_data~{...}` 等；附魔/属性等复杂组件只做 SNBT 子集匹配。Java 原版实测 **不接受 `items ... !id`**（ID 前不能取反，`!` 只能用于 `[]` 内的测试项，如 `*[!count=1]`）；网格遇到这种写法会提示并标为“未参与筛选”，不会反向排除所有实体。
- **slots 条件**：按文档语义判断"是否有匹配槽位源的槽位"（26.3 服务端实测：普通 `slot_range` 即使槽位为空也算存在；裸 `weapon` 等同主手 `weapon.mainhand`，不含副手）；支持内置槽位名/通配符（按原版 SlotRanges 校验：不接受 `hotbar.0..8` 这类区间、负槽位或裸 `armor`/`inventory` 等，非法名称会提示并按未参与筛选处理），以及 26.3 原版自定义 SNBT slot_source 的 `slot_range` / `group` / `empty` / `limit_slots` / `filtered` / `contents`。`filtered` 支持 `item_filter` 的 `items`（字符串/列表/`#tag`）、`count`（精确或 min/max）、`components` 精确匹配（网格按子集近似）、`predicates`（按组件 SNBT 部分匹配近似），空 `item_filter` 可匹配空槽位；`contents` 会从网格物品的组件（`container` / `bundle_contents` / `charged_projectiles`）展开容器内槽位并参与 `items` 谓词（空容器不匹配），物品组件需要在网格实体的物品 SNBT 中填写；其他 component 原版不接受，按未参与筛选提示；`limit_slots` 按前 N 个候选槽位近似（已跨整个候选列表生效，但槽位顺序可能与游戏内不同）；注册表引用型 slot_source 未建模。
- **内容驱动 as**：scores=!、hasitem 空气/quantity=0 等可驱动 as；**多个内容选择器负条件不一致时只改写第一组**（单条 tellraw 无法无损拆分多组）。
- **网格求值**：按原顺序逐步模拟 `as/on/at/positioned/rotated/facing/align/anchored/in`，并用 yaw/pitch 处理 `^ ^ ^` 局部坐标；`on` 关系需在实体编辑器里设置。`@r` / `sort=random` 使用运行时真随机（界面有“重新随机”）；`summon` 只做**有限模拟**：按当前坐标/维度生成临时幽灵实体、0 视角和类型/判定箱；会解析 NBT 里的 `Tags`、`CustomName` 和装备字段（按目标版本区分：Java 1.21.5+ 使用 `equipment`，含 mainhand/offhand/head/chest/legs/feet/body；Java <1.21.5 使用 `HandItems`/`ArmorItems`；1.21.5 实测另一套字段会被原版静默忽略，网格同样忽略并提示），其余 NBT 原文保留供 `nbt=` 查询；scores/变体/生成副作用仍未建模，最终只在网格结果里显示，不写回存档；多命令 tag 方案仍回退单链。`in` 会切换执行维度，世界条件（方块/群系/loaded/函数/stopwatch）按维度分别存储并使用；判定箱为近似值；`block/biome/dimension/function/stopwatch` 需要手填世界条件，未填时明确提示"未参与筛选"。
- **translate**：
  - Java 支持 fallback；基岩不支持 fallback（提醒）。
  - translate/selector/score/文本组件的 color/bold 等样式在 Java 输出保留；基岩 rawtext 用 § 转场近似（嵌套 with 里的 translate/selector/score 也已保留基础样式）。
  - `with` 支持纯文本 / `with(JSON)`；JSON → 纯文本会丢失样式（纯文本模式的必然结果）。
  - 选中 translate 后可用「构造 with 参数…」编辑嵌套参数：纯文本（颜色/格式）、translate（可无限嵌套）、selector、score、keybind、NBT、原始 JSON。设置里新增「简单 translate 嵌套」（默认开、持久化）：消息卡片会显示蓝色 `TranslateN` 令牌，N 是消息中第 N 个 translate，点令牌可直接重新打开构造器。可视化页现在是**树形大纲 + 检查器**：节点可展开/折叠、选中后在下方内联编辑，支持原位添加、复制、上移/下移、删除和添加子参数，不再弹窗叠弹窗；顶部有“翻译键 + 按顺序填空”的直白说明，根/嵌套节点都有「快速填空」（文字、玩家/实体、计分板、嵌套翻译），参数未填完整会给出路径提示；文本颜色带常用色快选，草稿可跨旋转保存。
  - 基岩 with 支持嵌套 rawtext/translate，但**嵌套组件样式不完全保留**。
  - 网格 translate 预览使用内置常见键模板，不读取客户端语言文件。
  - 顶层 keybind / nbt / object 文本组件已支持（object 需 Java 26.1+；基岩 rawtext 不支持 keybind/nbt/object，会提醒并以空文本占位）；with 内部可通过构造器或原始 JSON 写入。
- **物品栏/装备**：`items`/`slots` 的方块容器需要手填方块表；`custom_data` 等组件需要手动写 JSON/SNBT；带逗号的物品组件（如容器内容）需写在实体物品的 `{...}` 内，网格会按顶层逗号切分。
- **粒子 / 资源包字段**：网格实体的 `area_effect_cloud` 快捷 NBT 已加入 26.3 的 `custom_particle`（覆盖原版 128 种粒子类型，按 26.3 粒子数据格式 schema 校验：`block_state` 字符串/`{id}`、`dust` 颜色与 scale 0.01–4、`trail.target` 与 `vibration.destination.pos` 必须为 3 个坐标等）以及 `potion_contents` / `potion_duration_scale`；编辑 `custom_particle` 时非法 schema 会阻止保存，手动 NBT 会提示。网格实体新增 Bedrock 资源包实体字段 `particle_effects`（`name=minecraft:xxx` 或 JSON 对象），会持久化、校验命名空间并在 NBT 预览中显示；该字段仅存储/核对，不参与选择器筛选。
- **版本感知**：已按真实对应版本验证 Java 1.8.9/1.9.4/1.10.2/1.11.2/1.12.2/1.13.2/1.15.2/1.20.4/1.20.5/1.21.1/1.21.5/1.21.11/26.x 与官方 BDS 1.14.60.5–1.26.71.1（下载各版本官方包提取实体表；1.16.221 逐项选择器实测，另启动 1.26.45.1/1.26.71.1 验证）。Java <1.13 会自动保留或反向转换旧选择器参数（r/rm、rx/ry、m、l/lm、c），1.13+ 专有参数会转换或移除并提醒；Java <1.16 会把 #RRGGBB 降级为最接近的旧版颜色；Java 1.13+ 的 @a/@p/@r 与基岩的 @a/@p 不再允许 type=（基岩 @r 实测允许）；Java 实体 ID 会按版本改写（1.13 扁平化、1.16 zombified_piglin、1.21.2 船实体拆分 boat→oak_boat、1.21.5 potion→splash_potion/lingering_potion、旧 Java 名的基岩对照）；新增按目标版本的实体可用性校验：目标版本未加入或不支持某实体时对 type= 给出明确提醒（如 Java 1.8 无灾厄村民、1.12 无鱼类/掠夺者、基岩 1.19 无 camel）。旧版（<1.20.5）非玩家 hasitem 用 HandItems/ArmorItems 近似（不能区分具体槽位）；物品/方块 ID 会在选择器 NBT/hasitem、execute 前缀与网格求值中按目标版本校验并做 Java 已知重命名改写（如 1.20.4 的 grass→short_grass、1.21.11 的 chain→iron_chain、1.12.2 的 grass_block→grass）。Java 26.3 的 items 槽位源写法未生成（我们生成的槽位名在 26.3 仍合法）；混合模式是启发式，不能保证所有混写等价。
- **多命令 tag（默认关闭）**：用于把一条命令的结果用多条命令追出来。可折进**最终执行者选择器**的 `score matches`、根 `data`、纯 `entity @s` 参数会折成 `scores=`/`nbt=`/选择器参数；`items`、`blocks` 等仍逐条件 tag 到最终执行者。最终命令是 `execute <重放的位置/维度上下文> run tellraw <原收信人>`（简单链会替换为带 tag 的最终执行者），所以同一执行者必须满足全部 tag 条件；`on`/多个 `as` 都写在条件之前时也成立。`predicate/function/stopwatch` 属顺序/随机/副作用敏感条件，自动走整链 tag 保序；条件之间还有修饰、或转换生成 `as` 时也走整链。单 `as` 且无 `on/summon` 时，会把原前缀中的 `at/positioned/rotated/facing/align/anchored/in` 重放到最终 tellraw，`@p/@n/@r`、距离/`limit/sort` 收信人和消息内 selector 可在同一上下文下保留；`@p/@n/@r` 的否定条件、多个 `as`、`on`、`summon` 仍回退单链；`at/positioned as/rotated as/facing entity` 这类可能多目标分叉的修饰统一走整链。目标版本缺少某条件时仍会继续但明确标注“tag 方案不等价”。同一最终执行者被多个 base 分支命中时会合并重复 tellraw 次数（tag 优先策略，输出会标注）。`summon` 回退单链；selector 级否定/内容驱动 as 回退单命令。收信人选择器和消息 JSON 里的 selector 组件也各自建独立 tag 集（按需）：目标版本选择器表达不了的否定条件拆成 execute 条件并打 tag，再改写对应 selector；最终 tellraw 能独立就独立。网格可直接粘贴这套多行命令，按每条 tag 条件模拟后显示最终会收到 tellraw 的实体。`on` 关系已建模：实体编辑器可选择 attacker/controller/leasher/origin/owner/passengers/target/vehicle 指向场上实体；选择器用大头照 + 名字（自定义名优先，否则生物名）+ 点按头像查看该实体 NBT；`vehicle` 的骑手跟随载具、`passengers` 的乘客跟随载具，保存/拖动结束时会同步坐标；`vehicle ↔ passengers` 在网格模型里自动维护双向引用（不写游戏 NBT，单侧 NBT 字段不伪造反向值）。
- **NBT 目录**：26.3 实体 NBT 已实测；玩家 NBT 已在 **26.2（DataVersion 4903）和 26.3（DataVersion 5023）真实服务端** `data get` 实测（上游 mineflayer 尚未收录 26.2/26.3 协议，采样客户端用兼容协议数据连入，服务端数据是原生的）。实测要点：主手在 `SelectedItem`，玩家 `equipment` 只有 head/chest/offhand、**没有 mainhand**，`Inventory` 含当前选中的快捷栏，`EnderItems` 独立；26.3 新增顶层键 `post_effects`。`fishing_bobber` 不能 summon，lightning_bolt/poplar 船等没有专属标量键。
- **多命令 tag 锚定**：默认按“第一块在下方、后续向上”的命令方块链输出，每条命令前加 `positioned ~ ~-n ~` 回到第一块坐标，保证位置/维度上下文一致；在函数或非竖直链中使用时请在设置里关闭锚定。
- **Tellraw 预览**：主界面提供独立的命令预览，可粘贴或导入单行/多行 txt，按行显示 execute 条件、收信人和文本内容；网格编辑器的「导入命令」也支持单行/多行 txt。
- **兼容性**：转换结果中的近似项（sort、hasitem、旧版本物品 NBT 等）必须在目标游戏版本里自行核对。

## 📦 部署

### 构建变体
| 变体 | 用途 | 命令 |
|------|------|------|
| Debug | 开发调试 | `./gradlew assembleDebug` |
| Release | 正式发布 | `./gradlew assembleRelease` |
| Test | 测试构建 | `./gradlew assembleDebugAndroidTest` |

### 签名配置
```kotlin
android {
    signingConfigs {
        release {
            storeFile file('path/to/keystore')
            storePassword 'password'
            keyAlias 'keyAlias'
            keyPassword 'keyPassword'
        }
    }
    buildTypes {
        release {
            signingConfig signingConfigs.release
        }
    }
}
```

### 问题报告
- 🐛 使用GitHub Issues报告bug
- 📝 提供详细的重现步骤

### 项目地址
- 🌐 **GitHub仓库**: [najcjbd/tellraw-app](https://github.com/najcjbd/tellraw-app)
- 📱 **下载页面**: [GitHub Releases](https://github.com/najcjbd/tellraw-app/releases)
- 📧 **问题反馈**: [GitHub Issues](https://github.com/najcjbd/tellraw-app/issues)

## 🤖 关于本项目

本项目主要由AI（人工智能）辅助开发完成。AI在以下方面提供了重要支持：
- 核心功能实现
- 代码编写和优化
- 测试用例设计
- 文档编写

AI辅助开发大大提高了开发效率，使项目能够在短时间内完成并发布。

---

**🤖 开发团队**: By AI🤖🤖🤖