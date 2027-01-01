package app.listentogether.core.player

import app.listentogether.core.Lyrics
import app.listentogether.core.Log
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.PlayerState
import app.listentogether.core.QueueItem
import app.listentogether.core.RepeatMode
import app.listentogether.core.Storage
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.platform.Platform
import app.listentogether.core.source.netease.NeteaseApi
import app.listentogether.core.source.netease.ResolvedUrl
import app.listentogether.core.source.qq.QqApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.math.abs

/**
 * 播放控制器：负责队列、取流、歌词、一起听服务端权威同步。
 *
 * 队列规则：
 *  - 每条队列项都是带唯一 `itemId` 的 [QueueItem] 点歌实例，不去重，允许同一首歌连续排播；
 *  - 进房时暂存本地私人队列并切换为服务端权威房间队列，离房后自动恢复本地队列（暂停状态）；
 *  - 房间内所有操作统一发给服务端校验权限后广播，杜绝本地与房间互相覆盖或脱节。
 */
class PlaybackController(
    private val audio: AudioEngine,
    private val netease: NeteaseApi,
    private val qq: QqApi,
    private val storage: Storage,
    private val scope: CoroutineScope,
    initialVolume: Float,
    initialQuality: String = "exhigh",
    private val onNotice: (String) -> Unit,
    private val onInfo: (String) -> Unit = onNotice,
    /** 第三方插件；为空表示没装插件。 */
    private val plugins: app.listentogether.core.plugin.PluginManager? = null,
) : AudioEngine.Listener, PartyPlayback {

    private data class LocalSessionBackup(
        val current: Track?,
        val currentItemId: String,
        val queue: List<QueueItem>,
        val index: Int,
        val durationMs: Long,
        val repeat: RepeatMode,
        val shuffle: Boolean,
    )

    private val _state = MutableStateFlow(PlayerState(volume = initialVolume.coerceIn(0f, 1f)))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    init {
        runCatching { audio.setAudioProcessors(plugins?.audioProcessors().orEmpty()) }
    }

    var party: PartyService? = null
        private set

    private var loadJob: Job? = null
    private var lyricsJob: Job? = null
    @Volatile private var generation = 0
    /** 当前已交给音频引擎播放的世代号；切歌/停止后立即置 -1，拦截旧音频线程晚到的进度与结束回调。 */
    @Volatile private var activeAudioGen = -1
    @Volatile private var startedGen = -1
    private var localItemSeq = 0L
    private var pendingPause = false
    private var applyingRemote = false
    private var needsReloadOnResume = false
    private var localBackup: LocalSessionBackup? = null
    private var lastAppliedPlaySeq = -1L

    private var quality: String = initialQuality.lowercase()
    private var defaultQuality: String = initialQuality.lowercase()
    private val urlCache = LinkedHashMap<String, Pair<String, Long>>()

    /** 一起听：收到快照时的目标位置和本地时间。出声后补掉解析与缓冲耗时。 */
    private var remoteStartAnchorMs: Long? = null
    private var remoteStartAtEpochMs: Long = 0L

    /** 一起听：发出远端 seek 后在落点前不再重复 seek，避免 FLAC 边下边播反复重头解码。 */
    private var remoteSeekPending = false
    private var remoteSeekTargetMs = 0L
    private var remoteSeekAtMs = 0L

    /** 音质自动降级重试次数：0 = 首次，1 = 换地址重试，2+ = 降档。 */
    private var retryDepth = 0

    private fun nextLocalItemId(): String = "local-${++localItemSeq}"

    /** 设置页里的默认音质：之后每一首都按它取流。 */
    fun setQuality(value: String) {
        val next = value.lowercase()
        defaultQuality = next
        if (next == quality) return
        quality = next
        urlCache.clear()
        _state.update { it.copy(quality = next) }
        Log.i("player.defaultQuality=$next")
    }

    /** 播放页里只对当前这首歌即时切音质（不改默认），保持进度和当前点歌实例重取流。 */
    fun switchQuality(value: String) {
        val st = _state.value
        val track = st.current ?: return
        val next = value.lowercase()
        if (next == quality) return
        quality = next
        urlCache.clear()
        _state.update { it.copy(quality = next) }
        Log.i("player.switchQuality=$next id=${track.id}")
        playInternal(
            track = track,
            queue = st.queue,
            itemId = st.currentItemId,
            startMs = st.positionMs,
            autoPlay = st.playing,
            keepQuality = true,
        )
    }

    init {
        audio.setListener(this)
        audio.setVolume(initialVolume.coerceIn(0f, 1f))
        // 主房主每 4 秒向服务端上报一次当前位置，供服务端校准其他成员的播放漂移。
        scope.launch {
            while (true) {
                delay(4000)
                val ps = party?.state?.value
                val st = _state.value
                if (ps != null && ps.inRoom && ps.isHost && st.playing && st.currentItemId.isNotBlank() && !st.buffering) {
                    party?.roomHeartbeat(st.currentItemId, true, st.positionMs)
                }
            }
        }
    }

    fun attachParty(partyService: PartyService) {
        party = partyService
    }

    // ------------------------------------------------------------ 对外操作

    /** 整张歌单替换队列并开播（房间内仅房主可用）。 */
    fun playPlaylist(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean? = null) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost) {
                onNotice("仅房主可替换整个房间队列")
                return
            }
            party?.roomReplaceQueue(tracks, safeIndex, shuffle)
            return
        }
        val items = tracks.map { QueueItem(itemId = nextLocalItemId(), track = it) }
        shuffle?.let { mode -> _state.update { it.copy(shuffle = mode) } }
        val target = items[safeIndex]
        playInternal(target.track, items, target.itemId, 0L, true)
    }

    /** 兼容旧调用：整表替换或单曲立即播放。 */
    fun playTrack(track: Track, queue: List<Track> = emptyList()) {
        if (queue.isNotEmpty()) {
            val idx = queue.indexOfFirst { it.key == track.key }.coerceAtLeast(0)
            playPlaylist(queue, idx)
            return
        }
        playFromList(track)
    }

    /**
     * 在搜索结果或歌单列表里直接点击一首歌：
     * - 房间内：有直接点播权限（房主或开放了 `allowGuestPlayNow`）→ 替换当前播放的这一条实例（队列为空时新建一条），
     *   既不清空原有待播队列，也不越点越堆积；未开放直接点播时 → 自动改为加入待播队尾。
     * - 房间外：替换当前播放的这一条实例（队列为空时新建一条），不清空队列也不堆积。
     */
    fun playFromList(track: Track) {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            when {
                ps.isHost || ps.allowGuestPlayNow -> party?.roomPlayNow(track)
                ps.allowGuestAddToQueue -> {
                    party?.roomAddToTail(track)
                    onInfo("已加入房间待播放队列")
                }
                else -> onNotice("房主还没有开放成员点歌")
            }
            return
        }
        val st = _state.value
        val item = QueueItem(itemId = nextLocalItemId(), track = track)
        val newQueue = if (st.index in st.queue.indices) {
            st.queue.toMutableList().apply { set(st.index, item) }
        } else {
            st.queue + item
        }
        playInternal(track, newQueue, item.itemId, 0L, true)
    }

    /**
     * 点击歌曲行右侧按钮：
     * - 房间内：追加到房间待播队列队尾（不去重，服务端分配唯一 itemId）。
     * - 房间外：「添加下一首播放」——插入到当前播放曲目的下一位（不去重）。
     */
    fun addToQueue(track: Track) {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestAddToQueue) {
                onNotice("房主还没有开放成员添加歌曲")
                return
            }
            party?.roomAddToTail(track)
            onInfo("已加入房间待播放队列")
            return
        }
        val st = _state.value
        val item = QueueItem(itemId = nextLocalItemId(), track = track)
        if (st.current == null && st.queue.isEmpty()) {
            playInternal(track, listOf(item), item.itemId, 0L, true)
            return
        }
        val insertAt = if (st.index in st.queue.indices) st.index + 1 else st.queue.size
        val newQueue = st.queue.toMutableList().apply { add(insertAt, item) }
        _state.update { it.copy(queue = newQueue) }
        onInfo("已添加到下一首播放")
        Log.i("queue.addNext id=${track.id} itemId=${item.itemId} size=${newQueue.size}")
    }

    /** 在队列中点击指定点歌实例跳转播放。 */
    fun playQueueItem(itemId: String) {
        if (itemId.isBlank()) return
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestPlayNow) {
                onNotice("房主还没有开放成员直接点播")
                return
            }
            party?.roomPlayItem(itemId)
            return
        }
        val st = _state.value
        val item = st.queue.firstOrNull { it.itemId == itemId } ?: return
        playInternal(item.track, st.queue, item.itemId, 0L, true)
    }

    fun playAt(index: Int) {
        val item = _state.value.queue.getOrNull(index) ?: return
        playQueueItem(item.itemId)
    }

    fun toggle() {
        val st = _state.value
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            party?.roomToggle(!st.playing, st.positionMs)
            return
        }
        if (st.current == null) {
            val first = st.queue.firstOrNull() ?: return
            playInternal(first.track, st.queue, first.itemId, 0L, true)
            return
        }
        if (st.playing) {
            audio.pause()
            _state.update { it.copy(playing = false) }
        } else {
            if (st.error != null || needsReloadOnResume) {
                needsReloadOnResume = false
                playInternal(st.current, st.queue, st.currentItemId, st.positionMs, true)
            } else {
                audio.resume()
                _state.update { it.copy(playing = true) }
            }
        }
    }

    fun next() {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            party?.roomNext(fromItemId = _state.value.currentItemId, auto = false)
            return
        }
        advanceLocal(1)
    }

    fun previous() {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            if (_state.value.positionMs > 3500L) {
                party?.roomSeek(0L)
            } else {
                party?.roomPrevious()
            }
            return
        }
        if (_state.value.positionMs > 3500L) {
            seekTo(0L)
        } else {
            advanceLocal(-1)
        }
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            party?.roomSeek(target)
            return
        }
        audio.seekTo(target)
        _state.update { it.copy(positionMs = target) }
    }

    fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        audio.setVolume(v)
        _state.update { it.copy(volume = v) }
    }

    fun cycleRepeat() {
        val next = when (_state.value.repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            party?.roomSetMode(repeat = next)
            return
        }
        _state.update { it.copy(repeat = next) }
    }

    fun toggleShuffle() {
        val next = !_state.value.shuffle
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost && !ps.allowGuestControl) {
                onNotice("房主还没有开放播放控制")
                return
            }
            party?.roomSetMode(shuffle = next)
            return
        }
        _state.update { it.copy(shuffle = next) }
    }

    /** 按唯一点歌实例 ID 移除队列项；房间内房主可删任意，成员仅可撤回自己点的歌。 */
    fun removeQueueItem(itemId: String) {
        if (itemId.isBlank()) return
        val st = _state.value
        val idx = st.queue.indexOfFirst { it.itemId == itemId }
        if (idx < 0) return
        val target = st.queue[idx]
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost) {
                if (target.addedById != ps.myId) {
                    onNotice("只能移除自己点的歌曲")
                    return
                }
                if (target.itemId == st.currentItemId && !ps.allowGuestControl && !ps.allowGuestPlayNow) {
                    onNotice("正在播放中的歌曲仅房主可移除")
                    return
                }
            }
            party?.roomRemoveItem(itemId)
            return
        }
        val wasCurrent = target.itemId == st.currentItemId
        val newQueue = st.queue.toMutableList().apply { removeAt(idx) }
        if (newQueue.isEmpty()) {
            stopLocalPlaybackAndClear()
            return
        }
        if (wasCurrent) {
            val nextIdx = when {
                idx < newQueue.size -> idx
                st.repeat == RepeatMode.ALL -> 0
                else -> newQueue.lastIndex
            }
            val nextItem = newQueue[nextIdx]
            playInternal(nextItem.track, newQueue, nextItem.itemId, 0L, autoPlay = st.playing)
        } else {
            val newIndex = newQueue.indexOfFirst { it.itemId == st.currentItemId }
            _state.update { it.copy(queue = newQueue, index = newIndex) }
        }
    }

    fun removeFromQueue(index: Int) {
        val item = _state.value.queue.getOrNull(index) ?: return
        removeQueueItem(item.itemId)
    }

    /** 清空队列；房间内归房主专属，绝不会由普通成员误清。 */
    fun clearQueue(upcomingOnly: Boolean = false) {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom) {
            if (!ps.isHost) {
                onNotice("仅房主可清空房间队列")
                return
            }
            party?.roomClearQueue(upcomingOnly)
            return
        }
        val st = _state.value
        if (upcomingOnly && st.index in st.queue.indices) {
            _state.update { it.copy(queue = st.queue.take(st.index + 1)) }
        } else {
            stopLocalPlaybackAndClear()
        }
    }

    private fun stopLocalPlaybackAndClear() {
        loadJob?.cancel()
        lyricsJob?.cancel()
        ++generation
        activeAudioGen = -1
        startedGen = -1
        needsReloadOnResume = false
        audio.stop()
        _state.update {
            it.copy(
                current = null,
                currentItemId = "",
                queue = emptyList(),
                index = -1,
                playing = false,
                positionMs = 0L,
                durationMs = 0L,
                buffering = false,
                bufferProgress = 0f,
                error = null,
                lyrics = Lyrics(emptyList()),
                lyricsLoading = false,
                qualityOptions = emptyList(),
            )
        }
    }

    /** 登录态切换后丢掉该平台已解析的播放地址，避免退出后或换号后还拿旧账号的地址播放。 */
    fun forgetResolvedUrls(source: MusicSource) {
        urlCache.keys.removeAll { it.startsWith("${source.name}:") }
    }

    // ------------------------------------------------------------ 内部播放

    private fun playInternal(
        track: Track,
        queue: List<QueueItem>,
        itemId: String,
        startMs: Long,
        autoPlay: Boolean,
        keepQuality: Boolean = false,
        isRetry: Boolean = false,
    ) {
        if (!applyingRemote) remoteStartAnchorMs = null
        remoteSeekPending = false
        needsReloadOnResume = false
        if (!isRetry) retryDepth = 0
        if (!keepQuality) quality = defaultQuality
        TrackMetaCache.remember(track)
        val effectiveId = itemId.ifBlank { nextLocalItemId() }
        val q = if (queue.isEmpty()) listOf(QueueItem(itemId = effectiveId, track = track)) else queue
        val idx = q.indexOfFirst { it.itemId == effectiveId }.let { if (it < 0) 0 else it }
        val resolvedId = q[idx].itemId
        // 切歌瞬间先作废世代号并立刻停掉上一首音频，避免新歌解析 URL 期间上一首的进度/总时长/播完事件污染当前状态。
        loadJob?.cancel()
        val gen = ++generation
        activeAudioGen = -1
        startedGen = -1
        audio.stop()
        _state.update {
            it.copy(
                current = track,
                currentItemId = resolvedId,
                queue = q,
                index = idx,
                playing = false,
                positionMs = startMs,
                durationMs = track.durationMs,
                buffering = true,
                bufferProgress = 0f,
                error = null,
                lyrics = Lyrics(emptyList()),
                lyricsLoading = true,
                quality = quality,
                qualityOptions = emptyList(),
            )
        }
        if (track.name.isBlank()) fillMetadata(track)
        loadLyrics(track, gen)
        scope.launch {
            val options = runCatching {
                when (track.source) {
                    MusicSource.NETEASE -> netease.probeQualities(track)
                    MusicSource.QQ -> qq.probeQualities(track)
                }
            }.getOrDefault(emptyList())
            if (gen == generation && options.isNotEmpty()) {
                _state.update { it.copy(qualityOptions = options) }
            }
        }

        loadJob = scope.launch {
            val resolved = try {
                resolveUrl(track)
            } catch (e: kotlinx.coroutines.CancellationException) {
                return@launch
            } catch (e: Exception) {
                if (gen == generation) {
                    val msg = e.message ?: "无法获取播放地址"
                    _state.update { it.copy(buffering = false, playing = false, error = msg, lyricsLoading = false) }
                    onNotice(msg)
                }
                return@launch
            }
            if (gen != generation) return@launch
            pendingPause = !autoPlay
            activeAudioGen = gen
            audio.setVolume(_state.value.volume)
            val cache = runCatching { cachePath(track, resolved.format) }.getOrElse { error ->
                Log.e("cachePath 失败，改用数据目录根路径", error)
                val ext = if (resolved.format == "flac") "flac" else "mp3"
                storage.appDir() + "/cache/audio/" + track.source.name + "-" + track.id + "-$quality." + ext
            }
            Log.i("audio.play source=${track.source} id=${track.id} itemId=$resolvedId trial=${resolved.trial} cache=$cache")
            if (resolved.trial && track.fee != 0) {
                onNotice("当前账号只能试听这首歌（会员歌曲需要对应会员权益）")
            }
            runCatching { audio.play(resolved.url, cache, streamHeaders(track), startMs, autoPlay) }
                .onFailure { error ->
                    val msg = error.message ?: "播放器启动失败"
                    Log.e("audio.play 抛异常", error)
                    if (gen == generation) {
                        activeAudioGen = -1
                        _state.update { it.copy(buffering = false, playing = false, error = msg) }
                        onNotice(msg)
                    }
                }
        }
    }

    /** 元信息缺失（云房间只传了身份）时按 ID 回查一次，回填当前曲和队列里的所有同曲实例。 */
    private fun fillMetadata(track: Track) {
        scope.launch {
            val full = runCatching {
                TrackMetaCache.find(track.source, track.id) ?: when (track.source) {
                    MusicSource.NETEASE -> netease.songDetails(listOf(track.id)).firstOrNull()
                    MusicSource.QQ -> qq.songDetail(track.id, track.mediaId)
                }
            }.getOrNull() ?: return@launch
            TrackMetaCache.remember(full)
            _state.update { st ->
                val updatedQueue = st.queue.map { item ->
                    if (item.track.key == full.key) item.copy(track = full) else item
                }
                if (st.current?.key != full.key) {
                    st.copy(queue = updatedQueue)
                } else {
                    st.copy(
                        current = full,
                        queue = updatedQueue,
                        durationMs = if (st.durationMs > 0L) st.durationMs else full.durationMs,
                    )
                }
            }
        }
    }

    private suspend fun resolveUrl(track: Track): ResolvedUrl {
        val cacheKey = "${track.key}@$quality"
        val cached = urlCache[cacheKey]
        if (cached != null && Platform.nowEpochMs() - cached.second < 3 * 60_000L) {
            return ResolvedUrl(cached.first, trial = false)
        }
        val resolved = when (track.source) {
            MusicSource.NETEASE -> netease.resolve(track, quality)
            MusicSource.QQ -> {
                val url = qq.songUrl(track, quality)
                val format = if (url.substringBefore('?').lowercase().endsWith(".flac")) "flac" else "mp3"
                ResolvedUrl(url, trial = false, format = format)
            }
        }
        if (resolved.url.isBlank()) throw MusicException("平台没有返回播放地址。")
        if (!resolved.trial) {
            urlCache[cacheKey] = resolved.url to Platform.nowEpochMs()
            if (urlCache.size > 80) {
                val oldest = urlCache.entries.minByOrNull { it.value.second }?.key
                if (oldest != null) urlCache.remove(oldest)
            }
        }
        return resolved
    }

    private fun streamHeaders(track: Track): Map<String, String> = when (track.source) {
        MusicSource.NETEASE -> mapOf(
            "Referer" to "https://music.163.com/",
            "Cookie" to netease.cookies.header("os=pc; appver=2.10.13"),
        )
        MusicSource.QQ -> mapOf(
            "Referer" to "https://y.qq.com/",
            "Cookie" to qq.cookies.header(),
        )
    }

    private fun cachePath(track: Track, format: String): String {
        val safe = "${track.source.name}-${track.id}".replace(Regex("[^A-Za-z0-9._-]"), "_")
        val ext = if (format == "flac") "flac" else "mp3"
        return storage.cachePath("audio/$safe-$quality.$ext")
    }

    private fun loadLyrics(track: Track, gen: Int) {
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            var lyrics = runCatching {
                when (track.source) {
                    MusicSource.NETEASE -> netease.lyrics(track)
                    MusicSource.QQ -> qq.lyrics(track)
                }
            }.getOrElse { Lyrics(emptyList(), synced = false) }
            if (lyrics.lines.isEmpty()) {
                val providers = plugins?.lyricsProviders().orEmpty()
                for (provider in providers) {
                    val raw = runCatching { provider.fetch(track.id, track.name, track.artists) }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        val parsed = runCatching {
                            app.listentogether.core.lyrics.LyricsParser.parse(raw, null, null)
                        }.getOrNull()
                        if (parsed != null && parsed.lines.isNotEmpty()) {
                            Log.i("lyrics 来自插件 ${provider.name} id=${track.id}")
                            lyrics = parsed
                            break
                        }
                    }
                }
            }
            if (gen == generation && _state.value.current?.key == track.key) {
                _state.update { it.copy(lyrics = lyrics, lyricsLoading = false) }
            }
        }
    }

    private fun advanceLocal(direction: Int, auto: Boolean = false) {
        val st = _state.value
        if (st.queue.isEmpty()) {
            if (auto) _state.update { it.copy(playing = false) }
            return
        }
        if (st.repeat == RepeatMode.ONE && auto && direction > 0 && st.current != null) {
            playInternal(st.current, st.queue, st.currentItemId, 0L, true, keepQuality = true)
            return
        }
        val size = st.queue.size
        val nextIndex = when {
            st.shuffle && size > 1 -> {
                var candidate = st.index
                repeat(8) {
                    val n = (0 until size).random()
                    if (n != st.index) {
                        candidate = n
                        return@repeat
                    }
                }
                if (candidate == st.index) (st.index + 1) % size else candidate
            }
            else -> {
                val raw = st.index + direction
                when {
                    raw in 0 until size -> raw
                    st.repeat == RepeatMode.ALL -> (raw + size) % size
                    else -> {
                        if (auto) _state.update { it.copy(playing = false, positionMs = it.durationMs) }
                        return
                    }
                }
            }
        }
        val nextItem = st.queue[nextIndex]
        playInternal(nextItem.track, st.queue, nextItem.itemId, 0L, true)
    }

    // ------------------------------------------------------------ 音频回调

    override fun onStarted() {
        val gen = generation
        if (activeAudioGen != gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen) return@launch
            startedGen = gen
            retryDepth = 0
            remoteSeekPending = false
            _state.update {
                it.copy(
                    playing = !pendingPause,
                    buffering = false,
                    bufferProgress = 1f,
                    durationMs = if (it.durationMs > 0L) it.durationMs else (it.current?.durationMs ?: 0L),
                    error = null,
                )
            }
            if (pendingPause) {
                audio.pause()
                pendingPause = false
            } else {
                val anchor = remoteStartAnchorMs
                remoteStartAnchorMs = null
                if (anchor != null) {
                    val lag = (Platform.nowEpochMs() - remoteStartAtEpochMs).coerceIn(0L, 8000L)
                    if (lag > 500L) {
                        val target = anchor + lag
                        remoteSeekPending = true
                        remoteSeekTargetMs = target
                        remoteSeekAtMs = Platform.nowEpochMs()
                        audio.seekTo(target)
                        _state.update { it.copy(positionMs = target) }
                    }
                }
            }
        }
    }

    override fun onProgress(positionMs: Long, durationMs: Long) {
        val gen = generation
        if (activeAudioGen != gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen) return@launch
            if (remoteSeekPending && abs(positionMs - remoteSeekTargetMs) <= 2500L) {
                remoteSeekPending = false
            }
            _state.update {
                val nextDuration = when {
                    durationMs > 0L -> durationMs
                    it.durationMs > 0L -> it.durationMs
                    else -> it.current?.durationMs ?: 0L
                }
                it.copy(
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = nextDuration,
                )
            }
        }
    }

    override fun onBuffering(progress: Float) {
        val gen = generation
        if (activeAudioGen != gen || startedGen == gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen || startedGen == gen) return@launch
            _state.update { it.copy(buffering = true, bufferProgress = progress.coerceIn(0f, 1f)) }
        }
    }

    override fun onEnded() {
        val gen = generation
        if (activeAudioGen != gen || startedGen != gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen || startedGen != gen) return@launch
            val ps = party?.state?.value
            if (ps != null && ps.inRoom) {
                val finishedItemId = _state.value.currentItemId
                _state.update { it.copy(playing = false, buffering = false) }
                // 只有房主向服务端上报自然播完（服务端按 fromItemId 幂等推进，多房主也不会连跳两首）。
                if (ps.isHost && finishedItemId.isNotBlank()) {
                    party?.roomNext(fromItemId = finishedItemId, auto = true)
                }
                return@launch
            }
            _state.update { it.copy(buffering = false) }
            advanceLocal(1, auto = true)
        }
    }

    override fun onError(message: String) {
        val gen = generation
        if (activeAudioGen != gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen) return@launch
            val st = _state.value
            val track = st.current
            if (track != null && retryDepth < 4 && looksLikeContentFailure(message)) {
                retryDepth++
                if (retryDepth == 1) {
                    urlCache.keys.removeAll { it.startsWith(track.key + "@") }
                    Log.i("audio 失败($message)，清掉地址缓存重试一次 id=${track.id}")
                    playInternal(track, st.queue, st.currentItemId, st.positionMs, autoPlay = true, keepQuality = true, isRetry = true)
                    return@launch
                }
                val next = nextLowerQuality(quality)
                if (next != null) {
                    Log.i("audio 失败($message)，音质 $quality -> $next 重试 id=${track.id}")
                    val was = qualityLabel(quality)
                    quality = next
                    _state.update { it.copy(quality = next) }
                    onNotice("${was}音源不可用，已改用${qualityLabel(next)}")
                    playInternal(track, st.queue, st.currentItemId, st.positionMs, autoPlay = true, keepQuality = true, isRetry = true)
                    return@launch
                }
            }
            _state.update { it.copy(playing = false, buffering = false, error = message) }
            onNotice(message)
        }
    }

    private fun looksLikeContentFailure(message: String): Boolean =
        message.contains("HTTP 4") || message.contains("HTTP 5") ||
            message.contains("下载失败") || message.contains("无法获取音频") || message.contains("网络连接失败") ||
            message.contains("音频解码失败") || message.contains("音频解码超时") || message.contains("音频格式暂不支持")

    private fun nextLowerQuality(current: String): String? {
        val order = listOf("lossless", "exhigh", "higher", "standard")
        val idx = order.indexOf(current.lowercase())
        if (idx < 0 || idx >= order.lastIndex) return null
        return order[idx + 1]
    }

    private fun qualityLabel(key: String): String = when (key.lowercase()) {
        "lossless" -> "无损"
        "exhigh" -> "极高"
        "higher" -> "较高"
        "standard" -> "标准"
        else -> key
    }

    override fun onPaused() {
        val gen = generation
        if (activeAudioGen != gen) return
        scope.launch {
            if (activeAudioGen != gen || generation != gen) return@launch
            _state.update { it.copy(playing = false) }
        }
    }

    // ------------------------------------------------------------ 一起听（服务端权威同步）

    override fun onEnterPartyRoom() {
        scope.launch {
            val st = _state.value
            if (localBackup == null) {
                localBackup = LocalSessionBackup(
                    current = st.current,
                    currentItemId = st.currentItemId,
                    queue = st.queue,
                    index = st.index,
                    durationMs = st.durationMs,
                    repeat = st.repeat,
                    shuffle = st.shuffle,
                )
            }
            lastAppliedPlaySeq = -1L
            remoteStartAnchorMs = null
            remoteSeekPending = false
            stopLocalPlaybackAndClear()
        }
    }

    override fun onLeavePartyRoom() {
        scope.launch {
            loadJob?.cancel()
            lyricsJob?.cancel()
            ++generation
            activeAudioGen = -1
            startedGen = -1
            audio.stop()
            lastAppliedPlaySeq = -1L
            remoteStartAnchorMs = null
            remoteSeekPending = false
            val backup = localBackup
            localBackup = null
            if (backup != null) {
                needsReloadOnResume = backup.current != null
                _state.update {
                    it.copy(
                        current = backup.current,
                        currentItemId = backup.currentItemId,
                        queue = backup.queue,
                        index = backup.index,
                        playing = false,
                        positionMs = 0L,
                        durationMs = backup.durationMs,
                        buffering = false,
                        bufferProgress = 0f,
                        error = null,
                        repeat = backup.repeat,
                        shuffle = backup.shuffle,
                        lyrics = Lyrics(emptyList()),
                        lyricsLoading = false,
                    )
                }
            } else {
                stopLocalPlaybackAndClear()
            }
        }
    }

    override fun onPartyNotice(message: String, isError: Boolean) {
        scope.launch {
            if (isError) onNotice(message) else onInfo(message)
        }
    }

    override fun applyRemoteSnapshot(snapshot: PartySnapshot) {
        // 统一收口到主线程 FIFO 队列执行，与本地切歌 / loadJob 彻底串行，杜绝跨线程状态竞态。
        scope.launch {
            applyRemoteSnapshotOnMain(snapshot)
        }
    }

    private fun applyRemoteSnapshotOnMain(snapshot: PartySnapshot) {
        applyingRemote = true
        try {
            val targetQueue = snapshot.queue
            val track = snapshot.track
            val itemId = snapshot.currentItemId
            if (track == null || itemId.isBlank() || targetQueue.isEmpty()) {
                loadJob?.cancel()
                lyricsJob?.cancel()
                ++generation
                activeAudioGen = -1
                startedGen = -1
                audio.stop()
                lastAppliedPlaySeq = snapshot.playSeq
                _state.update {
                    it.copy(
                        current = null,
                        currentItemId = "",
                        queue = targetQueue,
                        index = -1,
                        playing = false,
                        positionMs = 0L,
                        durationMs = 0L,
                        buffering = false,
                        bufferProgress = 0f,
                        error = null,
                        repeat = snapshot.repeat,
                        shuffle = snapshot.shuffle,
                        lyrics = Lyrics(emptyList()),
                        lyricsLoading = false,
                        qualityOptions = emptyList(),
                    )
                }
                return
            }

            val st = _state.value
            val idx = targetQueue.indexOfFirst { it.itemId == itemId }.coerceAtLeast(0)
            val trackOrPlayChanged = st.currentItemId != itemId ||
                (snapshot.playSeq > 0L && snapshot.playSeq != lastAppliedPlaySeq)

            if (trackOrPlayChanged) {
                lastAppliedPlaySeq = snapshot.playSeq
                _state.update { it.copy(repeat = snapshot.repeat, shuffle = snapshot.shuffle) }
                playInternal(track, targetQueue, itemId, snapshot.positionMs, snapshot.playing)
                if (snapshot.playing) {
                    remoteStartAnchorMs = snapshot.positionMs
                    remoteStartAtEpochMs = Platform.nowEpochMs()
                }
                return
            }

            if (st.queue != targetQueue || st.index != idx || st.repeat != snapshot.repeat || st.shuffle != snapshot.shuffle) {
                _state.update {
                    it.copy(
                        queue = targetQueue,
                        index = idx,
                        repeat = snapshot.repeat,
                        shuffle = snapshot.shuffle,
                    )
                }
            }

            if (snapshot.playing) {
                if (!st.playing) {
                    if (st.error != null) {
                        playInternal(track, targetQueue, itemId, snapshot.positionMs, autoPlay = true)
                        remoteStartAnchorMs = snapshot.positionMs
                        remoteStartAtEpochMs = Platform.nowEpochMs()
                        return
                    }
                    audio.resume()
                    _state.update { it.copy(playing = true) }
                }
                val drift = abs(st.positionMs - snapshot.positionMs)
                if (remoteSeekPending && Platform.nowEpochMs() - remoteSeekAtMs > 30_000L) {
                    remoteSeekPending = false
                }
                if (!st.buffering && !remoteSeekPending && drift > 1800L) {
                    remoteSeekPending = true
                    remoteSeekTargetMs = snapshot.positionMs
                    remoteSeekAtMs = Platform.nowEpochMs()
                    Log.i("party.seek pos=${snapshot.positionMs} drift=$drift")
                    audio.seekTo(snapshot.positionMs)
                    _state.update { it.copy(positionMs = snapshot.positionMs) }
                }
            } else {
                if (st.playing) audio.pause()
                _state.update { it.copy(playing = false, positionMs = snapshot.positionMs) }
            }
        } finally {
            applyingRemote = false
        }
    }

    // ------------------------------------------------------------ 生命周期

    fun release() {
        loadJob?.cancel()
        lyricsJob?.cancel()
        audio.release()
    }
}
