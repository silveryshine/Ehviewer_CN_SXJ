# Windows 桌面版 Bug 修复计划（二期）

**执行基线**　`f2bfebea`。该提交与一期完成时的 `23155b8d` 在 `core`、`desktop`、`app` 上没有代码差异。[一期修复计划](docs/desktop-history/WINDOWS_BUGFIX_PLAN.md) 保留历史记录。二期以 Windows 桌面版和共享核心为范围，Android 接收端仅作兼容性对照。

**当前进度**　3 / 52 项完成，其中 P0 已完成 3 / 4。第一批 W2-01、W2-03 已提交于 `34316368`，第一轮补充为 `8151f01c`。第二轮补充为 `e5ddc54b`。第三批 [W2-02](#w2-02) 已提前完成并提交于 `897bf4d4`。W2-03 短路径补充修复在当前工作区。

## 从哪里开始

**下一步做 W2-04 同画廊操作互斥**，随后按第二批顺序继续 W2-05。首轮四项 P0 的执行顺序如下。

| 步骤 | 工作 | 完成条件 |
|---|---|---|
| 1 | [W2-01 统一目录解析与归属](#batch-1) | 先补失败测试，再实现原子登记和受保护的目录访问，覆盖旧库及实际调用入口 |
| 2 | [W2-03 保护安装和恢复](#w2-03) | 复用 W2-01，根目录和子目录重定向都能被识别，恢复资料不丢失 |
| 可与 1 同时开始 | [W2-02 隔离归档弹窗](#w2-02) | 同一画廊重开和不同画廊乱序返回时，实际提交的表单与目标一致 |
| 3 | [W2-04 协调同画廊操作](#batch-2) | 在目录归属可信后，阻止写入、替换、删除相互破坏，并验证中断恢复 |

单人顺序建议为 **W2-01 → W2-03 → W2-02 → W2-04**。四项通过后从第二批 W2-05 继续。每项只在所属批次勾选一次，提前完成的项目直接复用结果。各批按共享能力组织，批次内按依赖顺序交付，小范围提交，避免一次性重写整个模块。

## 结论与优先级

合并后共 **52 项**，其中 **42 项建议修复**（33 项确认、9 项竞态），其余为 1 项待测、3 项潜伏、6 项决策。项目数量按可分别交付的工作计算。同一缺陷的多份报告只算一次，一条报告含多个独立问题时拆开。

| 核对结论 | 如何处理 |
|---|---|
| 确认 | 当前代码存在明确错误路径或行为差异。先补失败用例，再修复。用户实际受影响的频率未测。 |
| 竞态 | 能指出未受保护的交错顺序或异常路径。建议修复，先用可控阻塞点或故障注入证明结果。 |
| 待测 | 能确认对象生命周期不明确，仍需测量内存和所有权。 |
| 潜伏 | 核心接口存在风险，未找到当前桌面触发入口。单独加固，接入前完成。 |
| 决策 | 事实明确，但正确行为取决于产品规则或兼容范围。先执行验证，建议不等于已决定。 |

| 优先级 | 数量 | 排序依据 |
|---|---:|---|
| P0 | 4 | 可能越界访问、错误覆盖画廊、破坏备份与恢复，最先处理 |
| P1 | 17 | 下载、阅读、写入一致性及正常退出受到直接影响 |
| P2 | 25 | 可恢复错误、条件触发的功能缺陷及核心接口保护 |
| P3 | 6 | 兼容性、低频边界和体验问题 |

优先级衡量潜在后果，核对结论表示证据强度。优先解决有直接影响的 P0、P1。没有依赖时，W2-17 的分页补页和 W2-21 的异常页数保护可以在首轮 P0 之后提前处理。待测、潜伏、决策项分别记录验证结果，不阻塞独立的高优先级修复。

## 共享能力与交付目标

二期同时交付缺陷修复与可复用的规则。每批先列出同类操作的所有入口、后台任务与恢复流程，再把共同判断放到负责数据或资源的模块。调用方只负责提供上下文、处理结果和展示错误。沿用已有组件，按批次增量接入，避免为单个入口复制规则或一次性改造整个项目。

下表按建设优先级排列。编号沿用下文的 52 项，跨批复用不重复计数。优先级描述依赖关系，W2-02 仍按首轮 P0 顺序提前交付。

| 顺序 | 共享能力与关联问题 | 建立位置及复用要求 | 跨入口验收 |
|---:|---|---|---|
| 1 | 统一画廊目录解析与归属管理<br>W2-01、03、04、05、14 | 第一批已建立 `GalleryOwners`、`SpiderDen`、`NioStorage` 以及安装与恢复共用的路径校验。普通写入统一走 `GalleryOwners.validateChange`。根目录长短名判定集中在 `checkGalleryDirectory`，后续删除、协调和根目录切换复用同一目录身份。读扫描按目录批量核对，发布与删除重新核对。 | 导入、阅读、写入、扫描、恢复和删除对冲突或重定向作出相同拒绝。区分目录缺失、不可访问和记录损坏。 |
| 2 | 统一画廊级写入、替换、删除协调<br>W2-04、05、06、07、08、27 | 第二批从 W2-04 建立同一 gid 的操作协调，覆盖普通下载、补全、重下、归档、删除和恢复。明确与全局安装事务槽的获取顺序。提交后统一更新任务、库、扫描缓存和阅读引用。 | 阻塞旧写入后请求替换或删除，验证等待、拒绝和失败重试均保留备份，旧回调不能写回。 |
| 3 | 统一归档任务状态与错误分类<br>W2-02、15、16、19 | W2-02 先绑定请求、画廊和表单。第三批沿用 `ArchiveTaskController` 管理状态变化，明确可重试、需重新下载、取消和待清理分别保留哪些 ZIP、记录和操作。 | 同一请求乱序、暂停重启、416、事务槽忙和文件占用均按分类恢复。界面不自行决定删除文件。 |
| 4 | 统一应用生命周期和资源关闭<br>W2-09、10、11、12、13、23 | 第四批先明确阅读会话、应用任务和平台资源各自的所有者。复用停止接单、取消并等待、保存、关闭的顺序。启动先恢复安装再恢复队列。 | 离开页面、无托盘关闭、正常退出和迁移分别验证句柄释放、旧库停写及重启结果。 |
| 5 | 统一数据库事务及初始化异常处理<br>W2-36、39、41、42 | 第五批复用 `initializeResource` 和仓储事务逻辑，统一初始化失败释放、回滚异常保留和连接失效处理。导入协调活动任务，导出使用一致快照。 | 注入建表、提交、回滚和关闭失败。核对原异常及附加异常、连接状态和快照一致性。 |
| 6 | 统一异步请求与 UI 状态发布<br>W2-02、22、24、46、47、48、49 | W2-02 复用 `LatestRequest`，阅读准备由 `ReaderSession.prepare` 管理，本地库后台读写用 `launchLibraryOperation`。第六批按页面或会话判断结果归属，IO 处理数据，Swing 发布状态，取消不显示为错误。 | 覆盖同 gid 重开、切换、迟到成功和失败、重试与输入状态变化。只有当前请求能结束加载并更新界面。 |

**每批交付检查**　记录共用入口、接入的调用链及尚未迁移的路径。至少用两个调用入口验证同一规则，覆盖一条异常或并发路径。涉及大量文件时同时记录实际调用次数与查询计划。新增局部判断需说明为何仅适用于该入口。未覆盖的验收项继续保留原编号。

## 批次与依赖

固定编号沿用旧计划，查找问题时使用完整编号。下表的顺序与正文一致，同一编号只归属一批。

| 批次 | 共享能力 | 项数 | 批内顺序 | 依赖 |
|---:|---|---:|---|---|
| 1 | [画廊目录解析与归属管理（已完成）](#batch-1) | 2 | W2-01 → W2-03 | 先统一目录身份，再把校验接入正常操作和恢复。 |
| 2 | [同一画廊的写入、替换和删除](#batch-2) | 6 | W2-04 → W2-05 → W2-06 → W2-07 → W2-08 → W2-27 | 依赖第一批目录身份。W2-04 先建立互斥，再接入文件和状态更新。 |
| 3 | [归档请求、续传与安装失败处理](#batch-3) | 5 | W2-02 → W2-15 → W2-16 → W2-19 → W2-20 | W2-02 已提前完成。W2-16 接入第二批的操作权与全局事务槽。 |
| 4 | [会话、退出与数据目录迁移](#batch-4) | 7 | W2-23 → W2-11 → W2-10 → W2-09 → W2-13 → W2-12 → W2-14 | 先建立关闭和停写流程，再迁移与切换。启动恢复必须先于队列恢复。 |
| 5 | [事务、初始化与 Android 数据交换](#batch-5) | 7 | W2-41 → W2-42 → W2-36 → W2-37 → W2-38 → W2-39 → W2-40 | 先统一失败处理。导入复用第一批归属登记和第二批写入协调。 |
| 6 | [异步请求、界面状态与导航](#batch-6) | 6 | W2-47 → W2-24 → W2-22 → W2-46 → W2-48 → W2-49 | 复用 W2-02 的请求隔离和 W2-23 的会话退出规则。 |
| 7 | [爬虫补页、网络取消与登录](#batch-7) | 9 | W2-17 → W2-29 → W2-30 → W2-31 → W2-32 → W2-18 → W2-33 → W2-34 → W2-35 | W2-17 可提前独立修复。W2-29 先于多段请求改造，凭证持久化复用 W2-42。 |
| 8 | [阅读页识别、进度与交互](#batch-8) | 7 | W2-21 → W2-25 → W2-26 → W2-28 → W2-43 → W2-44 → W2-45 | W2-21 可提前。进度复用第四批退出流程，交互复用第六批状态管理。 |
| 9 | [标签数据与更新检查](#batch-9) | 3 | W2-50 → W2-51 → W2-52 | 复用第六批请求归属和第七批 HTTP 行为测试。 |

### 为什么要调整顺序

| 历史依据 | 二期应验证的组合 |
|---|---|
| `2e3120d4` 导入目录、`9a2246a8` 解析下载路径、`e9bfed55` 增加递归删除 | 名称合法并不能证明归属。先明确哪个画廊拥有目录，再决定哪些操作可以并发。 |
| `e3c6ecaf` 引入恢复事务，`24894533` 让重下共用替换流程 | 将备份、暂存、普通写入、删除放在一起验证。单槽不能替代同画廊互斥。 |
| `6aaa1455` 已有续传与解压失败清理，后续加入就绪状态和事务槽 | 网络失败、安装失败、提交后清理失败要分别处理，不能看到解压失败就丢弃完整包。 |
| `d522e510` 将目录更新移入异步流程，`206c7df3` 增加登录事务 | 页面退出后仍要完成平台状态发布。登录和主库遵循相同的回滚失败处理规则。 |
| `8d00f8d0` 已有分页提前退出，`e338afce` 恢复了完整 Token 读取 | 测试保留已有预览 Token 的旧库，不能只测空缓存。 |

### 交接说明

- **编号**　W2 表示 Windows 二期，序号固定，后续只追加。G高、G中、G低按 Gemini 对应分组中的出现顺序编号，G低最后一项包含多个问题。D1 至 D21 沿用 DeepSeek 序号，D15 按下载覆盖、未知页数、过滤器刷新拆成 a、b、c。D低及 D补充按主题标识。F04 至 F09 来自上轮补充审查。
- **一期衔接**　F04 → W2-04、F05 → W2-06、F06 → W2-03、F07 → W2-16、F08 → W2-08、F09 → W2-19。L02 延续至 W2-20。M11 保留在 W2-23 的回归测试中，当前读取已加锁，不单列为确认缺陷。F01、L06 的补充不撤销一期已通过的验收。
- **代码定位**　链接指向基线文件和行号。代码移动后以类名、方法和调用链为准。Windows 用的是 core 的 Java 实现，同名 Android 类不可替代。gid 是画廊编号，EDT 是 Swing 事件派发线程，归档事务槽指 SQLite 的 archive_install 单行记录。
- **证据边界**　跨域 Cookie 有明确的存取语义缺口，但主站 API 未必使用子域。读取 Compose 状态的线程不一致需要按具体时序测试。点击翻页要覆盖手势协程在空页期间已启动和未启动两种情况。不要把这些直接写成全站登录失败、必然崩溃或所有页面无法翻页。
- **测试隔离**　所有文件删除、恢复、联接和导入测试只操作测试自行创建的临时目录及可丢弃数据库。外侧哨兵也必须位于该测试的隔离目录内。凭证用假值，网络用可控响应，强杀只针对测试子进程。

<a id="batch-1"></a>

## 第 1 批　画廊目录解析与归属管理

**首轮回归（`34316368`）**　Windows，JDK 21，Gradle 9.6.0 离线重跑。core 90 项通过，desktop 229 项通过，两模块各 0 失败、0 跳过。新增 10 项，包含真实 Windows 目录联接和旧表迁移。未手动操作图形界面。

### 第一批第一轮补充核验

**补充回归**　`8151f01c` 新增 6 项。Windows 上离线重跑 core 90 项、desktop 235 项，共 325 项通过，两模块均为 0 失败、0 跳过。真实目录联接和 Swing 回调已经自动化验证，未手动操作图形界面。

| 问题 | 本轮实现与验证 |
|---|---|
| 在线初始化失败后持续加载 | `ReaderSession.prepare` 统一包住本地枚举、在线 setDetail、进度读取和首次发布。失败在 Swing 通知当前会话，关闭资源，重试创建新会话并保留返回路由。实测未登记的默认目录为 junction 时拒绝写入。取消后迟到的访问错误不再发布。 |
| 元数据失败中断页面线程 | `persistLocked` 对目录守卫失败和 IO 失败记警告并保留待写 Token。页面已发布时仍按图片结果计数。实测 .ehviewer 被联接占用时写入受阻，移除后可再次保存。 |
| 单条重下错误不可见 | 入队统一在暂停旧任务前核对映射。下载页重下复用 `launchDirectoryAction`，失败刷新列表并在下载页展示。阻塞下载后注入坏映射，修复前任务变成暂停，修复后继续下载并完成。 |
| 旧库损坏行阻塞升级 | 迁移分别检查两列，复用 `decodeLibraryRow` 隔离坏 JSON、空对象和编号不符的行。本地库返回正常项与异常 gid，保留原文，拒绝同步覆盖。完整旧表和仅有 dir_key 的旧表均验证重复打开。无法从损坏 JSON 还原的路径不会凭空登记。 |
| 逐文件重复查库 | 本地库检查和阅读器枚举共享 `NioStorageRef.inspectFiles`。只读扫描开始和返回前核对归属，逐项检查链接与路径，读取页内容前复核文件。显式补全不复用完整性结果。分辨率优先探测已知存在的页。 |

### 第一批第二轮补充核验

**回归结果**　Windows 上离线重跑 core 90 项、desktop 240 项，共 330 项通过，两模块均为 0 失败、0 跳过。本轮新增 5 项，已验证真实 SQLite 写入及 Swing 回调，未手动操作图形界面。

**目录归属变更**　修复前，只有本地库记录的 gid 可以通过 upsert 把 OldDir 改为 NewDir，只有下载映射的 gid 也能直接改名。两个新增用例在修复前均失败。[GalleryOwners.validateChange](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/GalleryOwners.kt#L114) 现在同时检查旧归属与拟写入的映射、库字段。[下载映射](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L264) 与[库条目](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L532) 在同一写事务内执行这套规则。

- 允许首次登记、同目录重复登记、大小写别名和补齐一致的缺失字段。拒绝隐式改名、清空最后一个归属键或把已占用下载目录的 gid 改成归档来源。被拒后旧记录保持不变，其他 gid 仍无法认领该目录。
- Android 文件优先导入遇到冲突目录也跳过并计数，其他合法记录照常导入。显式移出库的语义保留。未来如需迁移目录，应在独立迁移流程中协调文件、映射和回滚，不通过普通 upsert 解锁。
- 原有扫描测试改用独立 SQLite 连接模拟外部改写，仍验证扫描返回前的第二次归属复核。历史目录测试改为预置另一画廊的合法映射。

**后台操作与异常**　[launchLibraryOperation](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryOperations.kt) 覆盖本地归档登记、阅读进度保存、详情刷新。操作在 IO 线程执行，取消继续传播，失败保留日志，只有仍有效的页面请求才在 Swing 接收成功或失败。离开页面不会取消已提交的写入。阅读器显示独立警告，详情页保留原有数据并提示刷新失败。

[saveLibraryProgress](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L472) 统一保护直接仓储调用与阅读器进度写入。先验证原 JSON 和 gid，阅读器还校验归档与下载来源，再按时间戳更新。归档登记失败时不能用其进度改写同 gid 下载记录。W2-25 仍负责不同归档的路径散列碰撞、异步登记时序及标签保留。

**保留的异常约定**　SpiderQueen.setDetail 读取时发现目录归属或重定向异常，继续传给阅读准备或下载任务的失败处理。可选元数据写入失败仍记录警告并保留待写内容。

**范围边界**　应用在访问前和关键写入点复核路径。外部进程在校验和系统调用之间瞬时替换路径的风险仍存在。同一合法目录内下载、替换和删除的全程互斥归 W2-04。此次建表迁移也补上主库初始化失败时的连接关闭，W2-41 仍需覆盖平台其余资源和故障注入。

1. **先明确谁拥有目录。** 由仓储统一查询和原子登记 gid 与目录的对应关系，覆盖 Android 导入、引擎入队、SpiderDen 新建和旧库回退。核对 download_dirname 以及下载来源的 sourcePath、downloadDirname，保留合法中文和旧长名称。历史冲突需报告并保留文件，不能让最后写入者获胜。
2. **再统一如何访问目录。** core 定义平台存储入口，desktop 负责 Windows 名称、大小写别名、真实路径和链接检查。普通下载、补全、阅读、元数据、库扫描、分辨率探测、删除、归档和重下都从该入口取目录。区分不存在、无权限、归属冲突和重定向，拒绝结果不得继续拼接路径、产生空指针或被误判成缺页。
3. **最后保护恢复。** 创建替换事务时记录可信根目录及真实路径依据，恢复时同时核对历史依据和当前配置。只比较两个当前解析的真实路径，无法发现整个根目录已改指向。设计旧记录迁移与安全重试，保留原始目标父路径检查，不能只取末级名称重新拼接。

**建议回归**　AndroidDbImporterTest、SqliteRepositoriesTest、SpiderDenTest、SpiderQueenTest、ArchiveInstallerTest、ArchiveRecoveryTest。新增目录归属并发测试和 Windows 真实目录联接测试。

<a id="w2-01"></a>

### W2-01 · P0　导入的目录名和历史映射能把读写、递归删除带出下载根目录

**确认**　D4　｜　[AndroidDbImporter.kt#L158](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt#L158)、[SpiderDen.java#L36](core/src/main/java/com/hippo/ehviewer/spider/SpiderDen.java#L36)、[NioStorage.kt#L19](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/NioStorage.kt#L19)、[MainViewModel.kt#L2542](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2542)

**触发与影响**　导入直接保存 DIRNAME，usableName 对部分旧名称原样返回，child 直接 resolve。删除还会回退到 sourcePath，递归时跟随目录链接。旧库即使不再导入也会经过这些入口。

**建议处理**　在导入和运行时统一校验下载目录叶名，拒绝空名、点段、分隔符、盘符、设备名、非法尾缀和控制字符。拒绝根本身、别名冲突及任何重定向，不能把非法名悄悄改成另一个已有目录。对下载来源的读写、扫描和删除逐层核实归属，递归不跟随链接或重解析点。独立本地 ZIP、7z 保留单文件语义。

**补充验收**　除导入检查外，还要通过真实 SpiderDen、SpiderQueen、库扫描和删除入口验证。两个 gid 同时登记同名或仅大小写不同的目录时只能有一个成功。旧库仅有 sourcePath 或 downloadDirname 时同样受保护。无效路径返回明确失败，检查所有页面工作线程正常结束。大库扫描记录查询次数与读取行数，用索引或每轮一次的快照避免每个画廊都全表扫描，删除和发布前重新核对归属。

**已实现**　[GalleryOwners](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/GalleryOwners.kt#L25) 升级旧表并回填三个索引键，事务内核对映射及下载来源的两个库字段。导入跳过无效或冲突项并记录原因。旧库冲突保留原值，取消对非法历史名的自动清洗，合法中文和长目录沿用。只有 downloadDirname 的条目在同步后仍保留归属。

[目录检查](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/GalleryDirectory.kt#L10) 和 [本地库入口](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryLocalFiles.kt#L14) 覆盖下载、元数据、阅读、扫描、分辨率探测和删除。删除前先检查整棵目录树，发现联接则保留文件。读取失败给出错误，扫描失败移出缺页集合，独立归档保留单文件操作。

**查询验证**　1,000 个 gid 各写一条映射和一条库记录，执行 1,000 次归属冲突查询，每次查三个索引，匹配自身的三个键，排除自身后共返回 0 行。SQLite 查询计划为 3 个 SEARCH、0 个 SCAN。该计数仅覆盖冲突查询，解析单个 gid 另有两次主键查询，普通文件访问仍核对归属。补充测试 `scanRechecksOwnerTwiceRegardlessOfPageCount` 通过真实扫描入口分别读取 1 页和 256 页，冷扫描及命中缓存均调用 2 次归属复核，即扫描内 6 次 SQL 查询。该数字不含首次取得目录、额外分辨率探测或后续写入。阅读器枚举相同样本也是 2 次复核，实际读取返回的页面时再次独立核对。扫描中途改变归属会丢弃结果。

- [x] **验收 W2-01**　用隔离临时目录覆盖旧库与新导入、合法中文旧名、顶层及嵌套链接，根目录和外侧哨兵文件均不变，拒绝原因可见。

<a id="w2-03"></a>

### W2-03 · P0　归档安装目标的 Windows 目录联接检查弱于安全重下

**确认**　F06、D13　｜　[MainViewModel.kt#L1456](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1456)、[ArchiveInstaller.kt#L55](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L55)、[ArchiveRecovery.kt#L100](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveRecovery.kt#L100)

**触发与影响**　archiveTarget 仅核对规范化父路径和符号链接，verifyArchiveDirectory 接着写探针。重下已有真实路径检查。恢复时只检查工作目录名和局部属性，目录在重启前可能被换掉。

**建议处理**　复用 W2-01 的目录校验，在探针、安装和恢复的写入前核对真实目标，保护 old、new 和工作目录。恢复须考虑旧事务记录与配置根变动，无法证明归属时保留事务并提示处理。

**补充验收**　分别改变配置根路径、保持配置路径不变但改变根目录真实指向、重定向画廊或工作子目录。在 BACKING_UP 和 REPLACING 阶段预置真实备份，中断后验证拒绝恢复、保留事务和外侧哨兵，恢复原指向后可重复恢复。重下传入根外同名目标时直接拒绝。旧版事务单列兼容测试。

**已实现**　[归档与重下安装](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L93) 保留原目标父路径检查。在建工作目录、暂存、移动和提交前分阶段复核路径。新事务持久化工作路径、真实根路径和 gid。[启动恢复](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveRecovery.kt#L119) 核对当前配置、事务根路径、目录归属及工作目录、old、new。旧记录缺少历史依据，仅在明确提供配置根、原目标直接位于该根下且根路径未重定向时恢复。失败保留事务与备份，恢复原指向后再次启动即可重试。

- [x] **验收 W2-03**　在隔离目录创建 Windows junction，分别在启动前及替换中断后改变指向，外侧受管同名图片不变，恢复原路径后可重试。

<a id="w2-03-short"></a>

#### W2-03 补充 · P2　Windows 8.3 根目录别名阻止归档恢复

**复现**　事务工作目录保留创建时的短路径，真实根目录通常保存为长路径。旧逻辑比较父目录文本时会拒绝同一目录的另一种拼写。默认短路径临时目录下重跑 ArchiveRecoveryTest 和 ArchiveInstallerTest，修复前 34 项中有 21 项失败。

**共享规则**　[GalleryDirectory.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/GalleryDirectory.kt) 保留同名快速判断。只有 Windows 上卷根与层级相同的路径才尝试用 `toRealPath(NOFOLLOW_LINKS)` 展开根目录别名。画廊叶名、工作目录、old、new 仍逐级检查。普通访问、重下、归档安装和恢复共用这套规则。

**恢复约束**　[ArchiveRecovery.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveRecovery.kt) 对新事务仍比对保存的历史真实根。旧事务必须提供当前配置根，展开短名后再与跟随链接解析的真实路径核对。事务表中的 work 保持原值，阶段更新和清理仍使用该键。无法确认归属时保留事务和备份供重试。

- [x] **补充验收**　短路径记录与长路径配置、长路径记录与短路径配置、缺少真实根的旧事务以及未显式传入配置根的新事务均可恢复。重复恢复无副作用。即使 junction 指向同一目录，也不能替代配置根。根目录改指向及工作子目录联接仍被拒绝。

**实测结果**　沿用 W2-02 的独立编译器和 JUnit 4.13.2。Windows 默认 8.3 临时目录下 core 90 项、desktop 245 项全部通过。另用完整长路径复跑 ArchiveRecoveryTest、ArchiveInstallerTest、RedownloadTest 和 GalleryDirectoryTest，73 项全部通过。两轮均无跳过或假设未满足的测试。

<a id="batch-2"></a>

## 第 2 批　同一画廊的写入、替换和删除

1. **明确排他范围。** 用 gid 和已验证的目录归属协调入队、恢复、普通发布、归档、重下、删除及回滚。取得操作权后阻止新写入，取消并在引擎锁外等待旧写入退出。超时则放弃破坏性操作。明确引擎锁、仓储事务与恢复槽的顺序，避免互相等待。
2. **定义提交与失败的结果。** 只删下载记录、移出库、连文件删除分别测试。替换提交后同步引擎任务和数据库，失效扫描及阅读会话中的旧路径。回滚不能发布新状态。只在文件、任务和恢复记录状态确定后释放操作权。
3. **区分两个并发范围。** 同 gid 不得同时写入或删除。不同 gid 的普通下载允许并行，两个替换事务仍受全局单槽限制，槽忙交给 W2-16 处理。

**建议回归**　DownloadEngineTest、RedownloadTest、ArchiveInstallerTest、ArchiveRecoveryTest、LibraryUpdatesTest、ReaderSessionTest。新增两个受控写入者与真实 SQLite 的集成测试。

<a id="w2-04"></a>

### W2-04 · P0　安装、普通补全和删除可同时修改画廊，删除可能破坏回滚备份

**竞态**　F04、D3、D5　｜　[MainViewModel.kt#L1404](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1404)、[MainViewModel.kt#L2494](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2494)、[DownloadEngine.java#L301](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L301)、[ArchiveInstaller.kt#L104](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L104)

**触发与影响**　archive_install 单槽只约束替换事务。普通页发布不占槽，删除先递归处理文件，之后才 removeFromLibrary。暂停并等待只能说明检查当时已静止。

**建议处理**　先按 gid 及规范化目标取得排他权，阻止新入队、恢复和删除，在引擎锁外等待旧写入退出。覆盖安装、回滚、删除及重启后的未决恢复，明确锁顺序，不在 SQLite 事务内等网络。

**补充验收**　验证只检查一次空闲后又有请求入队的时序，覆盖同一目录的历史别名、普通页发布中删除、替换中退出和未恢复前启动。检查线程退出、磁盘内容及数据库记录三者一致。

- [ ] **验收 W2-04**　阻塞旧页发布，在备份及替换阶段并发补全、入队、删除，确认拒绝或等待，备份可恢复、无混档，其他画廊普通下载仍可运行。

<a id="w2-05"></a>

### W2-05 · P1　删除文件中途失败后，库和下载记录仍可能显示已完成

**确认**　D5　｜　[MainViewModel.kt#L2494](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2494)、[MainViewModel.kt#L2557](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2557)、[DownloadEngine.java#L336](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L336)

**触发与影响**　递归删除不可回滚，已移除若干页后遇到占用会返回失败并跳过数据库处理。现有失败提示不能证明剩余文件完整。

**建议处理**　接入 W2-04，删除前确认目录归属和操作范围。优先采用同卷暂存并记录恢复状态，至少在部分失败时重扫并标记缺页，报告失败对象和重试入口。

- [ ] **验收 W2-05**　锁住中间页、模拟数据库失败和中断，不能显示虚假完整，重试后状态一致。仅移出库不删文件。

<a id="w2-06"></a>

### W2-06 · P1　归档完成后，旧下载任务可通过修改标签写回旧档位与进度

**确认**　F05、D3　｜　[MainViewModel.kt#L1618](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1618)、[DownloadEngine.java#L176](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L176)、[DownloadEngine.java#L554](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L554)

**触发与影响**　归档直接 upsert 下载行，mTasks 仍可能持有同 gid 的原任务。setLabel 改标签后持久化整个旧对象，旧任务身份校验仍通过。

**建议处理**　在 W2-04 保护下协调提交和引擎内存失效，失败回滚保留原快照。

- [ ] **验收 W2-06**　先普通下载再原图归档，改标签、重启、重新排队，页数、档位、完成状态取自新记录，迟到回调失效。

<a id="w2-07"></a>

### W2-07 · P1　下载完成后立即删记录，尚未同步到本地库的文件失去索引

**确认**　D14　｜　[MainViewModel.kt#L2142](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2142)、[MainViewModel.kt#L2733](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2733)、[MainViewModel.kt#L3000](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L3000)、[SqliteRepositories.kt#L389](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L389)、[DownloadsPane.kt#L88](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/DownloadsPane.kt#L88)

**触发与影响**　完成后仅在库相关路由触发同步。近期完成项可从下载页单删或批量清理，数据库下载行被移除后无法再通过该行建库。

**建议处理**　在完成提交时保证建库，或在删除完成记录前原子补建。保留标签、进度、档位和目录，不复活明确移出库的项目。

- [ ] **验收 W2-07**　从未进入本地库，下载完成立即单删和批删，重启仍可阅读，移出库语义保持。

<a id="w2-08"></a>

### W2-08 · P2　归档替换后仍显示旧分辨率和大小，旧扫描还能回填

**确认**　F08、D补充　｜　[MainViewModel.kt#L1588](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1588)、[MainViewModel.kt#L2724](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2724)、[MainViewModel.kt#L2758](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2758)、[ArchiveInstaller.kt#L76](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L76)

**触发与影响**　归档复用旧库行未重置宽高与大小。缓存失效主要依赖普通下载活跃集合变化，旧扫描可能晚于替换或目录切换完成。

**建议处理**　统一提交后清空派生字段、扫描缓存及 UI，按根目录和内容版本拒绝迟到结果。

- [ ] **验收 W2-08**　不同尺寸及扩展名替换，阻塞旧扫描后切换目录，新数据不回退，失败回滚仍显示原图信息。

<a id="w2-27"></a>

### W2-27 · P2　替换改变扩展名后，已打开阅读页仍读取旧路径

**竞态**　D20　｜　[MainViewModel.kt#L2026](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2026)、[MainViewModel.kt#L2047](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2047)、[ReaderSession.kt#L56](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderSession.kt#L56)

**触发与影响**　ReaderPage 保存固定文件引用。重下把 jpg 换为 png，缓存淘汰后重试仍访问旧文件。

**建议处理**　接入 W2-08 内容版本，提交后重新解析本地图片、失效旧位图并保留阅读位置。

- [ ] **验收 W2-27**　同扩展名替换、不同扩展名、回滚、页数变化和预加载迟到，重试无需重新打开。

<a id="batch-3"></a>

## 第 3 批　归档请求、续传与安装失败处理

1. **W2-02 已提前完成。** 复用 LatestRequest 管理表单请求，将详情、请求代次和提交参数绑定。失败提示和进度也校验任务归属。弹窗关闭仅终止对应的表单请求，已提交的下载由任务控制器管理。
2. **按阶段决定是否保留 ZIP。** 将下载中、文件已完整、等待安装、安装中、已提交待清理区分开。针对 416、空间不足、占用、槽忙、坏包、取消和进程中断，逐项记录是否可续传、可重装、需恢复或允许清理。已提交的画廊不能再次安装。
3. **隔离产品决策。** W2-19 的不明文件先保留，W2-20 先对照样本验证页序。未决定前不扩大清理范围，也不重排旧库。

**建议回归**　LatestRequestTest、ReaderHttpCallsTest、ArchiveTaskControllerTest、ArchiveInstallerTest、ArchiveZipCleanupTest。新增归档弹窗乱序、HTTP 续传和安装重试测试。

<a id="w2-02"></a>

### W2-02 · P0　关闭归档弹窗后旧响应可重开弹窗，或把 A 的表单交给 B 下载

**确认**　G中3、D2　｜　[MainViewModel.kt#L1316](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1316)、[MainViewModel.kt#L410](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L410)、[EhEngine.java#L986](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L986)

**触发与影响**　请求返回只更新 archiveUi，启动下载却分别取 archiveDetail 和 archiveUi.data。先关 A 再开 B，最后返回的 A 可以覆盖 B，最终能否安装错图还取决于响应及页数。

**建议处理**　用同一不可变对象绑定请求代次、gid、token、表单和详情。关闭、换画廊或重开同一画廊均使旧请求失效，取消底层调用，提交前再次核对。

**补充验收**　用可控阻塞点让旧请求在取消后仍返回，覆盖迟到失败、同 gid 不同 token 重开、其他任务进度及实际提交参数。不要靠固定 sleep 推测回调顺序。

**已实现**　[ArchiveDialogController](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ArchiveDialogController.kt) 复用 LatestRequest 和 ScopedHttpCalls。每次打开都生成独立的 ArchiveRequest，复制 gid、token、归档地址、页数及标题等字段。表单响应也复制为只读快照。关闭、切换详情或重开时取消旧 GET，迟到结果无法发布。按钮提交时校验当前状态对象，旧关闭事件按请求身份过滤。已提交的下载由 ArchiveTaskController 管理，关闭弹窗不会取消下载。

**任务归属**　[弹窗](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ArchiveDownloadDialog.kt) 按 gid、token 和归档地址筛选任务。其他任务只影响全局能否新建下载，进度、错误和控制按钮留在对应画廊或下载页。全局存储异常仍单独提示。

**回归**　[ArchiveDialogControllerTest](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/ui/ArchiveDialogControllerTest.kt) 新增 3 项，用阻塞点覆盖同页数跨画廊、同 gid 换 token、完全相同请求重开、迟到成功和失败、过期按钮和关闭、原档及重采样提交参数。用 OkHttp 拦截器验证关闭时 Call 被取消。断言到任务提交边界，未向真实站点 POST，未手动操作 UI。

**环境**　当前账号无法访问原 Gradle 缓存，Wrapper 下载未完成。使用 JBR 25 的 javac、Kotlin 2.2.10 编译器、项目现有桌面依赖和 JUnit 4.13.2 直接编译运行。Windows 默认临时目录含 8.3 短路径，21 项既有归档恢复测试因路径校验失败。指定工作区完整临时路径后，core 90 项、desktop 243 项全部通过。此处为当时的回归记录，后续处理见 [W2-03 短路径补充](#w2-03-short)。

- [x] **验收 W2-02**　让 B 先成功，再交付 A 的成功和失败，覆盖页数相同、关闭后返回及同 gid 重开，断言实际提交的 URL、gid 和目标一致，过期请求不触发 POST。

<a id="w2-15"></a>

### W2-15 · P1　归档已完整下载，恢复收到 416 仍删除整个 ZIP

**确认**　D11　｜　[MainViewModel.kt#L1411](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1411)、[MainViewModel.kt#L1489](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1489)、[MainViewModel.kt#L1537](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1537)

**触发与影响**　最后一块落盘与 archiveReady 持久化有空隙。按文件长度续传时，416 无条件删除。206 分支也未核实 Content-Range 起点，可能拼错内容。

**建议处理**　完整字节数和就绪状态一起保存。先核对任务归属、长度、ZIP 结构和条目完整性，416 不能单独证明完整或损坏。验证 206 范围与对象一致性，200 全量响应安全替换。

- [ ] **验收 W2-15**　末块后中断、完整或残缺文件收到 416、错误范围及忽略 Range，完整文件不重复下载，坏包不能安装。

<a id="w2-16"></a>

### W2-16 · P1　事务槽忙、磁盘不足或文件占用造成安装失败时丢弃完整归档

**确认**　F07、D12　｜　[ArchiveTaskController.kt#L215](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskController.kt#L215)、[ArchiveInstaller.kt#L104](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L104)、[MainViewModel.kt#L1433](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1433)

**触发与影响**　网络期间其他 gid 的重下可能占用全局槽。进入 EXTRACTING 后失败统一 discard，任务记录和 ZIP 一起丢失。单画廊互斥不能解决不同 gid 争槽。 成功提交后的清理错误已有独立路径，不能重新安装。

**建议处理**　区分临时安装失败、内容无效、已提交待清理和主动取消。保留可重试任务与 archiveReady，等待或提示槽忙，恢复事务优先。

- [ ] **验收 W2-16**　阻塞另一 gid 安装、锁页、注入空间不足，重启后直接安装且不再请求表单。坏包不无限重试，用户取消仍清理。

<a id="w2-19"></a>

### W2-19 · P3　旧 ZIP 清理遇到历史隔离记录会长期停滞

**决策**　F09、D低 F01　｜　[ArchiveTaskStore.kt#L114](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskStore.kt#L114)、[ArchiveZipCleanup.kt#L62](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveZipCleanup.kt#L62)

**触发与影响**　任意 invalid 文件都会暂缓所有候选。pending 缺少新任务证据、文件系统不支持标记或 ready 暂缓时也可能滞留。保留不明文件是一期安全约束。

**建议处理**　增加可见的暂缓原因、用户确认和事务完成后重试。仅在能证明归属时缩小阻塞范围，不按时间或扩展名批删。

- [ ] **验收 W2-19**　历史隔离与后续独立任务并存、B 消失、文件同名替换、无标记和重复重试。

<a id="w2-20"></a>

### W2-20 · P3　同一 ZIP 在本地阅读与安装后页序可能不同

**决策**　一期 L02、D低 L02　｜　[ArchiveHandle.kt#L30](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ArchiveHandle.kt#L30)、[ArchiveInstaller.kt#L163](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt#L163)

**触发与影响**　安装按条目顺序，阅读按忽略大小写的名称排序。仅改字典序可能把 10 排到 2 前。

**建议处理**　先用有授权的真实样本对照在线页序，补乱序、无补零、目录和非数字名用例。决定是否按来源采用不同规则，再统一可共享部分，不自动重排旧库。

- [ ] **验收 W2-20**　记录样本的在线、直接打开和安装后三种顺序，并明确有意保留的差别。

<a id="batch-4"></a>

## 第 4 批　会话、退出与数据目录迁移

明确阅读会话、窗口、应用平台各自拥有的资源。分别处理切换路由、隐藏到托盘、真正退出和迁移，避免隐藏窗口误停下载。W2-11 提供可复用的停止接收写入、完成检查点、等待工作线程和关闭资源流程。W2-09 在生成快照前接入该流程，区分同目录配置、复制到空目录和选择已有库。W2-13 由长生命周期对象负责切换完成通知。W2-12 和 W2-14 先记录产品决定。

**建议回归**　ReaderSessionTest、DesktopDataDirectoryMigrationTest、DownloadDirectorySwitchTest、ResourceInitializationTest、DownloadEngineTest。实测托盘注册失败、文件占用和进程重启。

<a id="w2-23"></a>

### W2-23 · P1　通过常驻侧栏离开阅读器，旧请求、位图和归档句柄未及时释放

**确认**　D18、一期 M11　｜　[App.kt#L87](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/App.kt#L87)、[MainViewModel.kt#L306](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L306)、[MainViewModel.kt#L441](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L441)、[ReaderSession.kt#L52](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderSession.kt#L52)

**触发与影响**　显式 closeReader 调用 resetReader，其他路由跳转没有统一离开处理。ReaderSession 归属视图模型，归档在作业结束后才关闭。

**建议处理**　统一真正离开阅读路由的收尾，按会话身份处理，防止旧组件销毁误关新会话。

- [ ] **验收 W2-23**　侧栏逐项退出、快速切换、窗口隐藏及显式返回，旧网络取消、位图释放、读完后 ZIP 可移动。保留当前归档读锁，增加共享等待者取消后再次读取测试，暂无证据表明 LAZY 在活跃会话必然残留。

<a id="w2-11"></a>

### W2-11 · P1　退出未统一等待工作线程，仓储可能在使用中被关闭

**竞态**　D补充、D1　｜　[Main.kt#L147](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/Main.kt#L147)、[App.kt#L141](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/App.kt#L141)、[DesktopPlatform.kt#L106](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt#L106)、[DesktopDownloads.kt#L38](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDownloads.kt#L38)、[DownloadEngine.java#L616](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L616)

**触发与影响**　托盘退出只关闭下载管理器，App 释放时取消视图模型。平台 close 直接关库，下载引擎 close 发起停止后未等待终止。

**建议处理**　为正常退出和迁移建立幂等关闭路径。先停止新任务，保存进度和检查点，取消并等待在途工作，最后关闭数据库、网络及调度器。后台等待并处理超时，避免阻塞 Swing。

- [ ] **验收 W2-11**　阻塞文件发布再退出，检查无关库后写入、可恢复队列、可移动数据库，隐藏窗口不终止下载。

<a id="w2-10"></a>

### W2-10 · P1　无可用托盘时关闭窗口会隐藏唯一可操作入口

**确认**　G中6　｜　[Main.kt#L70](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/Main.kt#L70)、[Main.kt#L144](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/Main.kt#L144)

**触发与影响**　系统不支持托盘或 add 失败均没有图标，窗口和自绘标题栏仍无条件隐藏。

**建议处理**　以实际注册成功为准，无法恢复时两处关闭入口走可取消的退出流程，说明在途任务。

- [ ] **验收 W2-10**　模拟不支持、注册失败和成功，分别验证关闭、恢复及退出。

<a id="w2-09"></a>

### W2-09 · P1　迁移快照生成后仍写旧库，重启后看不到新增记录

**确认**　D1　｜　[DesktopDataDirectoryMigration.kt#L31](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDataDirectoryMigration.kt#L31)、[DesktopDataDirectoryMigration.kt#L56](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDataDirectoryMigration.kt#L56)、[SettingsPane.kt#L473](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt#L473)、[DesktopPlatform.kt#L38](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt#L38)

**触发与影响**　切换只更新指针，当前平台不热切换。旧数据通常仍在原目录。复制期间、发布指针后和指针写失败后重试均有分流窗口。用户主动选择已有库是另一种操作。

**建议处理**　建议先停止接收写操作、等待在途写入和下载静止，再复制一致快照。指针成功即受控重启或退出，不能返回可写旧实例。失败后若允许继续写，重试需识别本次暂存与过期副本，禁止覆盖用户已有库。

- [ ] **验收 W2-09**　分别在复制中、发布后、指针失败后插入历史、标签、Cookie、设置和下载，写入要么明确被拒，要么重启可见。保留同目录 H06 语义。

<a id="w2-13"></a>

### W2-13 · P2　切换下载根目录后立刻离开设置页，缓存刷新可能被取消

**竞态**　G中5、D补充　｜　[SettingsPane.kt#L194](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt#L194)、[DesktopPlatform.kt#L84](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt#L84)、[MainViewModel.kt#L2119](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2119)

**触发与影响**　操作由组合局部作用域发起，底层已持久化并切换后，返回 UI 的协程可能被取消。

**建议处理**　由平台或视图模型持有切换结果，成功后统一失效会话与扫描，阻止 W2-08 的陈旧写回。

- [ ] **验收 W2-13**　在底层提交后离开设置、再返回，列表和阅读均指向新根，失败仍用旧根。

<a id="w2-12"></a>

### W2-12 · P2　上次等待或下载中的任务在首页不会主动恢复

**决策**　D6　｜　[Main.kt#L118](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/Main.kt#L118)、[MainViewModel.kt#L463](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L463)、[MainViewModel.kt#L3114](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L3114)、[DesktopDownloads.kt#L17](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDownloads.kt#L17)、[DownloadEngine.java#L209](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L209)

**触发与影响**　resumePending 随首次 get 执行。默认首页不创建引擎，某些路由或其他操作会间接触发。

**建议处理**　若产品要求自动续传，完成事务恢复后后台初始化一次并接入监听，失败可重试。

- [ ] **验收 W2-12**　预置 WAIT、DOWNLOAD、PAUSED，冷启停留首页，只前两者恢复且不重复，恢复失败不启动。若保留按需加载则明确文案。

<a id="w2-14"></a>

### W2-14 · P3　改变下载根目录后，旧目录文件存在但当前库按新根查找

**决策**　D8　｜　[DesktopPlatform.kt#L84](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt#L84)、[SettingsPane.kt#L201](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt#L201)、[SpiderDen.java#L36](core/src/main/java/com/hippo/ehviewer/spider/SpiderDen.java#L36)

**触发与影响**　界面已说明文件未移动。库中主要保存相对目录名，无法自动跨根阅读，不能直接判定为数据丢失。

**建议处理**　先强化切换前提示、缺页原因和切回入口。多根只读访问或迁移文件需另定同名冲突、删除归属和迁移规则。

- [ ] **验收 W2-14**　A、B 同名画廊及空目录，切换不暗中移动或误删 A，切回可读。

<a id="batch-5"></a>

## 第 5 批　事务、初始化与 Android 数据交换

复用一期 initializeResource 与单连接事务的异常处理规则，明确回滚失败后的连接处置，避免嵌套提交。导入前暂停受影响的写入，按来源实际提供的字段合并，提交后统一刷新引擎、库和过滤器。导出从同一时点读取源数据。W2-40 单独核实 Android 接收端，不能以桌面导出成功替代跨端验收。

**建议回归**　ResourceInitializationTest、SqliteCookieStoreTest、SqliteRepositoriesTest、AndroidDbImporterTest、AndroidDbExporterTest、LibraryLocalFilesTest。跨端测试只用可丢弃数据库。

<a id="w2-41"></a>

### W2-41 · P2　主数据库建表失败或平台构造中断时已创建资源未关闭

**确认**　G低1、D补充、一期 L06　｜　[SqliteRepositories.kt#L43](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L43)、[DesktopPlatform.kt#L31](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt#L31)、[DesktopDownloads.kt#L17](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDownloads.kt#L17)

**触发与影响**　一期只覆盖 Cookie 初始化和下载引擎。主库连接后连续建表，平台构造中后续组件失败也可能遗留前序资源。

**建议处理**　复用初始化失败关闭策略，按逆序释放已获得资源，保留原异常。

- [ ] **验收 W2-41**　注入第 N 次建表失败、平台后段初始化失败、关闭再次抛错，Windows 文件可移动，重试无重复实例。

<a id="w2-42"></a>

### W2-42 · P2　登录事务回滚失败后仍恢复自动提交，可能提交部分凭证或掩盖原异常

**竞态**　G低2、D补充　｜　[SqliteCookieStore.kt#L122](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteCookieStore.kt#L122)、[SqliteRepositories.kt#L114](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L114)

**触发与影响**　rollback 失败会被附加到原异常，finally 仍无条件设置 autoCommit。实际后果依赖驱动及连接状态。

**建议处理**　回滚失败时将连接视为不可继续使用，避免隐式提交并保留异常链，显式重建或提示重试。

- [ ] **验收 W2-42**　模拟写入、回滚、状态恢复及关闭分别失败，重新打开后不把部分登录当成已验证。

<a id="w2-36"></a>

### W2-36 · P1　文件优先导入会覆盖桌面下载字段，活动任务又能写回旧值

**确认**　D15a　｜　[AndroidDbImporter.kt#L110](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt#L110)、[SqliteRepositories.kt#L389](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L389)、[DownloadEngine.java#L554](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java#L554)、[SettingsPane.kt#L567](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt#L567)

**触发与影响**　Android 行没有桌面进度、请求档位、实际档位、完成时间及重下标记。新对象整行 upsert，旧 worker 不知道替换，后续同步还可能把库档位改为未知。

**建议处理**　导入前协调引擎、恢复事务和目录映射。按字段合并，仅替换源端真正提供的值，冲突时重新核实目录与状态。提交后失效旧任务，失败回滚。

- [ ] **验收 W2-36**　两种策略、活动及暂停任务、导入后跨重启和迟到回调，旧进度与实际文件保持一致。

<a id="w2-37"></a>

### W2-37 · P2　仅有 Android 完成状态时，桌面会把未知总页数视为需要补全

**确认**　D15b　｜　[AndroidDbImporter.kt#L110](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt#L110)、[SqliteRepositories.kt#L389](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L389)、[MainViewModel.kt#L2296](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2296)、[LibraryLocalFiles.kt#L31](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryLocalFiles.kt#L31)

**触发与影响**　没有可信总数时 knownPages 为零，当前测试明确期待进入待检查集合。已有桌面页数不一定受影响。

**建议处理**　将未知与已证实缺页区分。优先核对有效元数据和实际文件，禁止仅按最大文件名认定下载完整。

- [ ] **验收 W2-37**　完整、缺中间页、缺尾页、无元数据四种导入，界面解释准确且不自动覆盖。

<a id="w2-38"></a>

### W2-38 · P2　导入过滤器、黑名单和下载后缺少运行时刷新

**确认**　D15c　｜　[SettingsPane.kt#L567](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt#L567)、[EhFilter.java#L44](core/src/main/java/com/hippo/ehviewer/client/EhFilter.java#L44)、[EhEngine.java#L111](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L111)

**触发与影响**　导入完成只显示统计，未执行设置页手动编辑时的过滤器 reload，也没有统一通知相关列表。

**建议处理**　事务提交后发布一次变更通知，刷新过滤器、设置列表、下载和库索引。

- [ ] **验收 W2-38**　导入后不重启即对下一次请求生效，设置页离开也能刷新，失败不发布半套数据。

<a id="w2-39"></a>

### W2-39 · P2　Android 导出读取多张表时可能混合不同时间点的记录

**竞态**　D低 导出　｜　[AndroidDbExporter.kt#L49](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbExporter.kt#L49)、[AndroidDbExporter.kt#L149](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbExporter.kt#L149)、[SqliteRepositories.kt#L78](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L78)

**触发与影响**　输出库写入事务和原子替换只保障目标发布。来源仓储多次独立读取，下载、目录、书签等可能不属于同一快照。

**建议处理**　使用来源一致快照或在线备份后离线转换，避免在长时间导出中持有 UI 锁。

- [ ] **验收 W2-39**　跨表读取间修改目录、标签和下载，重开导出库只能看到完整前态或后态，失败不覆盖已有目标。

<a id="w2-40"></a>

### W2-40 · P2　桌面导出的书签可能被 Android 忽略，重复导入标签或黑名单有冲突风险

**决策**　D低 Android 兼容　｜　[EhDB.java#L1042](app/src/main/java/com/hippo/ehviewer/EhDB.java#L1042)、[EhDB.java#L1054](app/src/main/java/com/hippo/ehviewer/EhDB.java#L1054)、[GalleryTags.java](app/src/main/java/com/hippo/ehviewer/dao/GalleryTags.java)、[BlackList.java](app/src/main/java/com/hippo/ehviewer/dao/BlackList.java)、[AndroidDbExporter.kt#L60](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbExporter.kt#L60)

**触发与影响**　Android 书签导入仍为 TODO。contains 未按业务键去重，黑名单插入会清空自增 ID，存在重复行风险；画廊标签直接 insert，可能发生 gid 冲突。失败后是否已部分写入需往返验证。

**建议处理**　桌面先准确说明接收端限制，测试重复导入与中途失败，记录支持矩阵。若决定修改 Android，另开跨端任务处理书签、按键合并与事务；本计划不直接改变 Android 格式。

- [ ] **验收 W2-40**　至少完成一次空库与一次已有冲突库的导入，按表对照前后数量和关键字段。

<a id="batch-6"></a>

## 第 6 批　异步请求、界面状态与导航

在 Swing 捕获操作对象及查询，IO 执行阻塞操作，回到 Swing 核对代次或会话再发布。查询以最新请求为准，批量写操作保留点击时的目标，不能简单取消已经提交的写入。成功、失败、取消和 finally 都要验证归属。过期结果持有的文件句柄必须释放。

**建议回归**　LatestRequestTest、WatchedControllerTest、LibraryUpdatesTest、ReaderSessionTest。新增阻塞式假请求、Pointer 事件、路由及进度测试。

<a id="w2-47"></a>

### W2-47 · P2　IO 回调更新界面和批量读取选中项缺少统一时序

**竞态**　G高4、G低9、D补充　｜　[MainViewModel.kt#L299](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L299)、[MainViewModel.kt#L2676](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2676)、[MainViewModel.kt#L2851](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2851)、[MainViewModel.kt#L3014](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L3014)

**触发与影响**　scope 默认 IO。反向重下和加入队列直接回写界面，批量暂停、恢复、删除在 IO 读取可变状态。存在迟到覆盖与点击后选择变化风险，不能仅凭线程断言 Compose 必然崩溃。

**建议处理**　Swing 捕获点击时不可变目标集，IO 执行，Swing 按代次合并最新状态。

- [ ] **验收 W2-47**　改变筛选、快速重试、离开再返回，批量操作不作用于新选择，迟到消息不回滚列表。

<a id="w2-24"></a>

### W2-24 · P1　目录枚举失败后阅读器可能一直显示加载中

**确认**　D19　｜　[NioStorage.kt#L29](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/NioStorage.kt#L29)、[MainViewModel.kt#L1747](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1747)

**触发与影响**　目录存在检查与 list 之间仍可能失败，初始化协程缺少终态处理。直接把权限异常当空目录会误触发在线回源。

**建议处理**　区分确实无本地页、访问失败和会话取消，当前会话显示可重试错误，旧结果不得覆盖新画廊。

**提前接入**　第一批补充已处理初始化失败、会话关闭及迟到错误。第六批仍需验证实际枚举权限失败、权限恢复后通过界面重试及路由返回。

- [ ] **验收 W2-24**　枚举中断、权限错误、恢复后重试及切换期间异常。

<a id="w2-22"></a>

### W2-22 · P1　单页及双页点击可能一直引用加载前的空页列表

**竞态**　G高1、D17　｜　[ReaderPane.kt#L298](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L298)、[ReaderPane.kt#L558](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L558)、[App.kt#L120](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/App.kt#L120)、[MainViewModel.kt#L1717](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1717)

**触发与影响**　会话不变时页面异步填充，单页手势键固定，双页首索引和方向也可能不变。是否触发取决于指针协程启动和重组时机，不能断言每次永久失效。

**建议处理**　用最新状态或合适的手势键，避免无关重组中断缩放。

- [ ] **验收 W2-22**　先挂载空状态并发指针事件，延迟填页后左右点击，覆盖无首触、双页索引 0、恢复非零页、切换会话和缩放。

<a id="w2-46"></a>

### W2-46 · P2　顶栏刷新和列表错误重试会丢失所在路由或搜索条件

**确认**　G低8　｜　[App.kt#L101](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/App.kt#L101)、[App.kt#L346](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/App.kt#L346)、[MainViewModel.kt#L525](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L525)

**触发与影响**　按钮直接调用 loadHome，非首页或筛选后失败可能返回首页。部分页面没有适用的统一刷新操作。

**建议处理**　基于当前路由和原请求参数分派，无法刷新处隐藏或禁用。

- [ ] **验收 W2-46**　搜索、热门、收藏、订阅、详情、库和设置，保留查询、过滤条件及返回栈，失败重试不混页。

<a id="w2-48"></a>

### W2-48 · P2　补全标签可重复启动并竞争进度

**确认**　G低9　｜　[MainViewModel.kt#L2365](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2365)、[LibraryPane.kt#L113](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryPane.kt#L113)

**触发与影响**　按钮没有活动任务检查，多次发起会重复读取同一批缺失标签，后返回的进度可覆盖正在执行的进度。

**建议处理**　按视图模型合并重复任务，明确取消、失败与终态清理，刷新时不能恢复已移除条目。

- [ ] **验收 W2-48**　快速连点、离开返回、部分失败再试，仅一批请求运行，旧进度不能覆盖新结果。

<a id="w2-49"></a>

### W2-49 · P2　大型本地归档同步打开和枚举可能阻塞界面，失败没有提示

**确认**　G低9　｜　[MainViewModel.kt#L1651](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1651)、[MainViewModel.kt#L2445](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2445)、[ArchiveHandle.kt#L48](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ArchiveHandle.kt#L48)

**触发与影响**　从本地库进入时在调用线程构造句柄、枚举条目，异常或空归档直接返回。

**建议处理**　把打开和枚举移至 IO，Swing 按请求身份发布，失败或迟到关闭句柄并显示原因。

- [ ] **验收 W2-49**　慢 7z、空 ZIP 和打不开的归档，等待期间可导航，迟到结果不接管会话且文件可移动。

<a id="batch-7"></a>

## 第 7 批　爬虫补页、网络取消与登录

用一期恢复后的真实部分 Token 快照测试分页。网络层统一请求登记、停止、唯一终态和响应关闭，归档二段取链回归第三批。登录同时验证正式凭证与隔离候选。W2-33 至 W2-35 属于潜伏接口，单独验收，未启用前不按线上故障统计。

**建议回归**　SpiderQueenTest、SpiderMetadataTest、DownloadRateLimiterTest、OkHttpCookieJarTest、DesktopLoginTest、SqliteCookieStoreTest、ReaderHttpCallsTest、WatchedControllerTest。增加受控 Call 和分发测试。

<a id="w2-17"></a>

### W2-17 · P1　部分已有预览 Token 导致补全提前停止，大画廊尾部可能永远缺页

**确认**　G高2、D21　｜　[SpiderQueen.java#L413](core/src/main/java/com/hippo/ehviewer/spider/SpiderQueen.java#L413)、[SpiderQueen.java#L458](core/src/main/java/com/hippo/ehviewer/spider/SpiderQueen.java#L458)、[SpiderInfo.java#L40](core/src/main/java/com/hippo/ehviewer/spider/SpiderInfo.java#L40)

**触发与影响**　MPV 不可用时，后续预览分页没有新增键就退出，mTriedDetailPages 只允许一轮。分页上限为 0 至 100，按每页 20 张估算约 2020 张，实际覆盖与预览布局有关。

**建议处理**　按缺失目标页和实际预览范围定位，合并重复请求，区分已缓存、真正末页及暂时失败，限制重试并响应取消。

- [ ] **验收 W2-17**　前两批已缓存、稀疏缺口、超过 2020 页、不同预览密度、临时失败及取消，保留旧 Token，不盲扫整本。

<a id="w2-29"></a>

### W2-29 · P1　取消请求时底层调用可能继续，终态回调可能重复或丢失

**竞态**　G中8　｜　[EhRequest.java#L50](core/src/main/java/com/hippo/ehviewer/client/EhRequest.java#L50)、[EhClient.java#L63](core/src/main/java/com/hippo/ehviewer/client/EhClient.java#L63)、[EhClient.java#L90](core/src/main/java/com/hippo/ehviewer/client/EhClient.java#L90)、[MainViewModel.kt#L3221](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L3221)

**触发与影响**　取消与任务绑定分离，setCall 先检查再写，stop 和 run 分开获取回调。非致命 AssertionError 进入强转 Exception 分支还可能产生 ClassCastException，挂起调用收不到终态。

**建议处理**　统一登记与取消协议，原子领取唯一终态，停止后登记的 Call 立即取消。保留致命错误传播，其余异常保留 cause。

- [ ] **验收 W2-29**　在绑定前后、网络返回时及更换 Call 时取消，成功、失败、取消合计一次，断言异常不会挂起。

<a id="w2-30"></a>

### W2-30 · P1　Cookie 存取丢失域和作用范围，跨子域登录可能失败

**确认**　G高3　｜　[OkHttpCookieJar.java#L26](core/src/main/java/com/hippo/ehviewer/core/http/OkHttpCookieJar.java#L26)、[SqliteCookieStore.kt#L59](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteCookieStore.kt#L59)、[DesktopLogin.kt#L15](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/DesktopLogin.kt#L15)、[EhUrl.java#L51](core/src/main/java/com/hippo/ehviewer/client/EhUrl.java#L51)

**触发与影响**　响应只按请求 host 保存，请求仅精确读取；hostOnly、path、secure 和过期信息没有完整持久化。是否影响某个接口取决于实际 Set-Cookie 与目标域，不能假设所有登录都失效。 EhUrl 的常规 API 使用主站 host 加 api.php，不能用假设的 api 子域判断影响。

**建议处理**　区分服务端 Cookie 与手动登录凭证，持久化必要作用域并按请求匹配，旧数据默认保守处理。禁止简单遍历所有父域发送。

- [ ] **验收 W2-30**　父域、仅主机、同名不同路径、过期删除、HTTPS 限制、无关域、重启及候选登录隔离，日志不得暴露凭证。

<a id="w2-31"></a>

### W2-31 · P2　单条非法 Cookie 可能令整个请求构建失败

**确认**　G低5　｜　[OkHttpCookieJar.java#L43](core/src/main/java/com/hippo/ehviewer/core/http/OkHttpCookieJar.java#L43)、[SqliteCookieStore.kt#L81](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteCookieStore.kt#L81)

**触发与影响**　循环中直接构建 Cookie，某条存量值不合法就中断请求。不能由此推断整个进程一定崩溃。

**建议处理**　逐条验证和隔离，避免写回时删掉并发更新的新值，认证字段无效时撤销不可信的验证状态。

- [ ] **验收 W2-31**　非法名称或值与正常 Cookie 并存，仅坏项跳过且日志无明文。

<a id="w2-32"></a>

### W2-32 · P2　归档取链的第二次请求未登记到核心任务

**确认**　G低6　｜　[EhEngine.java#L1009](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1009)、[MainViewModel.kt#L1414](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1414)

**触发与影响**　第二次调用未 setCall，响应关闭依赖正常读取，异常上下文仍可能来自第一段。桌面当前传 null 并使用 ReaderHttpCalls 跟踪网络，不能断言桌面一定无法取消。

**建议处理**　两段分别管理响应与错误上下文，有任务时登记当前 Call，保留桌面外层取消。

- [ ] **验收 W2-32**　第二段阻塞、解析异常、空内容、失败状态及正常跳转，资源均释放。

<a id="w2-18"></a>

### W2-18 · P2　限速依赖系统墙钟，时间回拨可造成异常长等待

**确认**　G低3　｜　[DownloadRateLimiter.java#L23](core/src/main/java/com/hippo/ehviewer/spider/DownloadRateLimiter.java#L23)

**触发与影响**　窗口起点和睡眠时长使用 currentTimeMillis，超限时回拨量会计入等待。

**建议处理**　用单调时钟计算经过时间和并发预留窗口，保留中断语义。

- [ ] **验收 W2-18**　模拟回拨、并发超限、动态关闭限速及中断，无真实长时间等待。

<a id="w2-33"></a>

### W2-33 · P2　图片搜索重定向未释放前一响应，临时图片可能覆盖同名文件

**潜伏**　G中9、复查新增　｜　[EhEngine.java#L1135](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1135)、[EhEngine.java#L1197](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1197)、[EhClient.java#L187](core/src/main/java/com/hippo/ehviewer/client/EhClient.java#L187)

**触发与影响**　桌面未检出发起 METHOD_IMAGE_SEARCH。核心对无扩展名文件复制到同目录同名 jpg 并允许覆盖，shouldDelete 从未置真。手动 302 分支替换响应且未登记新 Call。

**建议处理**　启用入口前修复。优先直接传原文件并单独指定上传名，否则用唯一临时文件和 finally。分段关闭响应和登记取消。

- [ ] **验收 W2-33**　预存同名 jpg 保持原样，302、取消、异常均不残留，绝不删除原文件。

<a id="w2-34"></a>

### W2-34 · P2　编辑订阅方法常量实际分派到删除操作

**潜伏**　G中11　｜　[EhClient.java#L204](core/src/main/java/com/hippo/ehviewer/client/EhClient.java#L204)、[MainViewModel.kt#L727](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L727)、[MainViewModel.kt#L745](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L745)

**触发与影响**　编辑与删除共用分支，但桌面现有编辑走 METHOD_ADD_TAG。当前 UI 编辑不能据此判定会删标签。

**建议处理**　先让不支持的编辑方法明确失败，或校验参数后路由到正确编辑实现。

- [ ] **验收 W2-34**　编辑永不产生删除请求，只有明确删除调用可执行删除。

<a id="w2-35"></a>

### W2-35 · P3　订阅 API 对空任务的契约不一致

**潜伏**　G中10　｜　[EhEngine.java#L1305](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1305)、[EhEngine.java#L1334](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1334)、[EhEngine.java#L1372](core/src/main/java/com/hippo/ehviewer/client/EhEngine.java#L1372)

**触发与影响**　getWatchedList 标注可空却直接调用 setCall，另两处未声明可空。当前桌面统一由 EhClient 传非空任务。

**建议处理**　明确三个方法各自是否支持同步空任务，支持则安全登记，否则在入口声明并检查。

- [ ] **验收 W2-35**　直接调用与客户端调用，保留非空取消能力。

<a id="batch-8"></a>

## 第 8 批　阅读页识别、进度与交互

分别确认画廊、归档和页码的身份。正规页名不代表总页数可信，未知总数先约束分配范围。进度写回与标签编辑验证顺序，退出前处理待写数据。W2-28 先验证像素所有权与内存曲线，W2-44 明确物理方向与逻辑翻页规则后再改。

**建议回归**　LibraryLocalFilesTest、ReaderSessionTest、LibraryUpdatesTest、SpiderMetadataTest。补充焦点、键盘、缩放、窗口状态及原生内存测量。

<a id="w2-21"></a>

### W2-21 · P1　阅读器误收用户数字图片，未知页数可能按极大编号分配列表

**确认**　D7　｜　[MainViewModel.kt#L1747](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1747)、[MainViewModel.kt#L2026](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2026)、[MainViewModel.kt#L2096](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2096)、[LibraryLocalFiles.kt#L10](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryLocalFiles.kt#L10)

**触发与影响**　任意位数数字名参与选页。总页数未知时按最大序号创建连续列表。20241201.jpg 本身也是八位，单靠位数无法排除。

**建议处理**　统一正八位页名和格式检查，已知总数只纳入范围内条目。未知页数用可信元数据、合理上限或稀疏映射，拒绝异常跨度，不能把最大编号直接当总页数。

- [ ] **验收 W2-21**　混入 1.jpg、2.jpg、零号、日期名、九位名和缺号，正式页优先，未知总数不巨量分配，用户文件不变。

<a id="w2-25"></a>

### W2-25 · P1　重新打开本地归档清空标签和加入时间，路径散列还可能串库

**确认**　D9、复查新增　｜　[MainViewModel.kt#L1651](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1651)、[MainViewModel.kt#L1675](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1675)、[MainViewModel.kt#L1697](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1697)、[SqliteRepositories.kt#L445](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt#L445)、[MainViewModel.kt#L2445](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2445)

**触发与影响**　每次新建 LibraryItem 全量覆盖；异步写回可能压过进度。归档使用路径的 32 位散列绝对值作 gid，同时进度键也用散列。不同路径可能碰撞，且与线上 gid 共用主键。

**建议处理**　按来源和规范路径确认身份，持久化无冲突映射并保守兼容旧键。事务内只更新应变字段，保留用户标签、加入时间和较新进度。

- [ ] **验收 W2-25**　同一路径重复打开、编辑时迟到写回、同目录 Aa.zip 与 BB.zip 及同 gid 下载条目互不覆盖，无法判定的旧行不自动合并。

<a id="w2-26"></a>

### W2-26 · P2　快速切换或退出后，旧 .ehviewer 进度优先于新设置

**确认**　D10　｜　[MainViewModel.kt#L1823](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1823)、[MainViewModel.kt#L1858](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1858)、[MainViewModel.kt#L3242](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L3242)

**触发与影响**　设置立即写入，元数据防抖 300ms，跨画廊共用一个待写作业。读取优先使用范围内的非零头部进度，未核对身份和新旧。

**建议处理**　按画廊合并写入并保存版本，切换与退出时完成待写，读取核对 gid、token 和新旧，保留外部旧格式兼容。

- [ ] **验收 W2-26**　300ms 内切换、返回第一页、退出重开、错误头及迟到写入，Token 不丢失。

<a id="w2-28"></a>

### W2-28 · P2　高清缩放和分辨率探测的 Skia 临时对象未及时释放

**待测**　G中4、D16　｜　[MainViewModel.kt#L2066](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L2066)、[SkiaImageSupport.kt#L12](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SkiaImageSupport.kt#L12)

**触发与影响**　source、Surface、snapshot 和探测 Image 未显式关闭，存在原生内存压力。静态代码不能证明持续泄漏。

**建议处理**　先验证当前转换 API 的像素所有权，再按作用域关闭临时对象。避免提前释放仍显示的位图。

- [ ] **验收 W2-28**　小图及大于 2048 的图片反复翻页、扫描、异常和退出，记录原生内存趋势及绘制正确性，对照一期 M01 的驻留缓存预算。

<a id="w2-43"></a>

### W2-43 · P2　页码输入框的方向键和编辑键被阅读器优先消费

**确认**　G中1　｜　[ReaderPane.kt#L141](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L141)、[ReaderPane.kt#L428](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L428)

**触发与影响**　父级 onPreviewKeyEvent 在文本控件处理前执行。导航键、选择、编辑和退出操作可能互相干扰。

**建议处理**　跟踪输入焦点，编辑时让出文本按键，明确 Enter 提交与 Esc 先退出编辑。

- [ ] **验收 W2-43**　输入多位数后移动光标和选区，页码不变，焦点移出后快捷键正常。

<a id="w2-44"></a>

### W2-44 · P2　从右向左只调整双页布局，左右点击与方向键仍按默认顺序

**决策**　G中2　｜　[ReaderPane.kt#L146](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L146)、[ReaderPane.kt#L306](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L306)、[ReaderPane.kt#L509](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L509)、[ReaderPane.kt#L565](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L565)、[MainViewModel.kt#L1794](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L1794)

**触发与影响**　页面视觉顺序与物理方向操作分离，readerNext 和 readerPrev 按索引步进。需要区分方向动作和逻辑上一页、下一页。

**建议处理**　建议 RTL 反转左右区域及方向键，明确 A、D、空格和滚轮规则；保留逻辑按钮语义。

- [ ] **验收 W2-44**　单页、双页、首尾、奇偶页和连续滚动，切方向后立即生效。

<a id="w2-45"></a>

### W2-45 · P2　退出阅读器会把原本最大化的窗口改成普通窗口

**确认**　G低7　｜　[ReaderPane.kt#L83](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L83)、[ReaderPane.kt#L89](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ReaderPane.kt#L89)

**触发与影响**　退出全屏或离开组件都写 Floating，即使进入前已最大化，甚至没有主动进入全屏。

**建议处理**　仅恢复阅读器自己改过的窗口状态，保存进入全屏前的 placement。

- [ ] **验收 W2-45**　普通、最大化、原全屏三种状态，覆盖不切换、反复切换和侧栏离开。

<a id="batch-9"></a>

## 第 9 批　标签数据与更新检查

分别提交标签更新、版本比较和默认请求头改动。回归验证旧缓存可用、失败提示准确，并确认更新检查与站点请求各自的显式请求头得到保留。

**建议回归**　EhTagDatabaseTest、UpdateCheckerTest。新增并发更新、原子移动回退和请求头捕获测试。

<a id="w2-50"></a>

### W2-50 · P2　强制更新标签失败却提示就绪，并发更新共用同一临时文件

**确认**　G中7、D补充　｜　[TagTranslationStore.kt#L36](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/TagTranslationStore.kt#L36)、[MainViewModel.kt#L562](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt#L562)

**触发与影响**　更新异常返回旧库，界面无法区分成功和回退。固定临时文件没有串行控制、原子移动回退或失败清理。

**建议处理**　区分自动使用缓存、更新成功和失败后使用旧版。合并并发请求，在同目录唯一暂存，校验并解析后再发布。仅对不支持原子移动作安全回退，失败保留旧库并清理本次临时文件。

- [ ] **验收 W2-50**　断网、校验失败、解析失败、占用和并发更新，旧库可用且提示真实。

<a id="w2-51"></a>

### W2-51 · P3　版本比较把预发布数字当补丁，可能误报更新

**确认**　G低4　｜　[UpdateChecker.kt#L22](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/UpdateChecker.kt#L22)、[UpdateChecker.kt#L44](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/UpdateChecker.kt#L44)

**触发与影响**　拆分后丢弃非整数，0.2.0-beta.1 会排到 0.2.0 之后。检查器访问 latest，线上是否返回此类标签需另证。

**建议处理**　按项目支持的版本格式比较主版本、预发布和构建信息，不识别的标签保守处理。

- [ ] **验收 W2-51**　v 前缀、数字版本、beta.2 与 beta.10、正式版、构建后缀，预发布不覆盖同版本正式版。

<a id="w2-52"></a>

### W2-52 · P3　默认 HTTP 请求头覆盖调用方显式值

**确认**　G低4　｜　[DesktopHttpEngine.kt#L19](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopHttpEngine.kt#L19)、[UpdateChecker.kt#L22](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/UpdateChecker.kt#L22)

**触发与影响**　拦截器无条件替换 User-Agent 和 Accept-Language，更新检查器自己的客户端标识也会消失。

**建议处理**　先核对站点请求和更新检查各自的显式头，仅在缺失时补默认值。

- [ ] **验收 W2-52**　在拦截器下游捕获实际请求，核对自定义值、大小写不同的头名、默认值及重定向后的最终头。

## 联合验收与交付记录

单项通过后，再按以下顺序验证跨模块结果。记录失败前后的文件清单、关键数据库字段、任务状态和 UI 显示，不能只检查方法返回值。

| 组合 | 操作顺序 | 必须满足 |
|---|---|---|
| W2-01、03、04、05 | 旧库目录映射 → 归档替换 → 请求删文件 → 进程中断 → 再次启动 | 未决事务先恢复，备份不被递归删除，根外文件未触碰，普通下载不会抢先恢复 |
| W2-02、06、08、27 | A 弹窗慢返回 → B 安装 → 改标签 → 重读原页 → 重启 | 表单、文件、下载行、库行和阅读图像均属 B，旧档位不回写 |
| W2-09、11、12、13 | 排队时请求迁移 → 指针写失败 → 新写入 → 重试并重启 | 失败可继续用原库，重试不会发布过期快照，任务只启动一次 |
| W2-15、16、19 | 末块落盘中断 → 续传 → 另一画廊占槽 → 解锁 → 重启 | 完整 ZIP 可复用，未确认归属的文件保留，已提交画廊不二次安装 |
| W2-21、23、25、26 | 本地归档与在线画廊快速交替 → 翻页 → 侧栏离开 → 重开 | 进度和标签不串，旧会话最终释放，未知页数不按异常序号分配 |
| W2-07、36、37、38、39 | 导入 → 完成下载 → 删除下载记录 → 导出 → 重开 | 本地库仍可读，来源和档位一致，过滤器刷新，导出库中关联记录一致 |
| W2-29、30、32、42 | 登录保存回滚失败 → 重开 → 归档第二段请求期间取消 | 不发布部分登录状态，底层请求释放，终态回调仅一次 |
| W2-22、23、24、47、49 | 首帧空页 → 枚举异常 → 重试 → 切换路由后旧请求返回 | 不会一直加载，翻页有效，旧结果不覆盖新会话，归档句柄可关闭 |

### 建议命令

从仓库根目录执行。先确认 JDK 和 Gradle 可用。以下仅列已存在的测试类，新增测试后同步补充命令。

```powershell
git status --short
git diff f2bfebea..HEAD -- core desktop
git diff HEAD -- core desktop
.\gradlew.bat :desktop:test --tests "*ArchiveDialogControllerTest" --tests "*ArchiveTaskControllerTest" --tests "*LibraryOperationsTest" --tests "*ReaderSessionTest" --tests "*GalleryDirectoryTest" --tests "*RedownloadTest" --tests "*AndroidDbImporterTest" --tests "*ArchiveInstallerTest" --tests "*ArchiveRecoveryTest" --tests "*LatestRequestTest" --configure-on-demand
.\gradlew.bat :core:test --tests "*SpiderDenTest" --tests "*DownloadEngineTest" --tests "*SpiderQueenTest" --configure-on-demand
.\gradlew.bat :core:test --rerun :desktop:test --rerun --configure-on-demand
git diff --check
```

### 完成标准

1. 每项记录复现输入、修复前观察、修复提交、测试名和结果。未复现的风险写明缺少的证据。产品决策写明选定行为和兼容范围。
2. Windows 文件占用、目录联接、托盘、窗口状态、实际进程退出和原生内存需要对应环境验证。注明是真实句柄、独立进程还是异常注入，不以模拟结果代替实测。
3. 每批更新上方统计和勾选框。合并前重跑两个模块，分别记录通过、失败、跳过数量。提交后回填实际短哈希，避免只保留“本轮工作区”。
4. 一期文末仍有 28 处“本轮工作区”。如整理历史提交，应按测试和差异核实每项对应提交，不能统一填二期基线。

| 编号 | 修复提交 | 修复前证据 | 验收测试与结果 | Windows 实测、剩余风险或决定 |
|---|---|---|---|---|
| W2-03 短路径补充 | 工作区，待提交 | 默认 8.3 临时目录下 34 项中 21 项失败 | ArchiveRecoveryTest 新增双向别名和同目标联接测试 | 真实短路径全量 335 项通过，长路径复验 73 项通过 |
| W2-02 | `897bf4d4` | 表单与画廊分开保存，旧回调能重开弹窗或串用表单 | ArchiveDialogControllerTest 新增 3 项通过 | 已验证阻塞调用、Swing 发布、任务参数和取消，未消耗真实归档额度 |
| W2-01 第二轮补充 | `e5ddc54b` | 普通更新可丢弃旧归属，归档登记、进度和详情读取异常可能逃逸 | GalleryDirectoryTest、LibraryOperationsTest 新增 5 项通过 | 覆盖文件优先导入、损坏行原文保留、跨来源进度、迟到回调和取消。未手动操作图形界面 |
| W2-01 第一轮补充 | `8151f01c` | 重下被拒后旧任务暂停，元数据守卫异常逃逸，旧库坏 JSON 阻断启动，多次属性访问重复查库 | RedownloadTest、ReaderSessionTest、GalleryDirectoryTest 新增 6 项通过 | 实测在线新目录联接、元数据联接、迟到错误、活动下载、部分迁移表和 256 页扫描。W2-24 保留界面复验 |
| W2-01 | `34316368` | 修复前三项回归失败，两个 gid 均能登记，导入未跳过非法或冲突项，旧库越界与重复映射未被拦截 | GalleryDirectoryTest、SpiderMetadataTest、RedownloadTest 通过 | 实测顶层及嵌套 junction，两个 SpiderQueen 页面任务均报告失败并结束，外侧文件保留 |
| W2-03 | `34316368` | 旧代码仅检查符号链接，事务未保存历史真实根，依据代码审查 | ArchiveInstallerTest、ArchiveRecoveryTest、RedownloadTest 通过 | BACKING_UP、REPLACING 预置真实备份，配置变化或原路径改指向时拒绝恢复。还原后重复恢复成功，另测工作目录、old、new 联接和旧表升级 |
