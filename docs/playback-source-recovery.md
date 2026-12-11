# 余音：播放换源与错误说明修复

基线提交：`91dafd2`。这是源码和预装音源修复，不是已构建或已安装的 APK。

## 已核实的故障

截图歌曲为《夏夜最后的烟火》／颜人中，QQ MID `004YVhTx4b1rFK`，时长 `279000 ms`。

本次匿名请求核实到了 QQ 歌曲详情；随后 JOOX 所用接口返回 HTTP 403 的 Cloudflare 验证页。旧 QQ 音源把这一失败折叠成 `UNAVAILABLE`，宿主又根据歌曲来自 QQ 就提示“需要登录，其他音源也没找到”。这两个结论都没有足够证据。

另一个已复现缺陷是 GD 回退网易云搜索时，HTTP 200 内的业务码 `-462`（需要验证）被当成成功的空歌曲列表。验证拦截、真正无搜索结果和网络失败因此无法区分。

没有绕过验证码或验证页，没有使用私人账户，也没有证明其他提供方现在拥有该歌曲的可播资源。

## 修复内容

### 音源包

- QQ `0.3.5 → 0.3.6`：JOOX 搜索和取链分别保留验证、鉴权、网络、超时、取消、权限拒绝及响应结构错误。真正成功但无匹配／无完整资源仍是 `UNAVAILABLE`。
- 匿名 QQ 详情失败不再统一降为 `UNAVAILABLE`；播放回调保留明确传输错误，取消与权限拒绝不再进入匿名回退。原有登录有效性检查不变。
- GD `1.6.0 → 1.6.1`：搜索和取链检查网易云业务码；`-462` 保留为 `VERIFICATION_REQUIRED`，鉴权和业务服务错误分别保留。合法的空搜索结果仍成功返回空列表，坏 JSON／结构不再伪装成空列表。
- GD 原有独立网易云回退仍保留；明确的验证、鉴权、取消、权限失败立即终止该插件请求链。跨源尝试失败后保留已有错误，而不是一律报无资源。
- 包标识、账户契约、权限、请求域名、LICENSE 和 NOTICE 未改变。QQ/GD 包版本升级可被现有预装包更新逻辑识别。

### 宿主解析与界面

- [失败说明分类](../app/src/main/java/com/ljyh/mei/playback/PlaybackSourceFailure.kt) 根据解析尝试台账及异常原因生成说明，不再根据 QQ 歌曲身份推断必须登录。
- [播放器服务](../app/src/main/java/com/ljyh/mei/playback/MusicService.kt) 区分验证、网络、鉴权、源异常、确无可播资源；取消会停止恢复并暂停当前歌曲，不重放已取消请求，也不自动跳曲。
- [重试策略](../app/src/main/java/com/ljyh/mei/playback/PlaybackSourcePolicy.kt) 保留“只有全链路均为网络／超时才整轮短暂重试”的限制，并补上空尝试台账时的原因识别；取消不会被外层网络错误码重新归为暂态。
- [解析器](../app/src/main/java/com/ljyh/mei/source/core/PlaybackResolver.kt) 对标题、歌手等强提示一致但缺时长的摘要，最多补查 3 个去重候选详情，再使用[原严格匹配器](../app/src/main/java/com/ljyh/mei/source/core/TrackMatcher.kt)校验。同版本、艺人、时长、置信度、消歧阈值未放宽。
- 已有严格匹配不补查；补全产生严格匹配后立即使用，不继续等后续可选详情。单项详情失败不会抹掉其他成功候选，但全部无匹配时保留实际失败且不写入假空结果缓存。
- 原曲可选详情失败仍尝试备源搜索；成功匹配优先，无匹配时保留失败原因。取消与运行时不可用继续传播。

## 验证结果与边界

### 已实际通过

1. 最终三个音源 ZIP 的离线回归：**149/149**（QQ 76、GD 50、NetEase 23），退出码 0。
2. Android 边界桩下的选定核心 Kotlin/JVM 回归：**33/33**，退出码 0。编译实际 API、ProviderRegistry、PlaybackResolver、TrackMatcher、失败分类和策略；运行选定的真实项目测试方法。使用本机缓存 Kotlin `2.3.21`、coroutines `1.10.2`、JUnit `4.13.2`。
3. QQ 确定性重新打包后字节一致；两包 ZIP 结构／标识／权限／许可证校验通过；中英文 XML 可解析且新增资源无重复；`git diff --check` 通过。
4. 先补测试再修正，实际复现过：匿名 QQ 详情错误被吞；候选详情需要验证却变成 `NOT_FOUND`。修正后对应回归通过。

离线 Node 用例直接从最终分发 ZIP 读取脚本，但在 Node VM 中注入响应，**不是 Android QuickJS 或真机网络测试**。GD 的成功歌曲／音频响应属于测试夹具，不是该歌曲已能在线播放的证明。

轻量 Kotlin 检查只替代 Android 偏好存储、日志、LocalProvider、Media3 类型等边界；来源测试方法从项目中抽取，`runTest` 替换为 `runBlocking`。**未编译 MusicService、完整 MediaUriProvider、ScriptRuntime 或 Android 资源；不等于完整 Gradle 单测、APK 构建或真机验证。**

### 当前环境未通过的构建检查

正式 `:app:testDebugUnitTest` 在配置阶段被环境阻挡，没有运行到 Android 单测：默认缺同级 Glasmio 源码；用 `-Pglasmio.source=false --offline` 后仍缺 `androidx.databinding:databinding-common:9.4.1`、`org.ow2.asm:asm-util:9.9` 等缓存。当前环境也没有完整 SDK 37／所需 Android 构建依赖。

没有构建、签名、安装、提交、推送或发布 APK。现有[构建工作流](../.github/workflows/yuyin.yml)已加入本次音源、失败说明、匹配和取消回归；没有触发 CI 或发布。

## 复审补充（2026-12-12）

- 独立代码复审未发现阻塞问题；据其建议补充两处：换源释放旧源后窗口内迟到的 CANCELLED 视为换源噪声直接忽略，不再误停恢复后的播放（`SOURCE_SWAP_CANCEL_GRACE_MS`）；候选详情补查循环每轮先 `ensureCurrent`，状态失效立即停止。
- 网易云在线实测（匿名，19 次请求）：VIP 歌（fee=1）一律仅返回 30 秒试听，插件按约定拒收后报无资源——「网易云大多播不了」的主因是会员限制而非接口故障；免费歌可播，接口超时由既有重试与旧接口回退兜底。完整播放需登录有会员的网易云账号。
- 复验：三套离线音源回归 149/149；轻量 JVM 编译（含新增守卫与 `ensureCurrent` 改动）+ 探针与项目测试方法 33/33。
- CI 首跑暴露 9 个 `SourceResolutionTest` 方法失败：解析器的总预算 `withTimeoutOrNull` 跑在调用方上下文，`runTest` 虚拟时钟会在真实 IO 尝试记账前把预算瞬间烧完（空台账失败）。解析器内部本就使用真实时钟与 `Dispatchers.IO`，因此 28 个解析器集成测试统一改用 `runBlocking`（真实时钟）；依赖虚拟时间的账户/宿主效应测试保持 `runTest` 不变。
- 后续 CI 失败（同一测试）经测试报告确认是 kotlinx 堆栈恢复：`CancellationException` 跨协程边界被克隆成新实例（仅 CI 调度路径触发，本地同步恢复不克隆）。解析器对取消的契约改为类型与语义传播，测试不再断言实例身份；竞速中止时同时撤销对冲计时，保证取消后不再启动后续源。

## 复验与使用

在项目根目录执行离线音源回归（需要 Node.js、Python 3，不请求网络）：

```sh
node --test scripts/test-qq-playback.cjs \
  scripts/test-gd-playback.cjs \
  scripts/test-netease-playback.cjs
```

真实 Android 环境应继续运行工作流中的 Gradle 测试筛选并构建 APK，然后实机检查验证提示、手动取消、队列不跳曲和正常播放恢复。

源码补丁基于上述基线，先用 `git apply --check` 检查，再应用；已有本地改动时请先自行备份和核对。压缩包内的音源可作为升级包供使用者自行导入，但**只导入音源不会更新播放器 Kotlin 逻辑及界面说明**，完整修复需要重建应用。

## 明确未扩展的范围

未改变账户、会员或播放授权；未增加音源、验证绕过或无限重试；未实现同提供方多条录音逐个尝试、长效缓存策略重构。原有“重复录音”免歧义在原曲无 ISRC 时对两个候选的冲突 ISRC 检查问题保留为后续独立事项，不把本次元数据补全当成录音等价证明。
