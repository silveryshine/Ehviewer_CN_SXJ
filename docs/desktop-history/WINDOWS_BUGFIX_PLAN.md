# Windows 桌面版 Bug 修复计划

适用分支 `ehviewer_desktop_version`，核对基线 `33a944ee`。范围为 `core` 和 `desktop`，Android 原版作为数据兼容性参照。

## 问题编号与修复优先级

每个问题都有固定编号。字母表示来源或原报告的严重程度，后两位数字是该组内的序号。后续调整优先级或关闭问题时保留原编号。

| 前缀 | 英文含义 | 编号范围 | 来源与含义 |
|---|---|---|---|
| B | Bug | B01–B10 | 首轮 Windows 桌面版代码审查（`c43c866b` 至 `2d950e9b`）的统一编号，包含不同严重程度的问题 |
| H | High | H01–H06 | 第二轮 Gemini 审查原列为高危的问题 |
| M | Medium | M01–M12 | 第二轮 Gemini 审查原列为中危的问题 |
| L | Low | L01–L06 | 第二轮 Gemini 审查原列为低危的问题 |
| F | Follow-up | F01–F03 | 初次修复后复查发现的补充问题 |

**当前修复顺序看 P0–P3 和任务依赖**，P0 优先级最高。例如 `M09 · P0` 表示第二轮原列中危的第 9 项。复测确认文件优先导入会产生重复记录，因此本计划将它提升到 P0，实施前先修 H01 和 L04。

## 状态与执行顺序

| 状态 | 数量 | 范围 |
|---|---:|---|
| 已修复，保留回归 | 4 | B01–B04 |
| 数据库与归档已修复，保留回归 | 12 | H01、L04、M09、H05、M08、H04、B07、M07、M12、L01、L03、F03 |
| 下载引擎并发安全已修复，保留回归 | 3 | H03、M02、M04 |
| 安全重下与分辨率已修复，保留回归 | 2 | B06、B10 |
| 配置与数据目录已修复，保留回归 | 3 | H06、F02、B05（M06 设置部分随第 6 批合并计数） |
| 图片下载与 Spider 元数据已修复，保留回归 | 4 | M06、H02、M05、M03 |
| 本地库与界面状态已修复，保留回归 | 3 | L05、B08、B09 |
| 缩略图性能优化已修复，保留回归 | 1 | M01 |
| 资源管理与异常处理已修复，保留回归 | 3 | L06、M10、F01 |
| 待确认规则 | 1 | L02 |
| 暂不修改 | 1 | M11 |

**执行进度** 九批共 35 项已完成，L02 仍待确认规则，M11 暂不修改。M06 跨两批实施，统计时只算一个问题。

| 批次 | 主题 | 问题编号 |
|---|---|---|
| 1 | 数据库一致性与导入导出 | H01、L04、M09、H05、M08 |
| 2 | 归档任务可靠性 | H04、M07、B07、L03、M12、L01 |
| 3 | 下载引擎并发安全 | H03、M02、M04 |
| 4 | 安全重下与分辨率 | B06、B10 |
| 5 | 配置与数据目录安全 | M06（设置）、H06、F02、B05 |
| 6 | 图片下载与 Spider 元数据 | M06（画廊元数据）、H02、M05、M03 |
| 7 | 本地库与界面状态 | L05、B08、B09 |
| 7 后补修 | Android 数据库导入前备份 | F03 |
| 8 | 缩略图性能优化 | M01 |
| 9 | 资源管理与异常处理 | L06、M10、F01 |

P0 涉及文件丢失、启动阻塞或确定的数据错误，P1 影响核心操作，P2 为边界可靠性，P3 为低概率加固。每项验收通过并记录提交或工作区状态后才勾选。

## 接手指南

正文按源码模块分组，批次以上表为准。只拿到一个编号时，先搜索文中的编号，读对应清单和同节的复现说明。已勾选项保留修复前的描述，实际修复和验证状态见文末。单项修复无需顺带改完整个模块。基线之后如已有相关提交，先用下述用例检查仍能否复现，避免重复实现。

| 简称 | 源码根目录（相对仓库根目录） | 测试位置 |
|---|---|---|
| 桌面 | [desktop](desktop/src/main/kotlin/com/hippo/ehviewer/desktop) 下的 `ui/`、`platform/`、`importer/`、`archive/` 及根包 | [desktop 测试](desktop/src/test/kotlin/com/hippo/ehviewer/desktop) |
| 核心 | [core](core/src/main/java/com/hippo/ehviewer) 下的 `spider/`、`dao/`、`core/repo/` | [下载引擎测试](core/src/test/java/com/hippo/ehviewer/spider) |
| Android 对照 | [BookmarksBao.java](app/src/main/java/com/hippo/ehviewer/dao/BookmarksBao.java) 中的建表语句 | 仅核对兼容格式 |

`app` 和 `core` 有同名 Java 类。Windows 下载、阅读链路使用 `core`。下文行号以基线为准，代码移动后按类名和方法名查找。可在根目录执行 `git diff 33a944ee..HEAD -- core desktop` 查看后续已提交改动，另用 `git status --short` 检查未提交工作。

### 状态归属和依赖

| 场景 | 判断依据 | 容易引入的回归 |
|---|---|---|
| 任务是否仍可回写 | 同一 gid 当前对应的任务实例和执行轮次 | 删除后同 gid 重建，旧请求仍可能返回。只比较 gid 会破坏 B02 |
| 已有页面与目标档位 | 磁盘有效页、已有来源信息、当前请求档位分别记录 | 排队或请求成功不保证每页都是目标档位，换源还可能回退到另一个档位 |
| 归档提交结果 | SQLite 的 `archive_install.phase` 及工作目录中的恢复资料 | 用可损坏的 `archive_task.json` 决定回滚已提交画廊 |
| 数据库导入 | SQL 主键定位存量行，业务字段判断两条记录是否冲突 | 只修新插入的 JSON 会漏掉所有旧行。先做 H01 和 L04，再做 M09 |
| 界面异步操作 | 当前操作 ID、查询和页面生命周期 | 只取消协程仍可能收到阻塞调用的迟到结果，失败和 finally 也可能覆盖新状态 |

### 尚未确认的产品选择

B05 的暂停任务规则见第 5 批修复结果，B10 的混合档位规则见第 4 批修复结果。先保持旧库可读、已有文件可恢复，在对应测试中写明所选行为。涉及丢弃用户数据、改变导出格式或新增不可逆迁移时，先确认具体规则。L02、M11 不计入本轮待办。

**验证依据** 上轮已用临时数据库复现 H01、H04、H05、M08、M09。M08 通过构造嵌套调用复现，当前未发现生产调用链嵌套。其余项来自源码和调用时序核对，竞态与故障场景需补可重复测试。未勾选的验收条件仍为待执行目标。

## 下载任务生命周期

定位于 `DownloadEngine.java` 的入队、暂停、恢复、关闭和 `runTask`，以及 `SpiderQueen.java` 的 `downloadAll`、`cancel`。

### H03 · P1　暂停下载或退出客户端时，下载线程可能在 `DownloadEngine` 调用 `cancel()` 前清空 `task.queen`，触发空指针异常

**代码位置与原因**　[DownloadEngine.java](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java) 的 `pause()`（234–236 行）和 `close()`（471–473 行）都先判断 `task.queen != null`，再读取一次 `task.queen` 调用 `cancel()`。此字段指向当前画廊的下载器 `SpiderQueen`。

**触发过程与影响**　下载恰好结束时，控制线程第一次读到非空引用。下载线程随后在 `runTask()` 的 `finally`（397–398 行）关闭下载器并将引用置空。控制线程第二次读取就会对 null 调用 `cancel()`，抛出 `NullPointerException`。`volatile` 无法保证两次读取相同，清空引用的线程也没有持有 `pause()` 的锁。

**建议修复**　在 `pause()` 和 `close()` 两处都按 `delete()`（265 行）的写法捕获一次引用。随后只操作局部变量，避免在条件成立后再次读取共享字段。

```java
SpiderQueen queen = task.queen;
if (queen != null) {
    queen.cancel();
}
```

这段修改仅处理引用被清空的问题。线程池关闭后仍提交新页见 M02，重复入队见 M04。

- [x] **验收 H03**　在 `DownloadEngineTest` 中分别让暂停、退出与最后一页完成并发发生。两条路径都不能抛出空指针异常，暂停的任务可恢复，关闭后工作线程能退出。另跑删除任务的现有回归用例。
### M02 · P1　暂停下载时，`SpiderQueen` 仍可能向已关闭的线程池提交图片任务，导致提交被拒

相关源码　[SpiderQueen.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderQueen.java)、[DownloadEngine.java](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java)

**代码位置与原因**　`SpiderQueen.java` 的 `cancel()` 设置取消标记并关闭线程池，`downloadAll()` 在第 256 行重置标记，随后逐页提交。

**触发过程与影响**　在创建下载器后、提交第 1 页前或提交到一半时暂停，下一次 `execute()` 可能抛出 `RejectedExecutionException`。`DownloadEngine.runTask()` 会捕获异常，不能据此认定客户端必然崩溃。

**建议修复**　取消后禁止重新激活同一 Queen，处理提交过程中线程池关闭及未提交页计数。

- [x] **验收 M02**　分别在首次提交前、提交中、网络阻塞时取消，验证工作线程可退出，下一任务能开始，取消不会误报下载失败。

### M04 · P1　重复入队或暂停后恢复等待中的画廊，会让同一画廊在下载队列中占据多个位置

相关源码　[DownloadEngine.java](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java)

**代码位置与原因**　`DownloadEngine.java` 的 `pause()` 未移除等待项，`resume()` 直接执行 `mQueue.offer(gid)`，`enqueue()` 只拦截正在下载的任务。

**触发过程与影响**　A 下载中，B、C 等待。暂停再恢复 B，队列可能从 `[B, C]` 变为 `[B, C, B]`，上下移只操作其中一项。`startTask()` 有状态检查，重复排队未必会重复下载。

**建议修复**　同一 gid 最多一个等待项，暂停时移出队列，恢复和重复入队去重。为重下提供可等待的停止机制，等待期间不持有工作线程退出所需的锁。

- [x] **验收 M04**　阻塞 A，反复暂停、恢复、移动 B，验证 B 只执行一次、顺序正确，快速恢复不会被旧任务覆盖。

回归入口为 `DownloadEngineTest`、`SpiderQueenConcurrencyTest`。保留 B02 的删除、同 gid 重建和旧线程迟到回写检查。

### 复现场景与断言

1. **M04** 用 `DownloadEngineTest.BlockingFetcher` 阻塞 A，依次入队 B、C。暂停 B 时队列应只剩 C，恢复 B 两次后队列只有一个 B。再移动 B、释放 A，核对实际开始顺序与展示顺序。另测等待中的 B 再次 enqueue。仅断言 B 最终下载一次会漏报，`startTask` 已会跳过部分重复项。
2. **H03** 在 `pause/close` 读取 queen 与 `runTask` 清空引用的交界处制造并发。同步方法只保护持同一锁的访问，`volatile` 两次读取可得不同值。验证退出后无空指针、无卡住的工作线程。
3. **M02** 在创建 queen 后、首次提交前及已有部分页面提交后分别触发 `cancel`。检查 `shutdown` 后不再接受新工作，已接收页能执行 finally，未接收页不会被永久计入等待数。保留原有优雅关闭语义，直接改用 `shutdownNow` 会丢弃已排队页的倒计时。
4. 快速暂停再恢复同一个 gid，直到旧请求退出前保持新任务可追踪。检查 `downloads`、等待队列和实际文件三者。供 B06 使用的停止信号需涵盖仍可能发布文件的页面线程，仅移除数据库行不够。

### 第 3 批修复结果与第 4 批接入说明

每轮下载使用独立的 `Attempt`，持有固定的 `SpiderQueen` 和独立的 HTTP 取消范围。暂停、删除、关闭都会取消本轮请求。队列操作、启动和回调更新共用引擎锁，旧任务退出后才启动下一轮。页面线程按需领取页码，取消后等待已启动的写入线程退出。

- 在后台线程调用 `pauseAndAwait(gid, timeout, unit)`。返回 true 表示检查时该画廊已无活动任务或排队项。超时、被中断或仍有任务时不得替换文件。该方法不会锁定后续入队，第 4 批需在暂停到替换结束期间阻止同一 gid 重新启动。
- `close()` 发起取消并保留可恢复的等待状态。需要确认引擎退出时，在后台线程调用 `awaitTermination(timeout, unit)`。

新增 7 个测试，下载引擎和 SpiderQueen 用例连续 3 轮通过。全量通过 Core 81 项、Desktop 120 项。使用阻塞替身和 OkHttp 拦截器控制时序，未手动操作客户端或访问真实网站。

## 归档恢复、取消与解压

定位于 `Main.kt`、`archive/ArchiveRecovery.kt`、`ArchiveTask.kt`、`ArchiveInstaller.kt` 和 `MainViewModel.kt` 的归档流程。

**修复后入口**　[ArchiveTaskController.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskController.kt) 管理暂停、取消、恢复和每轮写入资格。[ArchiveTaskStore.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskStore.kt) 统一处理持久化、路径校验、隔离和清理。以下原因描述对应修复前的基线。


### H04 · P0　归档图片已安装，但损坏的 `archive_task.json` 会让客户端重启后反复要求重试或退出

相关源码　[ArchiveRecovery.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveRecovery.kt)

**代码位置与原因**　`Main.kt` 启动时先调用 `ArchiveRecovery.kt` 的 `recoverArchiveInstall()`。事务已是 `COMMITTED` 时，`clearCommittedTask()` 仍会解析下载任务 JSON 和 `tempPath`。

**触发过程与影响**　解析异常会跳过 `finishInstall()`，数据库保留同一条待恢复记录。下次启动重复失败，备份和迁移也会被阻止。

**建议修复**　在 COMMITTED 阶段分开处理关键恢复与辅助任务文件。隔离损坏 JSON，规范化路径，跳过不可信 ZIP，记录原因。保留旧页救援和关键清理失败时的恢复记录。

- [x] **验收 H04**　构造坏 JSON、非法路径、不同任务 ID、带相对段的配置目录，验证可安全结束的事务清零，重启可进主界面，其他任务及目录外文件不变。

### B07 · P1　用户取消归档下载后，后台协程可能把同一任务重新保存为暂停，重启后任务再次出现

相关源码　[MainViewModel.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt)

**代码位置与原因**　`MainViewModel.kt` 的进度回调用 `task.copy()` 更新界面。`cancelArchiveDownload()` 改的是这份副本，`launchArchiveTask()` 捕获取消异常时检查的是原对象。

**触发过程与影响**　在一次进度刷新后点取消，原对象仍可能为 `DOWNLOADING`，后台于是保存 `PAUSED`，遗留临时 ZIP。

**建议修复**　以任务 ID 和统一控制状态区分暂停、取消与已提交，界面副本只负责展示。

- [x] **验收 B07**　进度刷新后取消并重启，旧任务不得复活，未提交的临时文件按所有权清理。暂停后重启仍可续传，替换中断沿用事务恢复。

### M07 · P1　归档进度与暂停、取消操作并发写入同一个临时文件，可能丢失或覆盖最新任务状态

相关源码　[ArchiveTask.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTask.kt)

**代码位置与原因**　`ArchiveTask.kt` 的 `ArchiveTaskStore.save()` 共用 `archive_task.json.tmp`，没有与 `clear()` 串行化，移动失败也不报告。

**触发过程与影响**　进度写入与暂停重叠时，一个调用可能移动另一个调用的文件。旧进度晚于清除到达时还可能重新生成任务。文件系统不支持原子移动时保存也会失败。

**建议修复**　与 B07 共用状态管理，串行保存和清除，拒绝过期快照。使用同目录唯一临时文件，处理不支持原子移动的文件系统，记录写入失败。

- [x] **验收 M07**　交错执行进度保存、取消、开启新任务，验证旧写入不能复活任务或覆盖新任务，失败后仍可读取上次有效记录。

### M12 · P2　ZIP 图片实际解压大小超过声明值时，归档安装器可能写满磁盘后才报错

相关源码　[ArchiveInstaller.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt)

**代码位置与原因**　`ArchiveInstaller.kt` 的 `extractPages()` 按 `entry.size` 累加预估空间，复制到文件后才比较大小和 CRC。

**触发过程与影响**　若输入流实际产出超过声明大小，空间预检无法限制已经写入的字节。负大小是防御性检查项，尚未证实正常 ZIP 会返回负值。

**建议修复**　拒绝负大小，保留总量溢出及空间检查，每次写入前限制累计字节，保留 CRC 和图片校验。

- [x] **验收 M12**　异常条目应在超限写入前终止，旧画廊完整。

### L01 · P2　阅读 ZIP 或 7z 时，使用反斜杠分隔路径的隐藏图片可能被当作正文页

相关源码　[ArchiveHandle.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ArchiveHandle.kt)、[ArchiveInstaller.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt)

**代码位置与原因**　`ArchiveHandle.kt` 的 `isImageEntry()` 只识别 `/`，安装器 `ArchiveInstaller.extractPages()` 另有一套扩展名筛选逻辑。

**触发过程与影响**　例如 `__MACOSX\._01.jpg` 可能进入页列表，导致额外页或解码失败。

**建议修复**　与 `ArchiveHandle.kt` 统一图片筛选，仅在判断时规范化分隔符，读取使用原始名称。

- [x] **验收 L01**　验证两种分隔符下的 __MACOSX、隐藏文件均被过滤，正常嵌套图片可读。

### L03 · P3　恢复缺少 `totalBytes` 的旧归档任务时，未知大小被读为 0 字节

相关源码　[ArchiveTask.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTask.kt)

**代码位置与原因**　`ArchiveTask.kt` 的 `ArchiveTaskCodec.fromJson()` 调用 `getLongValue`，缺失字段时得到 0，而模型用 -1 表示未知。

**触发过程与影响**　进度目前只判断是否大于 0，两者显示相同。需兼容旧任务并区分未知值与显式零值。

**建议修复**　`ArchiveTaskCodec.fromJson()` 对缺失字段使用模型的默认值。

- [x] **验收 L03**　旧 JSON 缺少 `totalBytes` 时读为 -1，显式 0 和正值保持原值，未知大小不显示虚假进度。

回归入口为 `ArchiveRecoveryTest`、`ArchiveInstallerTest`、`ArchiveTaskTest`。覆盖替换前、替换中、提交后强制终止及重复恢复。不得放宽 B01 的八位页名限制。

### M07 补充验收　任务读写失败与重试

以下用例在 `ArchiveTaskControllerTest` 中覆盖，仅涉及归档任务记录，不改变 L02 的页序规则。

- [x] 首次创建或恢复下载时保存失败，不发起网络请求。用户选择新下载替换失败任务时，先发布新记录，再清理旧 ZIP。
- [x] 下载中途保存失败时继续下载并提示，下次进度保存成功后清除警告。暂停时最终状态保存失败可手动重试。
- [x] 读取失败时阻止创建新归档任务，其他功能仍可用。Windows 文件锁用例验证旧记录字节不变，解除占用后重试可恢复原任务。格式损坏且已隔离的文件不阻止新建。
- [x] 取消状态写入失败仍尝试停止和清理。任务记录清理失败时保留重试入口，在清理成功前不覆盖记录。

本轮工作区新增 9 个测试，Core 74 项、Desktop 120 项全部通过。磁盘写入失败使用故障注入，未手动操作客户端或访问真实归档网站。

### 恢复决策与故障注入

从 `ArchiveRecoveryTest.prepare/advance/replace/verifyRestart` 复用临时目录。安装工作目录是画廊下的 `.eh-archive-<UUID>/`，内含 `new/`、`old/`、`transaction.json`。下载任务文件在配置目录，临时 ZIP 在其 `archive-tmp/` 下。两组文件生命周期不同。

| 数据库阶段 | 重启时应保留的结果 | 如何验证 |
|---|---|---|
| EXTRACTING | 原页未替换 | 制造半写入的暂存页，恢复后原页内容不变 |
| BACKING_UP、REPLACING、RESTORING | 完整旧画廊 | 分别在移动一个旧页、换入一个新页、恢复一半时中断。覆盖同名新旧页，比较文件内容 |
| ROLLED_BACK | 已恢复的旧页 | 再次恢复只清理遗留工作目录 |
| COMMITTED | 新页和已提交的库记录 | 损坏辅助任务文件不能撤销提交。旧版非页图片救援若发生冲突，保留事务供重试 |

- **H04** 在 COMMITTED 后向配置目录写入仅一个左花括号的任务文件，重开仓储并调用 `recoverArchiveInstall`。基线在 `clearCommittedTask` 解析失败，`pendingInstall()` 非空，启动只能重试或退出。修复后连续恢复两次，检查新页内容、任务文件隔离结果和空事务。另测可解析但路径非法、任务 ID 不同、目录外同名 ZIP。任务 ID 不同的有效记录必须原样保留。真正的读写权限错误要与格式错误分开处理。
- **B07 / M07** 在进度回调执行 `archiveTask = task.copy()` 后暂停后台读，点击取消。基线的 `cancelArchiveDownload` 修改 UI 副本，`launchArchiveTask` 的异常分支检查原对象，可能重新保存 PAUSED。让旧进度写入晚于取消或下一任务，验证 JSON、ZIP、UI 和重启状态。对照测试暂停应保留 ZIP。仅给 `save` 加锁无法阻止旧快照晚到，清除也要核对任务归属。检查 `cleanupArchiveTask` 与恢复路径使用一致的路径约束。
- **M12 / L01 / L03** 对流拷贝单测传入声明 5 字节、实际 6 字节的输入，断言超限部分未写入。若 ZIP 库先拒绝异常条目，单测仍需覆盖拷贝上限。另测 `__MACOSX\._01.jpg`、`dir/.hidden.png` 和正常嵌套图片。旧任务样本仅移除 `totalBytes` 字段，确保测试失败原因不来自其他必填字段。

## 数据库一致性与 Android 互通

定位于 `platform/SqliteRepositories.kt`、`importer/AndroidDbImporter.kt` 和 `AndroidDbExporter.kt`。H01、L04 应先于 M09 完成。H05 可独立修复。

### F03 · P2　连续导入 Android 数据库时，备份文件同名导致导入失败

相关源码　[AndroidDbImporter.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt) 和 [AndroidDbImporterTest.kt](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporterTest.kt)

**复现与原因**　将时钟固定在同一毫秒，向同一桌面库连续导入。旧实现只用毫秒时间戳命名，第二次执行 SQLite `VACUUM INTO` 遇到已有非空文件会报 `output file already exists`。预先放置同名空文件时，SQLite 会直接写入该文件。

**修复行为**　`backupBeforeImport()` 用 `Files.createFile` 独占创建原格式的 `ehviewer-backup-yyyyMMdd-HHmmss-SSS.db`。仅当文件已存在时在扩展名前依次追加 `-1`、`-2` 等序号，保留所有旧文件。备份失败时尝试清理本次新建的文件并抛出原异常，不开始导入。成功后 `backupPath` 返回实际备份路径，后续导入失败也保留已完成的备份。

- [x] **验收 F03**　`sameMillisecondImportsPreserveEveryPreImportSnapshot` 固定时间连续导入三次，逐份重开数据库核对各次导入前的数据。`existingEmptyFileIsNotUsedAndBackupFailureDoesNotStartImport` 验证已有空文件不变、归档恢复期间备份被拒绝时不残留占位文件且不写入导入数据。两项均在修复前失败、修复后通过。全量重跑 Core 90 项、Desktop 190 项全部通过，无跳过。

### H01 · P0　重新查询黑名单、过滤规则或快捷搜索后丢失 ID，导致删除无效或更新变成新增

相关源码　[SqliteRepositories.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt)

**代码位置与原因**　`SqliteRepositories.kt` 的 `BlackListRepo.add()`、`FilterRepo.upsert()`、`QuickSearchRepo.upsert()` 在取得自增 ID 前就将对象序列化到 `data`。`getAll()` 只读 `data`。

**触发过程与影响**　保存后刷新列表即可触发。新对象的 ID 为 null，`SettingsPane.kt` 的 `id?.let` 跳过删除，仓储再次保存时走 INSERT。

**建议修复**　黑名单、过滤规则、快捷搜索查询 SQL 主键并回填对象，兼容旧 JSON。

- [x] **验收 H01**　插入后立即查询及重启后均可按原 ID 更新、删除。已有重复行不自动删除。

### L04 · P1　导入 Android 快捷搜索时，仅评分或页数范围不同的搜索会被误判为同一条

相关源码　[AndroidDbImporter.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt)

**代码位置与原因**　`AndroidDbImporter.kt` 的 `quickSearchKey()` 只包含模式、分类、关键词和高级搜索标志。

**触发过程与影响**　相同关键词下的最低评分 3 星与 5 星会冲突。桌面优先可能跳过一条，修复 ID 回填后文件优先可能覆盖另一条。

**建议修复**　使用结构化匹配键，纳入评分和页数上下限。

- [x] **验收 L04**　仅一个条件不同的两条搜索在两种冲突策略下均应保留。

### M09 · P0　使用“文件优先”重复导入 Android 数据库时，过滤规则、黑名单和快捷搜索会重复新增

相关源码　[AndroidDbImporter.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbImporter.kt)

**代码位置与原因**　`AndroidDbImporter.kt` 的 `importFilters()` 和 `importBlackList()` 只在桌面优先时跳过冲突，文件优先没有复用已有 ID。`importQuickSearch()` 还受 H01 影响。

**触发过程与影响**　各插入一条再导出并导回，基线三类记录都从 1 条变成 2 条。先修 H01 和 L04，避免修好覆盖后误合并不同搜索。

**建议修复**　按过滤模式和文本、黑名单名称、快捷搜索匹配键复用已有 ID，同一批次及时更新索引。

- [x] **验收 M09**　相同文件连续导入两次，三类记录数量稳定，文件优先更新内容，桌面优先保留本地内容。

### H05 · P0　同一画廊有多页书签时，导出 Android 数据库会因主键冲突失败，原导出文件也已被删除

相关源码　[AndroidDbExporter.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/importer/AndroidDbExporter.kt)

**代码位置与原因**　`AndroidDbExporter.kt` 的 `export()` 先删除目标，`exportBookmarks()` 逐条插入。桌面以 `(gid, page)` 为主键，Android 的 `BOOKMARKS` 只允许每个 `GID` 一行。

**触发过程与影响**　同一 gid 写入第二页时触发 `SQLITE_CONSTRAINT_PRIMARYKEY`。设置页能捕获异常并提示失败，却无法恢复先前删除的文件。

**建议修复**　Android BOOKMARKS 仅允许每 gid 一条。建议导出最新书签，同时间按页码确定顺序，并提示合并数，保留桌面全部书签。先写同目录临时数据库，提交、关闭、校验后再安全替换。

- [x] **验收 H05**　验证多页导出可回读，写入或替换失败时原目标字节不变。

### M08 · P2　嵌套调用 `SqliteRepositories.inTransaction()` 时，内层提交使外层回滚无法撤销已写入数据

相关源码　[SqliteRepositories.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt)

**代码位置与原因**　`SqliteRepositories.kt` 第 114–126 行在同一连接上无条件 `commit()`，异常时直接调用 `rollback()`。

**触发过程与影响**　内层成功后让外层抛错，内层写入仍在。回滚本身失败还会遮蔽原异常。此场景已在构造测试中复现，未发现现有业务嵌套调用。

**建议修复**　如无嵌套需求，显式拒绝嵌套，确有需要时用保存点。保留原始异常并附加回滚异常。

- [x] **验收 M08**　验证外层失败后无内层写入残留，后续事务可用。

### L05 · P2　保存阅读进度时，本地库可能覆盖刚修改的标签或重新插入刚删除的画廊

相关源码　[SqliteRepositories.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt)

**代码位置与原因**　`SqliteRepositories.kt` 的 `LibraryRepo.updateProgress()` 分别调用 `get()` 和 `upsert()`，各自加锁，但两次操作之间允许其他写入。

**触发过程与影响**　若用户在读取后、写回前删除记录，旧对象会被重新插入。并发修改其他字段也可能被整行写回覆盖。

**建议修复**　在同一锁内完成读取、更新、写入，处理迟到的旧进度。

- [x] **验收 L05**　并发删除后记录不复活，其他字段不回退。旧时间的进度不能覆盖新进度，用户主动往前翻页仍可保存。

回归入口为 `SqliteRepositoriesTest`、`AndroidDbImporterTest`、`AndroidDbExporterTest`。使用临时库，保留旧记录缺 ID、重复导入及 Android 单书签主键样本。

### H01 最小复现

`BlackListRepo.add`、`FilterRepo.upsert` 和 `QuickSearchRepo.upsert` 先序列化对象再取自增 ID。现有 `historyFiltersAndBlackList`、`quickSearchCrud` 使用插入时的原对象删除，无法覆盖重新打开设置页的情况。可在 `SqliteRepositoriesTest` 的临时空库加入以下断言，再扩展到三种实体。

```kotlin
@Test
fun filterIdSurvivesReloadAndUpdate() {
    val (repos, file) = open()
    try {
        val id = repos.use {
            val inserted = Filter(0, "blocked")
            it.filters().upsert(inserted)
            requireNotNull(inserted.id)
        }
        SqliteRepositories(file).use {
            val filters = it.filters()
            val loaded = filters.getAll().single()
            assertEquals(id, requireNotNull(loaded.id)) // 基线在这里读到 null
            loaded.enable = false
            filters.upsert(loaded)
            val updated = filters.getAll().single()
            assertEquals(id, requireNotNull(updated.id))
            assertFalse(requireNotNull(updated.enable))
            filters.delete(id)
            assertTrue(filters.getAll().isEmpty())
        }
    } finally {
        Files.deleteIfExists(file)
    }
}
```

旧库用例应直接准备 SQL id 非空、data 缺 id 或含过期 id 的行。新建按 ID 读取的查询辅助方法时，保留其他表只查 data 的列序。设置页使用 `id?.let`，验收要刷新列表确认确实删除，不能只检查点击时无异常。

### 导入导出测试数据

| 编号 | 输入与动作 | 需要检查的结果 |
|---|---|---|
| L04 | 在 `AndroidDbImporterTest.createAndroidDb` 中加入 mode、category、keyword、advanceSearch 相同的行，分别只改 minRating、pageFrom、pageTo | 三组差异均能区分。不要仅用名称或字符串拼接代替结构化条件 |
| M09 | 桌面已有禁用规则和旧黑名单原因，文件中相同键改为启用和新原因，快捷搜索相同条件但名称更新。分别在两份初始库运行 FILE_WINS、DESKTOP_WINS，各重复两次 | 核对每类记录的条数、ID 和具体字段。文件优先保留原 ID 并更新内容，桌面优先不改原内容。再测文件内部同键重复 |
| H05 | gid 55 的第 3、9 页分别设 time 200 和 100，另加一条其他 gid。目标预放可读取的旧导出库 | 建议保留第 3 页，导出共两行。现有查询按时间倒序，直接 INSERT OR REPLACE 会让旧书签最后覆盖新书签。模拟写入中断和 Windows 目标占用，比较旧库完整字节并重开查询 |
| M08 | 外层插入 A，内层插入 B，外层抛错 | 外层回滚后 A、B 均不存在。若禁止嵌套则在内层写入前拒绝。保留原异常并验证连接后续可写 |
| L05 | 进度读取后安排同 gid 删除或标签更新，并提交一次更早时间的进度 | 最终结果应符合串行执行，删除不复活，标签不丢失，旧进度不覆盖新进度 |

导出失败当前由 `SettingsPane` 捕获。H05 的关键检查是旧目标能否恢复。临时库关闭前不要发布，失败清理只针对本次创建的文件。

## 安全重下与分辨率

定位于 `MainViewModel.kt` 的本地库批量重下、下载列表 `redownload`、`completeLibraryDownloads` 和下载结果同步逻辑。

### B06 · P0　切换原图与普通档重新下载时，客户端会先删画廊文件，可能误删用户文件或混入旧分辨率页面

相关源码　[MainViewModel.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt)

**代码位置与原因**　`MainViewModel.kt` 的 `redownloadLibraryItemsReverse()` 和 `redownload()` 都在停止旧任务前遍历删除普通文件，未检查 `child.delete()` 的结果。

**触发过程与影响**　用户笔记或自存图片也会被删。若旧页被 Windows 占用而删除失败，下载器可能把残留页当作已完成而跳过。新下载中断还可能导致原画廊不完整。

**建议修复**　两个入口统一停止并等待同 gid 旧写入结束。新页下载到独立目录，完整校验后再可恢复地替换，只操作程序管理的页文件。禁止遍历删除目录下全部普通文件。

- [x] **验收 B06**　两个入口都要覆盖文件占用、断网、取消、空间不足和替换中强杀。失败可恢复旧画廊，成功无旧页混入，用户图片、笔记及阅读进度保留。

### B10 · P1　按默认分辨率补下载缺页时，任务刚入队就把整个画廊标成了本次下载的档位

相关源码　[MainViewModel.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt)、[DownloadEngine.java](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java)

**代码位置与原因**　`MainViewModel.kt` 的 `completeLibraryDownloads()` 入队后立即改写 `LibraryItem.imageMode`，`DownloadEngine` 又用任务档位记录和恢复下载。

**触发过程与影响**　已有 99 页原图，仅缺 1 页，默认档位为普通图。即使补全失败，整本也可能显示为普通图，导致下次反向重下选择错误。

**建议修复**　分离请求档位与已落盘状态，保持按默认档位补缺页的行为。完成后依据实际结果更新，混合或无法确认时不得声称全本同档。

- [x] **验收 B10**　测试 99 页原图补 1 页普通图、同档补全、失败及重启，验证下载列表、本地库和下次重下方向一致。

补充跨模块集成测试。保留 B03 对损坏页重新下载、有效页跳过及单页安全发布的保证。

### 两条入口共用一套文件样本

在临时画廊放置可区分内容的 `00000001.jpg`、`00000002.png`、`.ehviewer`、用户的 `1.jpg`、`notes.txt` 和子目录，记录每个文件的内容。通过假下载返回与旧页不同的图片，至少一页改变扩展名。

- **B06** 同时检查 `redownloadLibraryItemsReverse`（约 2839 行）和 `redownload`（约 3253 行）。当前两个入口都在 `engine.delete` 前调用 `child.delete()` 且忽略返回值。让旧请求在新任务入队后返回，或让 Windows 独占第二页，验证不会跳过残留旧页后宣告成功。成功后同页只应有一种有效扩展名，用户文件逐字节不变。失败时检查实际旧页仍可阅读。
- **B10** 跟踪 `completeLibraryDownloads` → `DownloadEngine.enqueue/startTask` → `MainViewModel` 同步下载结果到本地库。引擎还用 `isOriginTask` 恢复下载档位，直接把任务字段改成未知会影响续传。先构造 3 页样本，第 1、3 页原图，第 2 页缺失，默认普通档。检查入队、失败、重启、成功四个时点。未知来源可保守显示未知，已有页不可因补全被清掉。
- 如复用归档替换代码，注意 `archive_install` 是单槽记录，普通重下与归档不能覆盖彼此的恢复记录。普通任务结束也不能误清另一归档的任务 JSON 或 ZIP。

### 第 4 批修复结果

- 两个入口都调用 `DownloadEngine.redownload`。在引擎锁内暂停旧任务并入队，单个画廊工作线程等旧页线程全部退出后才处理新任务。待处理和下载中的同一 gid 不重复入队。重启时从下载记录的 `replacePages` 恢复重下意图。
- 重下在目标画廊下的 `.eh-redownload-<UUID>/new` 中重新取图，跳过阅读缓存，不接受另一档的回退链接。单页发布前解码校验，整批核对页数、连续编号和完整性。只替换当前页数范围内的八位页名，保留其他文件、子目录、`.ehviewer` 和阅读进度。暂停或失败后清理暂存页，再继续时从头重下。
- 重下和归档共用 `archive_install` 单槽，槽位已占用时后来的安装失败，可稍后重试。备份与恢复共用同一套流程，只有归档提交清理会处理任务 JSON 和 ZIP。重下的任务完成、本地库档位及 COMMITTED 标记在同一 SQLite 事务中提交。提交前中断回滚，提交后中断保留新页。
- `requestedImageMode` 记录请求档位，旧数据缺失该字段时沿用原恢复规则。`imageMode` 记录本地档位。补全跳过已有页，只有新页成功写入才合并实际来源档位。不同档或已有页来源不明时显示“混合或未确认”，重下默认统一为原图。若旧页全缺，从首张新页重新判断。阅读器新缓存按实际返回的档位写入。

新增 14 个测试。Core 81 项和 Desktop 134 项全部通过。使用真实 SQLite、Windows 文件占用和独立 JVM 强杀验证，网络与磁盘写满使用替身或故障注入，未手动操作客户端或连接真实站点。

### B10 补充修复 · 补全页发布与暂停、删除、重新入队并发

修复前，普通图已经移入正式目录，若此时删除任务或暂停后重新入队，迟到的档位回调会因旧任务失效而被丢弃。本地库仍显示全本原图，下一轮又会跳过已经写好的页面。只给事后回调增加 `isCurrent` 检查还会漏记暂停前已发布的页面。

`PageImages.publish` 在锁外解码、校验并写入临时文件。`DownloadEngine` 在同一把引擎锁内检查 `isCurrent(attempt)`、移动文件并更新档位。取消先执行则放弃临时页，移动先执行则在允许暂停、删除或重新入队前记下实际档位。重下仍在整本替换提交时更新档位。此锁只协调进程内并发，不提供普通补全页与数据库之间的崩溃恢复。

- [x] **补充验收 B10**　`RedownloadTest` 新增 4 项，覆盖最后一次取消检查后、移动前暂停，以及移动后暂停、删除、重新入队。删除和重新入队在修复前均复现档位错误。补充后 Core 81 项、Desktop 138 项全部通过。

## 数据目录与持久化

### F02 · P1　设置页切换下载目录后，已创建的下载引擎仍会向旧目录写入，安全重下可能替换旧画廊

相关源码　[SettingsPane.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt)、[DesktopPlatform.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/DesktopPlatform.kt)、[DesktopDownloads.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDownloads.kt)、[DownloadEngine.java](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java)、[ArchiveInstaller.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveInstaller.kt)

**代码位置与原因**　`DesktopDownloads.get()` 创建进程级引擎，`mStorage` 和 `pageReplacement(root, repos)` 分别保存创建时的 Storage 和根路径。设置页调用 `updateDownloadDirectory()` 会替换平台的 Storage。读取器和本地库随后使用新目录，但原引擎的目标和校验根仍同时指向旧目录，校验可能通过。仅动态更新校验根又会使新根和旧目标不匹配。H06 处理配置持久化，F02 处理同一进程的实际读写。

**建议修复**　普通下载、补全、重下和 Spider 元数据在每轮任务中使用同一份目录配置。切换与入队、恢复互斥，等待中、运行中、旧写入未退出或替换尚未恢复时阻止切换并说明原因。明确暂停任务的恢复规则，切换成功后刷新目录扫描与分辨率缓存。保留目录边界和链接检查。

- [x] **验收 F02**　先在目录 A 初始化引擎，再通过设置切换到 B，保持进程运行。验证普通下载、补全、两个重下入口及阅读、扫描均使用 B，A 中同 gid 的文件逐字节不变。覆盖切换与旧写入、暂停恢复及入队并发，重启后仍使用 B。

### B05 · P1　迁移数据目录中断后重试，客户端会把半成品当成完整库，漏掉 Cookie、设置或标签

相关源码　[DesktopDataDirectoryMigration.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDataDirectoryMigration.kt)

**代码位置与原因**　`DesktopDataDirectoryMigration.kt` 的 `switchDesktopDataDirectory()` 先备份 `ehviewer.db`，再复制其他数据。重试发现目标数据库存在即进入复用分支。

**触发过程与影响**　在复制 Cookie 时中断，再次选择同一目标即可触发。另有暂停的归档任务时，当前复制列表未包含任务 JSON 和临时 ZIP，切换后无法从新目录续传。

**建议修复**　`DesktopDataDirectoryMigration.kt` 区分未完成迁移和用户已有库。用暂存及完成标记，校验数据库、Cookie、设置、标签后再切换。对暂停归档建议先阻止切换并说明原因，或完整迁移任务与 ZIP 并重定位路径。

- [x] **验收 B05**　逐步注入失败后重试，验证源目录可用、目标数据齐全，已有目标库不被覆盖，暂停任务不丢失。

### H06 · P1　保留当前数据目录并更改下载路径后，再保存其他设置可能把下载路径改回旧值

相关源码　[DesktopDataDirectoryMigration.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDataDirectoryMigration.kt)、[PropertiesKeyValueStore.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/PropertiesKeyValueStore.kt)

**代码位置与原因**　`DesktopDataDirectoryMigration.kt` 的 `writeDownloadLocation()` 直接修改 `settings.properties`，运行中的 `PropertiesKeyValueStore` 仍持有旧值。

**触发过程与影响**　在应用数据目录对话框重新选择当前目录，把下载位置从 A 改为 B，重启之前再保存另一项设置。`persist()` 整体写回内存配置，重启后下载位置又变成 A。

**建议修复**　同一数据目录通过运行中的设置存储写入，保持重启生效约定。

- [x] **验收 H06**　修改下载路径后再修改其他设置，重启确认两项均生效，当前任务未中途换目录。

### M06 · P1　保存设置或画廊元数据时异常退出，可能截断 `settings.properties` 或 `.ehviewer`

相关源码　[PropertiesKeyValueStore.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/PropertiesKeyValueStore.kt)、[SpiderInfo.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderInfo.java)

**代码位置与原因**　`PropertiesKeyValueStore.persist()` 和 `SpiderInfo.writeNewSpiderInfoToLocal()` 直接打开正式文件覆写，打开后旧内容已被截断。

**触发过程与影响**　磁盘写满、客户端被终止或 `SpiderInfo.write()` 遇到空 token 时，可能只剩部分内容，导致设置、阅读进度或页面 Token 丢失。

**建议修复**　`PropertiesKeyValueStore.kt` 和 `SpiderInfo.java` 写前校验，使用唯一临时文件，关闭成功后安全替换，写入异常不能被吞掉后继续发布。

- [x] **验收 M06（设置）**　模拟写入、关闭、替换失败和强杀，确认旧文件可读，内存不保留失败值。
- [x] **验收 M06（画廊元数据）**　第 6 批处理 `.ehviewer`，模拟空 token、写入失败和强杀，旧文件仍能完整读取。

### 第 5 批修复结果

- **M06 设置部分**　`settings.properties` 和 `data-dir.txt` 使用同目录唯一临时文件，关闭后原子替换。文件系统不支持原子替换时返回失败。设置存储在发布成功后才更新内存。常规异常清理临时文件，强杀可能留下未发布的临时文件。
- **H06**　应用数据目录对话框选择当前目录时通过运行中的设置存储保存下载路径，重启后生效。指针写入失败时尝试恢复旧设置，其他设置继续持久化。
- **F02**　设置页直接选择下载目录时立即生效，不搬迁原文件。平台复用已有下载引擎，在队列锁内一起切换 Storage 和重下根目录。Spider 元数据的读取与写入使用同一份 Storage。清空阅读会话、扫描和分辨率缓存并刷新界面。运行、排队、暂停、旧写入未退出、仍有归档记录或替换未恢复时拒绝实时切换。
- **B05**　迁移前阻止未清理的归档任务，迁移中禁止创建新归档。先在目标的唯一暂存目录校验 SQLite、Cookie、设置和标签，成功后发布为 `.ehviewer-migration`。按 Cookie、设置、标签、主库的顺序发布，最后更新指针。重试核对来源与文件冲突后继续发布。未标记的已有数据库仅校验复用，下载路径按用户选择更新。准备阶段强杀可能留下未发布的 `.ehviewer-copy-*` 目录，重试不会把它当成数据库。

新增 13 项自动化测试。Core 81 项、Desktop 151 项通过，无失败或跳过。覆盖九个迁移中断点、Windows 文件占用、独立 JVM 写设置时强杀、在同一引擎切换目录以及入队并发。使用临时目录、真实 SQLite 和替代网络请求，未手动操作客户端或访问真实站点。

### H02 · P1　续传画廊时，`SpiderQueen` 只读 `.ehviewer` 文件头，可能用不完整的页面 Token 表覆盖原记录

相关源码　[SpiderQueen.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderQueen.java)、[SpiderInfo.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderInfo.java)

**代码位置与原因**　`SpiderQueen.getSpiderInfoLocked()` 调用 `SpiderInfo.getSpiderInfo(GalleryInfo)`，后者使用 `readHeader()`，因此内存中的 `pTokenMap` 为空。

**触发过程与影响**　`setDetail()` 仅合并预览页的 Token 就调用 `persistLocked()`，原有其他页的 Token 可能丢失，后续补页需重新请求网络。已下载图片本身不受影响。

**建议修复**　`SpiderInfo.getSpiderInfo(GalleryInfo)` 为下载读取完整 Token，扫描仍可只读头。

- [x] **验收 H02**　预置多页 Token 后加载、合并部分预览、保存并重开，未覆盖的 Token 仍在，不重复请求已有页 Token。

### M05 · P1　画廊标题含控制字符、末尾句点或过长时，Windows 可能无法创建下载目录

相关源码　[SpiderDen.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderDen.java)

**代码位置与原因**　`SpiderDen.sanitizeFilename()` 只替换部分保留字符并执行 `trim()`，没有处理内部控制字符、尾点或过长的目录名。

**触发过程与影响**　使用这类标题首次下载时，路径可能无效或与预期目录名不同。清洗规则改变后还需确保旧下载目录可定位。

**建议修复**　`SpiderDen.java` 处理控制字符、尾点和长度，保留 gid，优先沿用已记录的合法目录名。

- [x] **验收 M05**　验证长标题、特殊字符和既有目录均可继续下载。

目录与设置回归入口为 `DesktopDataDirectoryMigrationTest`、`DownloadDirectorySwitchTest` 和 `PropertiesKeyValueStoreTest`。画廊元数据与文件名回归入口为 `SpiderInfoTest`、`SpiderDenTest`。

### 迁移中断与写盘测试

| 编号 | 最小操作序列 | 易漏边界 |
|---|---|---|
| F02 | A、B 各放同 gid 不同内容的样本，在 A 创建引擎后切到 B，复用运行中的下载服务 | 同时核对两边的文件及元数据。只断言重下没有抛异常会漏掉误写 A 的情况 |
| B05 | 在临时源目录准备库、Cookie、设置、标签。让 `backupTo` 成功后在复制 Cookie 时失败，修复故障再向同一目标迁移 | 基线只判断 `ehviewer.db` 存在，第二次直接复用半成品。校验目录指针只在完整成功后更新。无迁移标记的已有库不得按半成品删除。暂停下载与 `pendingInstall()` 是两种状态 |
| H06 | 调用三参数 `switchDesktopDataDirectory`，target 为当前目录，下载路径 A 改 B。用运行中的 `settings()` 写入无关设置，再重新打开文件 | 仅检查刚修改后的磁盘值会漏报。直接调用 `updateDownloadDirectory` 还会立即换掉 storage，需核对运行任务行为 |
| M06 | 使用有效旧文件，分别在写入、关闭、替换阶段注入异常，再重开解析 | `SpiderInfo.write(OutputStream)` 修复前在内部捕获 IOException，外层必须能知道写入失败。空 token 应在打开输出流前处理 |
| H02 | 用项目已有合法 Token 样本写入至少两页，重建 Queen，调用 `setDetail` 只提供一页预览，再用 `SpiderInfo.read` 检查另一页 | `getSpiderInfo(GalleryInfo)` 修复前走 `readHeader`，不要误改 `GalleryDetail` 重载或扩大扫描开销 |
| M05 | 用内部控制字符、结尾多个点、长中文及 emoji 标题创建目录，再用旧 dirname 映射打开已下载画廊 | 保留 gid 前缀和完整字符，为页名与临时目录预留路径空间。已有合法映射不得因标题变化而失效 |

## 网络请求与界面状态

### M03 · P1　图片候选地址全部失败后，`SpiderQueen` 取得 API 换源参数却没有发起下一次请求

相关源码　[SpiderQueen.java](core/src/main/java/com/hippo/ehviewer/spider/SpiderQueen.java)

**代码位置与原因**　`SpiderQueen.fetchPageBytes()` 的网页换源分支已有 `continue`，但 API 分支在追加 `nl` 后直接 `break`。`tryCandidates()` 只记录候选异常，外层 `lastError` 从未赋值。

**触发过程与影响**　仅 API 返回 `skipHathKey` 时，页面本可换源重试却直接失败，调用者还可能只收到通用解析错误。

**建议修复**　`SpiderQueen.fetchPageBytes` 对 API 返回的有效换源键继续有限重试，避免重复追加参数，保留真实异常和取消语义。

- [x] **验收 M03**　验证网页换源、仅 API 换源、全部失败与取消四条路径。

### 第 6 批修复结果

- **M06 画廊元数据**　`SpiderInfo` 写入前校验文件头，写入与关闭异常向调用方传递。桌面端使用同目录唯一临时文件，成功关闭后原子替换 `.ehviewer`。无法读取、无法识别或属于其他画廊的文件保留原样。强杀可能留下未发布的临时文件，读取时只认正式文件。
- **H02**　下载和续传加载完整页 Token，读取进度仍使用 `readHeader`。同一进程中，阅读进度和下载元数据按 gid 加锁合并。每个 SpiderQueen 只覆盖自己更新的页，保留磁盘上的最新进度和其他页 Token。未变化的元数据不再随每张图片重复写盘。已被旧版本清掉的 Token 仍需联网补取。
- **M05**　生成目录名时处理控制字符、保留设备名、尾点和空格，按 Unicode 码点截断，保留 gid。新名称最多 120 个 UTF-16 单元和 255 个 UTF-8 字节，按下载根路径长度给暂存和重下预留空间。合法的历史映射继续使用，明显不合法的旧 gid 前缀目录名在下载时修正，不搬迁已有文件。
- **M03**　网页和 API 返回的换源键共用去重集合。每次从原始页面 URL 生成单个编码后的 `nl` 参数，每次取图最多请求三轮页面。候选全部失败时保留最近的真实异常，取消和 509 退出换源流程，509 仍由下载层退避处理。

新增 13 项测试。Core 88 项、Desktop 157 项全部通过，无跳过。验证了多会话交错写入、Windows 文件占用、独立 JVM 强杀、长目录名和换源边界。网络路径使用 PageFetcher 替身，未访问真实站点或手动操作客户端。

### 第 6 批补充修复 · 元数据目录不可用与旧会话页数回退

- [x] **M06 目录不可用时保留待写入的 Token**。模拟画廊目录暂时不可用，修复前写入会抛出空指针异常。现在 `SpiderInfo.writeNewSpiderInfoToLocal()` 获取不到目录或元数据文件引用时抛出 `IOException`，由 `SpiderQueen.persistLocked()` 捕获并保留待写状态。目录恢复后，下次持久化会重新写入。回归用例为 `SpiderQueenConcurrencyTest.missingGalleryDirectoryReportsFailureAndRetriesPendingTokens`。
- [x] **H02 旧会话写回时保留新增页**。新会话把画廊从 2 页扩到 3 页并保存第 3 页阅读进度，旧会话随后更新第 2 页 Token。修复前页数回退到 2，第 3 页 Token 被过滤。现在在画廊锁内核对磁盘记录的 gid 和 token，匹配后取内存与磁盘页数的较大值，保留全部 3 页 Token 和最新阅读进度。若同一画廊实际缩页，`.ehviewer` 可能保留历史较大页数。回归用例为 `SpiderQueenConcurrencyTest.olderSessionPreservesAddedPagesTokensAndProgress`。

以上 2 项用例均在修复前复现问题。修复后全量重跑，Core 90 项、Desktop 157 项全部通过，无跳过。

### B08 · P1　快速切换搜索或画廊详情时，较晚返回的旧请求可能覆盖当前页面或混入旧分页

相关源码　[MainViewModel.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/MainViewModel.kt)

**代码位置与原因**　`MainViewModel.kt` 的 `loadList()` 和 `openDetail()` 分别启动请求，网络结果写回时未核对当前请求。`currentDetailGid` 只保护了部分本地查询。

**触发过程与影响**　先请求 A 再请求 B，B 成功后 A 才返回。A 的内容、错误或分页链接可能写入 B 的界面。

**建议修复**　`MainViewModel.loadList/openDetail` 分别管理请求序号和取消，分页绑定当前查询。

- [x] **验收 B08**　令 A 晚于 B 成功或失败，验证 B 的内容、加载状态、错误及下一页链接都不被 A 覆盖。

### B09 · P1　手动保存无效 Cookie 后，设置页仍显示已登录，重启后也可能保留错误状态

相关源码　[SettingsPane.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt)

**代码位置与原因**　`SettingsPane.kt` 在调用 `EhEngine.getFavorites()` 验证凭证之前就执行 `CoreSettings.setLogin(true)` 并更新 `loggedIn`。

**触发过程与影响**　认证失败分支只修改提示信息。明确拒绝凭证与暂时网络超时需分开处理，退出后迟到的验证结果也不应恢复登录。

**建议修复**　`SettingsPane.kt` 区分已保存、待验证、已登录和认证失效。

- [x] **验收 B09**　确认成功后再持久化登录状态。验证无效凭证、超时、成功、退出后旧回调迟到及重启，网络失败不清除有效凭证。

### 第 7 批修复结果

- **L05 本地库进度**　`MainViewModel.saveReaderProgress()` 在派发后台任务前记录翻页时间，同一毫秒内连续翻页也有先后顺序。`SqliteRepositories` 用单条带时间条件的 `UPDATE` 只修改 JSON 中的页码和阅读时间。标签设置、重命名和移除也只更新标签字段，已删除的 gid 不会被写回。用真实 SQLite 并发执行进度更新、改标签和删除，并验证乱序写入。
- **B08 列表与详情**　[LatestRequest.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LatestRequest.kt) 取消旧任务，在 Swing 线程按请求序号发布结果。搜索、云端收藏、本地收藏和历史共用列表序号。切换查询立即清空旧分页链接，加载中忽略重复追加。详情的网络和本地查询分别取消，返回时失效，同 gid 重开也有新序号。评论、评分和收藏回调写详情前也检查所属请求。
- **B09 登录验证**　[DesktopLogin.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/DesktopLogin.kt) 使用隔离的 Cookie 存储验证手动输入，表单登录也隔离响应。只有当前请求成功且两项必要凭证齐全，才在同一 SQLite 事务中更新三个域名和验证标记。超时保留原账号，站点明确拒绝当前凭证时撤销登录标记，验证其他账号失败不影响原账号。清除 Cookie 会使未完成的验证失效。
- **旧版升级**　`SqliteCookieStore` 为旧表增加默认值为 0 的 `verified` 列。`DesktopBootstrap` 仅在两项必要凭证都已验证时恢复登录。旧 Cookie 保留，首次升级后可在设置的账号区域点击“验证已保存的 Cookie”，无需重新粘贴。

新增 10 项自动化测试，全量重跑 Core 90 项、Desktop 167 项全部通过，无跳过。使用真实 SQLite、Swing 调度、阻塞点及假凭证。重启通过关闭并重开数据库验证，未连接真实站点或手动操作客户端。

### 第 7 批补充修复 · 登录凭证、订阅与标签显示

- [x] **B09 同账号保留 igneous**　`SqliteCookieStore.loginCandidate()` 以 `ipb_member_id` 匹配账号。未提供 `igneous` 时，验证和保存都优先复用同账号的里站值，其次使用表站值。明确提供新值时使用新值。切换账号不继承旧值，验证成功后清除未提供的旧凭证。两项新增测试在修复前均复现丢失问题。
- [x] **B08 订阅页请求隔离**　[WatchedController.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/WatchedController.kt) 用独立的 `LatestRequest` 管理首屏与分页，发起时捕获链接，分页失败保留列表和重试链接。离开订阅页取消读取，标签增删改可在后台完成，迟到回调不能切换路由、刷新其他页面或覆盖新提示。返回详情的上一级时保留已加载的订阅列表，需要更新时重新加载。
- [x] **L05 标签与进度分别更新**　[LibraryUpdates.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/LibraryUpdates.kt) 在当前条目的浅拷贝上只改页码和时间。设置、批量修改、重命名和移除标签时，串行完成写入并同步更新列表与详情，不因标签编辑重新扫描文件。较早开始的详情查询不能覆盖已更新的条目。

补充 8 项自动化测试。全量重跑 Core 90 项、Desktop 175 项全部通过，无跳过。使用临时 SQLite、假凭证和可控制返回时机的订阅请求，未访问真实站点或手动操作客户端。

### 第 7 批第二次补充修复 · 订阅重试、进度合并与下载标签事务

- [x] **B08 订阅首屏失败后返回重试**　`WatchedController` 仅在首屏标签和画廊均加载成功、站点未报告错误且没有待完成编辑时清除 `needsRefresh`。标签加载失败时仍展示已取得的画廊并提示错误。返回订阅页时重试，成功后再次返回保留列表。分页失败仍保留原链接，允许手动重试。
- [x] **B08 并发编辑订阅标签只刷新一次**　最后一个请求结束后统一刷新，提示只取当前访问中最后发起的编辑。第三次补充修复将编辑计数扩展到跨页面访问，详见下文。
- [x] **L05 本地库刷新不回退进度**　`refreshLibrary()` 在 Swing 线程发布数据库快照前调用 `mergeLibrarySnapshot()`。同 gid 比较快照、列表和详情的 `lastReadTime`，按最新时间保留页码和时间，允许用户回看前面的页。仍以快照中的条目为准，不重新加入已删除的画廊。标签编辑与进度分别合并。
- [x] **L05 下载标签重命名和删除原子提交**　[DownloadEngine.replaceLabel](core/src/main/java/com/hippo/ehviewer/spider/DownloadEngine.java) 先获取引擎锁，再调用 [SqliteRepositories](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteRepositories.kt) 的 `DownloadRepo.replaceLabel()`。在单个事务内检查重名并更新 `download_labels`、`downloads`、`library`。删除标签时将引用改为默认分组。提交成功后才修改内存任务并通知一次。禁止在仓储事务内反向获取引擎锁。此事务范围仅覆盖下载标签重命名与删除，不包含远端订阅编辑。

新增 7 项测试。两个订阅用例在修复前分别复现返回未重试、编辑未全部结束就提前刷新。两个进度用例覆盖列表、详情和数据库的时间顺序、标签以及已删除条目。三个下载标签用例用真实 SQLite 和阻塞中的下载任务验证重名拒绝、最终删除语句失败回滚、通知次数、下载继续写入及数据库重开。全量重跑 Core 90 项、Desktop 182 项全部通过，无跳过。网络使用替身，未连接真实站点或手动操作客户端。

### 第 7 批第三次补充修复 · 本地库刷新、移除与跨页面订阅编辑

- [x] **L05 本地库刷新隔离**　`MainViewModel.refreshLibrary()` 通过独立的 `LatestRequest` 在发起时作废上一轮请求。只有最新结果可更新列表、详情、标签、错误及加载状态。文件扫描是该请求的子任务，下一轮刷新会取消它。扫描进度、缓存和档位写回也检查请求序号。相同阅读时间戳仍保留数据库快照的页码。
- [x] **L05 移除与已完成下载同步互斥**　原流程先删本地库记录，再删下载任务，两步之间的同步可能重新插入库记录。`DownloadEngine.removeFromLibrary()` 先持有引擎锁，再调用 `deleteWithLibrary()`，按 gid 在同一 SQLite 事务中删除两条记录。提交后才移除内存任务、取消活跃下载并通知界面。`SqliteRepositories.syncFinishedDownloadsToLibrary()` 从读取已完成任务到写入本地库都持有同一仓储事务锁。普通 `DownloadEngine.delete()` 仍只删除下载任务。选择同时删除文件时，文件操作仍先于数据库事务，数据库回滚无法还原已删除文件。
- [x] **B08 订阅编辑跨页面管理**　`WatchedController` 跨页面保留未完成编辑数，访问序号仅隔离提示。编辑期间返回或手动刷新不会提前发起读取。每个请求在成功、失败或取消时都释放计数。最后一个请求结束时，若订阅页可见则合并刷新一次，否则等下次进入。旧提示不会覆盖本次访问的操作结果。

新增 6 项自动化测试。1 项覆盖本地库旧请求迟到成功或失败及扫描取消，3 项覆盖同步与移除交错、数据库重开、事务失败后活跃任务继续下载及普通删除语义，2 项覆盖跨页面编辑结束顺序和取消。两个跨页面测试修复前均失败。使用真实 SQLite、Swing 调度和模拟网络，未手动运行客户端。

全量重跑 Core 90 项、Desktop 188 项全部通过，无跳过。首次全量运行中，`AndroidDbImporterTest.quickSearchRatingAndBothPageBoundsDistinguishSearches` 连续导入时遇到 SQLite 备份目标已存在。后续已用固定时钟复现并修复，详见 F03。

### M01 · P1　长时间浏览画廊时缩略图缓存持续增长，图片加载失败后列表仍一直显示加载动画

相关源码　[Thumbnails.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/Thumbnails.kt)、[ThumbnailCache.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailCache.kt)、[SettingsPane.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/SettingsPane.kt)

**代码位置与原因**　`Thumbnails.kt` 的 `ThumbnailLoader.memory` 无淘汰上限。`load()` 捕获所有异常并向共享请求返回 null，`Thumbnail()` 用同一 null 表示加载中和失败。

**触发过程与影响**　首个加载组件退出可能影响其他等待同一 URL 的组件。`writeCache()` 写入或移动失败时还可能遗留临时文件。

**建议修复**　`Thumbnails.kt` 按位图字节预算淘汰，隔离共享请求和单个调用者取消，提供失败与重试状态，清理临时文件。

- [x] **验收 M01**　大量不同 URL 的位图缓存受限，同 URL 首个组件退出不影响其他组件，加载失败停止转圈并可重试。

### 第 8 批修复结果

- **内存预算**　`ThumbnailMemory` 按最近访问顺序淘汰位图，用 Skia 的 `rowBytes × height` 计算像素字节数。默认预算 64 MiB，单图超过预算仍可显示，但不计入驻留缓存。淘汰只释放缓存引用，避免关闭可见组件仍在使用的位图。预算不包含可见组件、正在解码的图片和其他进程内存。
- **请求共享与取消**　`ThumbnailCache` 独立管理同 URL 的请求，最多并发加载 6 个不同 URL。一个组件退出仅减少等待者数量，最后一个等待者退出时取消排队任务或 OkHttp 请求。失败后所有等待者均可重试。
- **显示与重试**　`rememberThumbnail()` 区分加载、成功、失败。失败显示“重试”，同一网格位置切换 URL 时立即重置状态，旧响应不会覆盖新图片。空 URL 保留占位背景。
- **磁盘与清空**　继续使用原有 URL 摘要文件名。损坏的磁盘图片会被删除并重新下载。写入或移动失败时在 `finally` 中清理临时文件，已解码图片仍可显示。清空时只处理受管的图片和临时文件，并隔离旧请求，防止清空后的迟到响应重新填充缓存。设置页在后台统计磁盘占用，清空失败会明确提示。

新增 11 项自动化测试。[ThumbnailCacheTest](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailCacheTest.kt) 覆盖 2,000 个不同 URL 的真实 Skia 位图、淘汰顺序、并发上限、共享请求、取消、清空竞态、损坏文件、写入和移动失败。[ThumbnailStateTest](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailStateTest.kt) 用 Compose 运行时验证同一组件切换 URL、迟到结果和重试。全量重跑 Core 90 项、Desktop 201 项全部通过，无跳过。通过 OkHttp 拦截器模拟网络响应，未连接真实站点或手动滚动客户端测量进程内存。

#### 第 8 批补充优化 · 缩略图磁盘预算与临时文件清理

- **磁盘预算**　[ThumbnailDiskIndex.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailDiskIndex.kt) 统计文件名为 64 位小写十六进制摘要的 `.img` 文件。超过 512 MiB 后，后台按最久未使用优先的顺序清理，目标为预算的 90%（460.8 MiB）。清理异步执行，文件被占用或并发更新时可能暂时超出预算。单张下载图片超过预算时只跳过落盘，仍可显示。
- **维护时机**　首次访问时后台核对目录，此后间隔一小时再有访问时复查。平时写入增量更新索引，磁盘命中刷新修改时间，内存命中只更新进程内访问顺序。删除前在磁盘互斥锁内复核索引条目、文件大小、修改时间和可用的文件标识，跳过刚命中或已替换的文件。
- **临时文件**　自动清理仅处理缓存目录直属、名称匹配 `thumb-[0-9]+\.tmp` 且超过 24 小时的普通文件。写入与清理共用锁，Windows 占用导致删除失败时留待下次扫描。设置页统计包含受管临时文件，图片预算不含临时文件。
- **手动清空**　取消后台维护，清除索引、内存、受管图片及所有年龄的受管临时文件。已在途请求仍可能占用 6 个加载名额中的一部分，迟到响应不能回填缓存。64 MiB 驻留位图预算不变。
- **补充回归**　[ThumbnailCacheTest](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailCacheTest.kt) 新增 4 项，覆盖小预算下的淘汰顺序、重新打开缓存、超大图片、临时文件年龄与归属、Windows 占用解除后重试。[ThumbnailDiskIndexTest](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/ui/ThumbnailDiskIndexTest.kt) 新增 2 项，在淘汰候选排序后暂停维护，验证同毫秒命中、文件替换和清空后同名重写均不会被旧任务误删。

补充优化后全量重跑 Core 90 项、Desktop 207 项，共 297 项全部通过，无跳过。

使用可控制响应顺序的假请求，结合 `SpiderQueenTest` 和界面状态测试。保留 B04 的跨画廊缓存隔离及旧会话取消测试。

### 异步请求复现矩阵

- **M03** 假请求让网页候选失败且无网页换源键，返回 showKey，API 图片也失败但带 skipHathKey。第二次网页请求必须含正确的 `nl` 并可成功。原网页分支已有 continue，API 分支在追加参数后直接 break。另测重复键、全部失败时的原始异常和 509 专用错误。
- **B08** 列表 A 发出追加页请求后切换到 B，先返回 B 再释放 A。检查列表条目、nextHref、loading、error。详情同样测试 A→B、同 gid 连续刷新以及返回后才收到旧结果。
- **B09** 用假凭证模拟明确认证失败、超时、成功、验证中退出再收到成功和 Set-Cookie。核对状态回调、`CoreSettings.isLogin()` 和重开数据库后的验证标记。另测旧表升级及最后一个域名写入失败时的事务回滚。
- **M01** 两个组件请求相同 URL，让第一个在网络返回前离开，第二个仍应获得结果或可重试的失败态。大量不同 URL 用固定尺寸位图验证缓存预算，另测 `clear()`、写盘失败及同组件切换 URL。仅重新抛出取消异常而未完成共享 deferred 会让等待者挂起。

## 第 9 批　资源管理与异常处理

### L06 · P2　启动下载引擎或初始化 Cookie 数据库失败时，已创建的工作线程或 SQLite 连接可能未释放

相关源码　[DesktopDownloads.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/DesktopDownloads.kt)、[SqliteCookieStore.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/SqliteCookieStore.kt)

**代码位置与原因**　`DesktopDownloads.get()` 创建引擎后才调用 `resumePending()`，成功后才保存实例。`SqliteCookieStore` 建立连接后才执行建表语句。

**触发过程与影响**　分别在恢复任务和建表时抛错，调用方拿不到实例来关闭资源，重试可能留下多个工作线程或仍被占用的数据库文件。

**建议修复**　`DesktopDownloads.kt` 在恢复任务失败时关闭新引擎，`SqliteCookieStore.kt` 在建表失败时关闭连接。

- [x] **验收 L06**　注入异常后可重新初始化，后台线程不累积，Windows 下数据库文件可重新打开和移动。

### M10 · P3　阅读缓存维护任务被执行器拒绝后，后续容量校准和超额淘汰可能一直不再运行

相关源码　[ReadPageCache.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/ReadPageCache.kt)

**代码位置与原因**　`ReadPageCache.kt` 的 `PageDiskCache.scheduleMaintenance()` 在 `executor.execute()` 前设 `running = true`，正常复位逻辑位于提交的任务内部。

**触发过程与影响**　若执行器在接收前抛错，后续调度只设置 `requested` 并返回。默认 IO 执行器下尚未观察到拒绝，需用可控执行器验证。

**建议修复**　`ReadPageCache.kt` 在提交失败时复位运行标记并允许重试。

- [x] **验收 M10**　向 `ReadPageCacheTest` 注入首次拒绝、第二次接受的执行器，确认后续校准和淘汰可运行。

### 可重复的异常路径

- **L06** `DownloadEngine` 构造时已经启动 worker。让 `resumePending()` 抛错后重试 `DesktopDownloads.get()`，检查失败实例已关闭且只有新实例消费任务。Cookie 存储则在连接建立后、建表完成前模拟失败，检查连接已关闭。测试不要关闭正常共享实例。
- **M10** 复用 `ReadPageCacheTest` 的假时钟和执行器，首次在 `execute` 接收任务前抛出拒绝异常，第二次实际运行。检查 `running/requested` 能恢复，触发超额后容量确实下降。只在 Runnable 内部使用 finally 覆盖不到提交失败。

### F01 · P3　新归档任务替换失败任务后，旧临时 ZIP 删除失败或进程中断会导致文件长期占用磁盘

相关源码　[ArchiveTaskController.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskController.kt)、[ArchiveTaskStore.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskStore.kt)、[ArchiveTaskControllerTest.kt](desktop/src/test/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveTaskControllerTest.kt)

**代码位置与原因**　在 `85ed9184`，`ArchiveTaskController.start()` 将旧 FAILED 任务交给 `ArchiveTaskStore.save(task, replacing)`。新任务记录发布后才尝试删除旧 ZIP。此时若删除失败，只记录警告。若进程在发布后、删除前退出，也没有可供重启后重试的清理记录。

**复现步骤**　在临时配置目录创建失败任务 A 和部分下载的 `archive-tmp/<gid>-<time>.zip`。用 Windows 禁止共享删除的文件句柄占用 A 的 ZIP，再明确选择新任务 B。确认 B 已持久化，随后释放句柄并重启。当前 A 的 ZIP 仍在，任务记录只指向 B，大型归档可能残留数 GB。

**建议修复**　在发布 B 前持久记录待清理候选 A 的任务身份和受管 ZIP 路径。确认 B 已成功发布且 A 不再被引用后才允许删除。若 B 保存失败或发布前进程退出，A 必须仍可续传。清理失败保留记录，启动恢复完成后在后台重试。清理结果不得改变已成功发布的 B，也不得阻塞新下载。

**删除边界**　清理与任务切换共用同步保护，删除前重新核对当前任务、待恢复事务及文件归属。遇到记录不可读、未确认的损坏记录、路径越界、链接重定向或文件身份不明时跳过。不得仅凭文件名、扩展名或修改时间清扫目录，也不得追删清单建立前来源不明的 ZIP。

- [x] **验收 F01**　覆盖 Windows 文件占用后解锁重试、发布前后两处进程中断、B 保存失败、重复清理和任务记录不可读。确认只删除已废弃的 A，保留当前任务、暂停任务、可续传的失败任务及用户文件，清理完成后移除对应清单项。

### 第 9 批修复结果

- **L06**　[InitializeResource.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/platform/InitializeResource.kt) 负责初始化失败时关闭新建资源。恢复下载队列成功后才发布共享引擎，Cookie 建表及升级成功后才接管连接。关闭异常附加到原异常。已运行的共享引擎不受影响。
- **M10**　提交维护任务失败时在调度锁内复位 `running` 和 `requested`，不改变上次扫描时间和容量统计。下次访问按原条件重新提交，避免执行器持续拒绝时循环重试。
- **F01 发布顺序**　[ArchiveZipCleanup.kt](desktop/src/main/kotlin/com/hippo/ehviewer/desktop/archive/ArchiveZipCleanup.kt) 在配置目录为每次替换单独创建 `archive-cleanup-<UUID>.pending`。只有已保存的 FAILED 任务 A 与被替换任务一致时才登记。记录包含 A、B 的画廊与任务编号，以及 A 的文件信息。发布 B 后将记录改为 `.ready`，即使 B 已结束也能重试。发布前中断且 A 仍是当前任务时撤销清理记录。发布后中断且仍为 `.pending` 时，必须读到匹配的 B 才能确认发布。
- **F01 删除条件**　启动恢复后在后台重试，删除与任务切换共用锁。从编号重建受管路径，复核当前任务、未完成安装事务、隔离记录、目录重定向、文件属性及随机标记。Windows 使用 NTFS 备用数据流存储标记，不改动 ZIP 内容。占用导致删除失败时保留清单，下次启动重试。文件系统不支持标记、无法登记、身份不明或记录损坏时保留 ZIP，可能有残留。不会扫描删除历史无清单 ZIP，也不会因清理失败回滚已发布的 B。

本批新增 12 项测试。全量重跑 Core 90 项、Desktop 219 项，共 309 项全部通过，无跳过。文件占用测试使用 Windows 真实句柄。发布中断测试在移动任务记录前后注入异常，再创建新的存储实例验证恢复，未实际强杀客户端。

## 未纳入修复的两项

| 编号 | 当前判断 | 重新评估条件 |
|---|---|---|
| L02 | 安装遵循 ZIP 条目顺序，本地阅读按名称排序。直接按字符串排序可能把第 10 页排到第 2 页前。 | 用真实归档与在线页序比对，覆盖乱序、无补零数字及非数字文件名，再决定排序规则。 |
| M11 | 当前阅读调用已对归档读取加锁，会话结束后关闭句柄。共享请求属于会话并立即等待，未发现活动会话永久残留。 | 新增并行读取入口，或能复现同一活动会话取消后无法再次加载时重审。 |

## 已修复基线与交付检查

| 原编号 | 已修复行为 | 关键提交 |
|---|---|---|
| B01 | 归档暂存、失败回滚、进程中断恢复及保护非页文件 | `fed35c70`、`e3c6ecaf`、`000409fd` |
| B02 | 已删除下载任务不被旧线程重新写回 | `21e4731c` |
| B03 | 单页安全写入及补全修复残缺图片 | `a29cfd00` |
| B04 | 阅读会话隔离及缓存读写保护 | `699d8863`、`96633d1f`、`ddee964d`、`87bda901`、`33a944ee` |

### 测试命令与完成记录

在仓库根目录使用 PowerShell 和 JDK 21，环境配置见 [RUN_DESKTOP.md](RUN_DESKTOP.md)。以下为现有测试类的筛选命令。新增用例需放进对应类或加上新的 `--tests` 参数。测试类存在不代表已经覆盖上文缺陷。

```powershell
# H01、L04、M09、H05、M08、L05、F03
.\gradlew.bat :desktop:test --tests "*SqliteRepositoriesTest" --tests "*AndroidDbImporterTest" --tests "*AndroidDbExporterTest" --configure-on-demand
# B08、B09
.\gradlew.bat :desktop:test --tests "*LatestRequestTest" --tests "*WatchedControllerTest" --tests "*DesktopLoginTest" --tests "*SqliteCookieStoreTest" --configure-on-demand
# L05 进度快照合并、下载标签事务与活跃任务持久化
.\gradlew.bat :desktop:test --tests "*LibraryUpdatesTest" --tests "*RedownloadTest.*Label*" --configure-on-demand
# H04、B07、M07、M12、L01、L03
.\gradlew.bat :desktop:test --tests "*ArchiveRecoveryTest" --tests "*ArchiveInstallerTest" --tests "*ArchiveTask*Test" --configure-on-demand
# B06、B10 及 L05 本地库移除与下载同步
.\gradlew.bat :desktop:test --tests "*RedownloadTest" --tests "*ArchiveInstallerTest" --configure-on-demand
# H03、M02、M04、M03、H02、M05 和重下相关的核心回归
.\gradlew.bat :core:test --tests "*DownloadEngineTest" --tests "*SpiderQueen*Test" --tests "*SpiderInfoTest" --tests "*SpiderDenTest" --configure-on-demand
# M06 画廊元数据、H02、M05 桌面文件回归
.\gradlew.bat :desktop:test --tests "*SpiderMetadataTest" --configure-on-demand
# M06 设置、H06、F02、B05
.\gradlew.bat :desktop:test --tests "*DownloadDirectorySwitchTest" --tests "*PropertiesKeyValueStoreTest" --tests "*DesktopDataDirectoryMigrationTest" --configure-on-demand
# M01 缩略图缓存、共享请求及组件重试
.\gradlew.bat :desktop:test --tests "*Thumbnail*Test" --configure-on-demand
# L06、M10、F01 初始化回滚、调度拒绝与归档清理
.\gradlew.bat :desktop:test --tests "*ResourceInitializationTest" --tests "*ReadPageCacheTest" --tests "*ArchiveZipCleanupTest" --tests "*ArchiveTaskControllerTest" --configure-on-demand
# 目录选择、阅读缓存及阅读会话回归
.\gradlew.bat :desktop:test --tests "*DesktopDataDirectoriesTest" --tests "*ReadPageCacheTest" --tests "*ReaderSessionTest" --configure-on-demand
```

每批先补失败用例，记录基线的失败断言，再修复并运行相关测试。文件测试使用独立临时目录，竞态测试用阻塞点控制顺序，设置等待超时并在 finally 释放阻塞。强杀仅针对测试启动的子进程。合并前执行两个模块的完整测试。

```powershell
.\gradlew.bat :core:test :desktop:test --configure-on-demand
```

涉及文件占用、强杀恢复、目录切换的批次另做 Windows 实机验证。勾选条目时追加修复提交、测试名称、实测结果和未覆盖条件。架构拆分单独评估，不作为修复前提。

| 编号 | 修复提交或工作区状态 | 基线失败表现 | 回归用例及结果 | Windows 实测与剩余风险 |
|---|---|---|---|---|
| H01 | `c826ca39` | 重查 ID 为空 | `sqlIdsSurviveReloadAndOverrideStaleJson` 通过 | 兼容缺失或错误的 JSON ID，保留存量重复行 |
| F03 | 本轮工作区 | 同毫秒连续导入时备份同名，已有空文件被写入 | `AndroidDbImporterTest` 7 项通过 | Windows 临时目录、真实 SQLite、固定时钟及备份失败清理 |
| L04 | `c826ca39` | 不同条件被合并 | `quickSearchRatingAndBothPageBoundsDistinguishSearches` 通过 | 两种导入策略均覆盖 |
| M09 | `c826ca39` | 文件优先反复插入 | `repeatedImportsRespectPolicyAndPreserveIds` 通过 | 验证重复导入及源文件内部同键记录 |
| H05 | `c826ca39` | 多页主键冲突、失败后旧文件被替换 | `AndroidDbExporterTest` 全部通过 | Windows 目标被占用时旧内容不变，解锁后可重试。每个 gid 导出最新书签，同时间取较大页码。文件系统不支持原子替换时导出失败并保留旧文件 |
| M08 | `c826ca39` | 内层提前提交 | `rejectsNestedTransactionBeforeItCanCommitOuterChanges` 通过 | 拒绝嵌套，外层回滚后可继续写入。未模拟底层连接回滚失败 |
| H04 | 本轮工作区 | 坏 JSON、非法路径阻塞恢复 | `ArchiveRecoveryTest` 连续恢复及目录边界用例通过 | 已提交页保留，坏任务隔离，不猜测孤立 ZIP 归属。真实读取故障保留事务 |
| B07 | 本轮工作区 | 界面取消后工作协程保存暂停状态 | `ArchiveTaskControllerTest` 取消、快速恢复、重启及提交竞态通过 | 用阻塞替身控制时序，未走真实网站 |
| M07 | 本轮工作区 | 多次保存共用临时文件，旧快照可能覆盖新任务 | `ArchiveTaskControllerTest` 迟到写入、原子移动回退与保存失败用例通过 | 不支持原子移动时退回普通替换，不能保证断电原子性 |
| M12 | 本轮工作区 | 按声明大小预检，写完才校验 | `boundedCopyRejectsUnknownAndExcessBytesBeforeWriting`、`understatedEntrySizeLeavesOriginal` 通过 | 保留 CRC、页数与原画廊回滚检查 |
| L01 | 本轮工作区 | 反斜杠隐藏文件被计入页数 | `readerAndInstallerSkipHiddenEntriesWithEitherSeparator` 通过 | 读 ZIP 与安装均用原始名称，7z 共用过滤函数 |
| L03 | 本轮工作区 | 任务缺少总大小时被读成 0 | `unknownTotalHasNoProgress` 和往返测试通过 | 缺失、显式 0 和已知大小均覆盖 |
| H03 | 本轮工作区 | 暂停、退出与最后一页写入竞争 | `pauseAndCloseDrainFinalPageBeforeReportingStopped`、`closeAndRestartRestoresActiveBeforeReorderedQueueAndSkipsPaused` 通过 | 写入未退出时等待超时，关闭后可恢复队列 |
| M02 | 本轮工作区 | 取消后仍提交页面，可能被线程池拒绝 | `cancellationBeforeSubmissionCannotBeReset`、`cancellingOnFirstPageDoesNotWaitForUnsubmittedPages`、`pauseCancelsActualOkHttpCallAndWaitsForExit` 通过 | 覆盖提交前、领取页面中和阻塞请求期间取消 |
| M04 | 本轮工作区 | 重复入队，旧回调覆盖新状态 | `queueIsUniqueAcrossPauseResumeEnqueueAndRestore`、`rapidResumeDoesNotReviveCancelledAttempt` 通过 | 覆盖排序、重复恢复和连续 10 次暂停恢复 |
| B06 | 本轮工作区 | 先删除旧文件，写入失败可能丢失原画廊 | `RedownloadTest`、`processDeathDuringRedownloadRestoresBothOriginals` 通过 | 覆盖旧写入迟到、文件占用、断网、取消、写入失败、事务冲突、提交失败与替换中强杀 |
| B10 | 本轮工作区 | 补全入队即改写整本档位 | `repairOneOfHundredPersistsMixedModeAcrossRestart` 等通过 | 覆盖同档、混合、全部缺页、部分失败、回退来源、重启续传和重下方向 |
| M06（设置） | 本轮工作区 | 覆盖写盘失败，失败值仍留在内存 | `PropertiesKeyValueStoreTest` 写入、关闭、替换异常和强杀用例通过 | 画廊元数据见第 6 批记录 |
| H06 | 本轮工作区 | 保存其他设置后下载路径回退 | `sameDirectoryKeepsNextLaunchPathAcrossOtherWrites`、`pointerFailureRestoresLiveAndPersistedSetting` 通过 | 保持重启生效 |
| F02 | 本轮工作区 | 引擎和重下根路径仍指向旧目录 | `DownloadDirectorySwitchTest` 三项通过 | 覆盖普通下载、补全、两个重下入口、暂停及入队并发 |
| B05 | 本轮工作区 | 迁移半成品误判为已有库 | `DesktopDataDirectoryMigrationTest` 中断重试、已有库冲突与归档互斥用例通过 | 保留旧目录，迁移不会复制进行中或暂停的归档 |
| M06（画廊元数据） | 本轮工作区 | 直接覆写及忽略写入异常可能清空文件 | `SpiderInfoTest`、`SpiderMetadataTest` 通过 | 覆盖无效头、写入和关闭失败、Windows 占用、强杀 |
| H02 | 本轮工作区 | 续传和部分预览覆盖未加载的 Token | `partialPreviewKeepsOtherTokensAcrossRestart`、`concurrentPreviewsOnlyReplaceTheirOwnTokens` 通过 | 覆盖重开免查 MPV、交错更新和阅读进度 |
| M05 | 本轮工作区 | 控制字符、尾点或过长标题导致建目录失败 | `SpiderDenTest`、`longTitleFitsStagingAndExistingMappingStillWins` 通过 | 保留合法旧映射，验证真实暂存文件创建 |
| M03 | 本轮工作区 | API 换源键未生效且真实异常被掩盖 | `SpiderQueenConcurrencyTest` 通过 | 网页及 API 换源、重复键、轮次上限、异常、取消和 509 |
| L05 | 本轮工作区 | 进度覆盖标签、旧快照回退、标签修改部分提交、已移除记录复活 | `SqliteRepositoriesTest`、`LibraryUpdatesTest`、`LatestRequestTest`、`RedownloadTest` 通过 | SQLite 回滚、并发移除与同步、扫描取消、列表与详情同步 |
| B08 | 本轮工作区 | 旧请求覆盖新页面、订阅返回不重试或过早刷新 | `LatestRequestTest`、`WatchedControllerTest` 通过 | Swing 调度下模拟乱序返回、部分失败重试及并发编辑 |
| B09 | 本轮工作区 | 未验证 Cookie 在保存和重启后被当作已登录 | `DesktopLoginTest` 通过 | 假凭证、数据库重开、退出后迟到响应、写盘失败回滚 |
| M01 | 本轮工作区 | 内存及磁盘缓存无上限、共享请求被首个组件取消、失败持续转圈、写盘残留临时文件 | `ThumbnailCacheTest` 14 项、`ThumbnailDiskIndexTest` 2 项、`ThumbnailStateTest` 1 项通过 | Skia 位图、Compose 重组、OkHttp 模拟响应、Windows 文件占用及小预算淘汰，未实测长时间浏览的进程内存 |
| L06 | 本轮工作区 | 恢复队列或初始化 Cookie 表失败时资源未释放 | `ResourceInitializationTest` 3 项通过 | 检查失败引擎退出、重试复用、SQLite 文件移动与重建、关闭异常保留 |
| M10 | 本轮工作区 | 执行器拒绝提交后调度标志卡住 | `ReadPageCacheTest` 13 项通过，新增 1 项 | 假时钟触发校准，首次拒绝、再次提交后验证磁盘文件数量与容量 |
| F01 | 本轮工作区 | 已替换的失败任务 ZIP 无清理重试记录 | `ArchiveZipCleanupTest` 8 项、`ArchiveTaskControllerTest` 19 项通过 | Windows 禁止共享删除、发布前后中断、事务暂缓、失败与暂停任务、不可读记录及同名替换 |
