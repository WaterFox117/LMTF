package app.listentogether.core.player

import app.listentogether.core.Lyrics
import app.listentogether.core.Log
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.party.PartyCommand
import app.listentogether.core.party.PartyCommandKind
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.PlayerState
import app.listentogether.core.RepeatMode
import app.listentogether.core.Storage
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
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
import kotlin.math.abs

/**
 * 播放控制器：负责队列、取流、歌词、一起听同步。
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
    /** 第三方插件；为空表示没装插件。 */
    private val plugins: app.listentogether.core.plugin.PluginManager? = null,
) : AudioEngine.Listener, PartyPlayback {

    private val _state = MutableStateFlow(PlayerState(volume = initialVolume.coerceIn(0f, 1f)))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    init {
        // 插件注册的音频处理器直接交给音频引擎（PCM 后处理）
        runCatching { audio.setAudioProcessors(plugins?.audioProcessors().orEmpty()) }
    }

    var party: PartyService? = null
        private set

    private var loadJob: Job? = null
    private var lyricsJob: Job? = null
    private var generation = 0
    private var pendingPause = false
    private var applyingRemote = false
    private var quality: String = initialQuality.lowercase()
    private var defaultQuality: String = initialQuality.lowercase()
    private val urlCache = LinkedHashMap<String, Pair<String, Long>>()

    /** 一起听：房主快照里的目标位置，以及收到它的本地时间。出声后按这个补掉加载耗时。 */
    private var remoteStartAnchorMs: Long? = null
    private var remoteStartAtEpochMs: Long = 0L

    /**
     * 一起听：已经发出远端 seek，但播放线程还没真正落到目标位置。
     * 落点前不再跟快照继续 seek：无损 FLAC 边下边播时 seek 要从头顺序解码到目标位置，
     * 每 4 秒一次快照补充 seek 会把加载反复掐断，表现就是永远「缓冲中 0%」。
     */
    private var remoteSeekPending = false
    private var remoteSeekTargetMs = 0L
    private var remoteSeekAtMs = 0L

    /** 音质自动降级重试的次数：0 = 首次，1 = 换地址重试，2+ = 降档。 */
    private var retryDepth = 0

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

    /** 播放页里只对当前这首歌即时切音质（不改默认），保持进度重取流。 */
    fun switchQuality(value: String) {
        val track = _state.value.current ?: return
        val next = value.lowercase()
        if (next == quality) return
        quality = next
        urlCache.clear()
        _state.update { it.copy(quality = next) }
        Log.i("player.switchQuality=$next id=${track.id}")
        playInternal(track, _state.value.queue, _state.value.positionMs, autoPlay = true, keepQuality = true)
    }

    init {
        audio.setListener(this)
        audio.setVolume(initialVolume.coerceIn(0f, 1f))
        // 房主每 4 秒补发一次状态：客人中途卡顿/落后时能靠这份快照自己追回来，
        // 不然只有「换歌/暂停/跳转」才发，落后了永远没人纠正。
        scope.launch {
            while (true) {
                delay(4000)
                if (_state.value.playing) publish()
            }
        }
    }

    fun attachParty(partyService: PartyService) {
        party = partyService
    }

    // ------------------------------------------------------------ 对外操作

    fun playTrack(track: Track, queue: List<Track> = emptyList()) {
        if (requestGuestAction { party?.requestPlayTrack(track, queue) }) return
        playInternal(track, queue, 0L, true)
    }

    fun playAt(index: Int) {
        val st = _state.value
        val track = st.queue.getOrNull(index) ?: return
        if (requestGuestAction { party?.requestPlayTrack(track, st.queue) }) return
        playInternal(track, st.queue, 0L, true)
    }

    /**
     * 列表里点歌：如果这首歌已经在当前待播放列表里，直接在列表内切歌播放，不覆盖列表；
     * 不在列表里才把这一首作为新的单曲队列。
     */
    fun playFromList(track: Track) {
        val index = _state.value.queue.indexOfFirst { it.key == track.key }
        if (index >= 0) playAt(index) else playTrack(track)
    }

    /** 把歌曲加入待播放队列；房主直接加，客人按房主开放的权限发起请求。 */
    fun addToQueue(track: Track) {
        val ps = party?.state?.value
        if (ps != null && ps.inRoom && !ps.isHost) {
            if (!ps.allowGuestAddToQueue) {
                onNotice("房主还没有开放成员添加歌曲")
                return
            }
            if (_state.value.queue.any { it.key == track.key }) {
                onNotice("队列里已经有这首歌了")
                return
            }
            party?.requestAddToQueue(track)
            return
        }
        addToQueueLocal(track)
    }

    private fun addToQueueLocal(track: Track) {
        val st = _state.value
        if (st.current == null) {
            playInternal(track, listOf(track), 0L, true)
            return
        }
        if (st.queue.any { it.key == track.key }) {
            onNotice("队列里已经有这首歌了")
            return
        }
        _state.update { it.copy(queue = it.queue + track) }
        publish()
        Log.i("queue.add id=${track.id} size=${_state.value.queue.size}")
    }

    fun toggle() {
        val st = _state.value
        if (requestGuestAction { party?.requestToggle(!st.playing, st.positionMs) }) return
        if (st.current == null) {
            if (st.queue.isNotEmpty()) playInternal(st.queue[0], st.queue, 0L, true)
            return
        }
        if (st.playing) {
            audio.pause()
            _state.update { it.copy(playing = false) }
        } else {
            if (st.error != null) {
                playInternal(st.current, st.queue, st.positionMs, true)
            } else {
                audio.resume()
                _state.update { it.copy(playing = true) }
            }
        }
        publish()
    }

    fun next() {
        if (requestGuestAction { party?.requestNext() }) return
        advance(1)
    }

    fun previous() {
        if (requestGuestAction { party?.requestPrevious() }) return
        if (_state.value.positionMs > 3500L) {
            seekTo(0L)
        } else {
            advance(-1)
        }
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        if (requestGuestAction { party?.requestSeek(target) }) return
        audio.seekTo(target)
        _state.update { it.copy(positionMs = target) }
        publish()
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
        _state.update { it.copy(repeat = next) }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffle = !it.shuffle) }
    }

    fun removeFromQueue(index: Int) {
        val st = _state.value
        if (index !in st.queue.indices) return
        val newQueue = st.queue.toMutableList().apply { removeAt(index) }
        val newIndex = when {
            newQueue.isEmpty() -> -1
            index < st.index -> st.index - 1
            index == st.index -> st.index.coerceAtMost(newQueue.lastIndex)
            else -> st.index
        }
        _state.update { it.copy(queue = newQueue, index = newIndex) }
        publish()
    }

    fun clearQueue() {
        _state.update { it.copy(queue = emptyList(), index = -1) }
        publish()
    }

    fun setQueue(queue: List<Track>, index: Int = 0) {
        _state.update { it.copy(queue = queue, index = index.coerceIn(0, queue.lastIndex.coerceAtLeast(0))) }
        publish()
    }

    /** 登录态切换后丢掉该平台已解析的播放地址，避免退出后或换号后还拿旧账号的地址播放。 */
    fun forgetResolvedUrls(source: MusicSource) {
        urlCache.keys.removeAll { it.startsWith("${source.name}:") }
    }

    // ------------------------------------------------------------ 内部播放

    private fun playInternal(
        track: Track,
        queue: List<Track>,
        startMs: Long,
        autoPlay: Boolean,
        keepQuality: Boolean = false,
        /** 音质自动降级重试；为重试时不要清空重试计数。 */
        isRetry: Boolean = false,
    ) {
        // 本地主动换歌：把上一次一起听留下的对齐锚点丢掉，免得补到这次播放上
        if (!applyingRemote) remoteStartAnchorMs = null
        remoteSeekPending = false
        if (!isRetry) retryDepth = 0
        if (!keepQuality) quality = defaultQuality
        TrackMetaCache.remember(track)
        val q = if (queue.isEmpty()) listOf(track) else queue
        val idx = q.indexOfFirst { it.key == track.key }.let { if (it < 0) 0 else it }
        _state.update {
            it.copy(
                current = track,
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
        val gen = ++generation
        // 云房间只传身份时，队列里可能是一个没有歌名/封面的占位；播到它时补一次元信息。
        if (track.name.isBlank()) fillMetadata(track)
        publish()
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

        loadJob?.cancel()
        loadJob = scope.launch {
            val resolved = try {
                resolveUrl(track)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 被新的播放请求顶掉：静默退出，什么都不要提示，更不能降级成试听地址。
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
            audio.setVolume(_state.value.volume)
            val cache = runCatching { cachePath(track, resolved.format) }.getOrElse { error ->
                Log.e("cachePath 失败，改用数据目录根路径", error)
                val ext = if (resolved.format == "flac") "flac" else "mp3"
                storage.appDir() + "/cache/audio/" + track.source.name + "-" + track.id + "-$quality." + ext
            }
            Log.i("audio.play source=${track.source} id=${track.id} trial=${resolved.trial} cache=$cache")
            if (resolved.trial && track.fee != 0) {
                onNotice("当前账号只能试听这首歌（会员歌曲需要对应会员权益）")
            }
            runCatching { audio.play(resolved.url, cache, streamHeaders(track), startMs, autoPlay) }
                .onFailure { error ->
                    val msg = error.message ?: "播放器启动失败"
                    Log.e("audio.play 抛异常", error)
                    if (gen == generation) {
                        _state.update { it.copy(buffering = false, playing = false, error = msg) }
                        onNotice(msg)
                    }
                }
        }
    }

    /** 元信息缺失（云房间只传了身份）时按 ID 回查一次，回填当前曲和队列里的占位。 */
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
                if (st.current?.key != full.key) {
                    st
                } else {
                    st.copy(
                        current = full,
                        queue = st.queue.map { if (it.key == full.key) full else it },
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
        // 试听地址不缓存，否则接下来 3 分钟都会拿它当正式地址。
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
        // 音质一起进文件名：切档位会重新下载，MP3 / FLAC 也不会互相串用。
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
            // 内置歌词为空时问一遍插件提供的歌词源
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

    private fun advance(direction: Int, auto: Boolean = false) {
        val st = _state.value
        if (st.queue.isEmpty()) {
            if (auto) {
                _state.update { it.copy(playing = false) }
                publish()
            }
            return
        }
        if (st.repeat == RepeatMode.ONE && auto && direction > 0 && st.current != null) {
            // 当前播放线程已经走到结尾并退出，seek 不会再让它重新出声；直接从头重新播一遍。
            playInternal(st.current, st.queue, 0L, true, keepQuality = true)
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
                        if (auto) {
                            _state.update { it.copy(playing = false, positionMs = it.durationMs) }
                            publish()
                        }
                        return
                    }
                }
            }
        }
        val track = st.queue[nextIndex]
        playInternal(track, st.queue, 0L, true)
    }

    private fun requestGuestAction(action: () -> Unit): Boolean {
        val ps = party?.state?.value ?: return false
        if (!ps.inRoom || ps.isHost) return false
        if (!ps.allowGuestControl) {
            onNotice("房主还没有开放播放控制")
            return true
        }
        action()
        return true
    }

    private fun publish() {
        if (applyingRemote) return
        val ps = party?.state?.value ?: return
        if (!ps.inRoom || !ps.isHost) return
        party?.publish(buildSnapshot())
    }

    private fun buildSnapshot(): PartySnapshot {
        val st = _state.value
        return PartySnapshot(
            track = st.current,
            positionMs = st.positionMs,
            playing = st.playing,
            queue = st.queue,
            atEpochMs = Platform.nowEpochMs(),
        )
    }

    // ------------------------------------------------------------ 音频回调

    override fun onStarted() {
        retryDepth = 0
        remoteSeekPending = false
        _state.update { it.copy(playing = !pendingPause, buffering = false, bufferProgress = 1f, error = null) }
        if (pendingPause) {
            audio.pause()
            pendingPause = false
        } else {
            // 一起听：快照给的是「收到那一刻」的位置，解析播放地址 + 缓冲又花掉一段时间。
            // 出声后把这段时间补上，否则客人永远领先不了、一直慢半拍。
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
        publish()
    }

    override fun onProgress(positionMs: Long, durationMs: Long) {
        if (remoteSeekPending && abs(positionMs - remoteSeekTargetMs) <= 2500L) {
            remoteSeekPending = false
        }
        _state.update {
            it.copy(
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = if (durationMs > 0) durationMs else it.durationMs,
            )
        }
    }

    override fun onBuffering(progress: Float) {
        _state.update { it.copy(buffering = true, bufferProgress = progress.coerceIn(0f, 1f)) }
    }

    override fun onEnded() {
        advance(1, auto = true)
    }

    override fun onError(message: String) {
        val st = _state.value
        val track = st.current
        // 部分歌曲平台返回的是网页 / 403：先换一次新地址，再逐档降音质重试，
        // 别把「无损拿不到」直接变成「这首歌不能放」。
        if (track != null && retryDepth < 4 && looksLikeContentFailure(message)) {
            retryDepth++
            if (retryDepth == 1) {
                urlCache.keys.removeAll { it.startsWith(track.key + "@") }
                Log.i("audio 失败($message)，清掉地址缓存重试一次 id=${track.id}")
                playInternal(track, st.queue, st.positionMs, autoPlay = true, keepQuality = true, isRetry = true)
                return
            }
            val next = nextLowerQuality(quality)
            if (next != null) {
                Log.i("audio 失败($message)，音质 $quality -> $next 重试 id=${track.id}")
                val was = qualityLabel(quality)
                quality = next
                _state.update { it.copy(quality = next) }
                onNotice("${was}音源不可用，已改用${qualityLabel(next)}")
                playInternal(track, st.queue, st.positionMs, autoPlay = true, keepQuality = true, isRetry = true)
                return
            }
        }
        _state.update { it.copy(playing = false, buffering = false, error = message) }
        onNotice(message)
    }

    /**
     * 这些错误多半是「地址失效 / 下载被中断」，换地址或降档有机会成功。
     * 版权类的提示不在这里：那种歌换哪个档位都一样，逐级重试只是浪费时间。
     */
    private fun looksLikeContentFailure(message: String): Boolean =
        message.contains("HTTP 4") || message.contains("HTTP 5") ||
            message.contains("下载失败") || message.contains("无法获取音频") || message.contains("网络连接失败")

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
        _state.update { it.copy(playing = false) }
        publish()
    }

    // ------------------------------------------------------------ 一起听

    override fun applyRemoteSnapshot(snapshot: PartySnapshot) {
        val track = snapshot.track
        applyingRemote = true
        try {
            if (track == null) {
                audio.stop()
                _state.update { it.copy(current = null, playing = false, positionMs = 0L) }
                return
            }
            val st = _state.value
            val targetQueue = snapshot.queue.ifEmpty { listOf(track) }
            if (st.current?.key != track.key) {
                // 位置已经是「收到这一刻」的位置（服务端盖时间戳 / 客户端 normalize 都做了时间补偿），
                // 这里只需要记住它，等真正出声后再补上解析 + 缓冲花掉的时间。
                playInternal(track, targetQueue, snapshot.positionMs, snapshot.playing)
                if (snapshot.playing) {
                    remoteStartAnchorMs = snapshot.positionMs
                    remoteStartAtEpochMs = Platform.nowEpochMs()
                }
                return
            }
            if (st.queue.map { it.key } != targetQueue.map { it.key }) {
                val idx = targetQueue.indexOfFirst { it.key == track.key }
                _state.update { it.copy(queue = targetQueue, index = if (idx < 0) 0 else idx) }
            }
            if (snapshot.playing) {
                if (!st.playing) {
                    audio.resume()
                    _state.update { it.copy(playing = true) }
                }
                val drift = abs(st.positionMs - snapshot.positionMs)
                // 还没加载完（st.buffering）时别追快照：先把当前目标加载出来。
                // 已经发出过 seek 但落点前，也别再覆盖：等 onProgress 到达目标附近再继续追。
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
                if (st.playing) {
                    audio.pause()
                }
                _state.update { it.copy(playing = false, positionMs = snapshot.positionMs) }
            }
        } finally {
            applyingRemote = false
        }
    }

    override fun handleRemoteCommand(command: PartyCommand) {
        applyingRemote = true
        try {
            when (command.kind) {
                PartyCommandKind.PLAY_TRACK -> {
                    val track = command.track ?: return
                    applyingRemote = false
                    playInternal(track, command.queue, 0L, true)
                    publish()
                    return
                }
                PartyCommandKind.ADD_TRACK -> {
                    val track = command.track ?: return
                    applyingRemote = false
                    addToQueueLocal(track)
                    return
                }
                PartyCommandKind.TOGGLE -> {
                    if (command.playing) {
                        audio.resume()
                        _state.update { it.copy(playing = true, positionMs = command.positionMs) }
                    } else {
                        audio.pause()
                        _state.update { it.copy(playing = false, positionMs = command.positionMs) }
                    }
                }
                PartyCommandKind.SEEK -> {
                    audio.seekTo(command.positionMs)
                    _state.update { it.copy(positionMs = command.positionMs) }
                }
                PartyCommandKind.NEXT -> {
                    applyingRemote = false
                    advance(1)
                    publish()
                    return
                }
                PartyCommandKind.PREV -> {
                    applyingRemote = false
                    advance(-1)
                    publish()
                    return
                }
            }
        } finally {
            applyingRemote = false
        }
        publish()
    }

    override fun currentSnapshot(): PartySnapshot = buildSnapshot()

    // ------------------------------------------------------------ 生命周期

    fun release() {
        loadJob?.cancel()
        lyricsJob?.cancel()
        audio.release()
    }
}
