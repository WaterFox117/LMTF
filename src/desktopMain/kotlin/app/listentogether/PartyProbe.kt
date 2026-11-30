package app.listentogether

import app.listentogether.core.AppConfig
import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import app.listentogether.core.net.Http
import app.listentogether.core.party.FirebasePartyService
import app.listentogether.core.party.PartyCommand
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.platform.Platform
import app.listentogether.core.platform.createHttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.File

/** 两实例云房间自检：gradlew partyProbe -Pconfig=<config.json> [-Pmode=direct|relay] */
fun main(args: Array<String>) {
    val path = args.firstOrNull().orEmpty()
    val raw = Json { ignoreUnknownKeys = true }.decodeFromString<AppConfig>(File(path).readText())
    val cfg = if (args.getOrNull(1) == "direct") raw.copy(firebaseRelayUrl = "") else raw
    println("db=${cfg.firebaseDatabaseUrl} relay=${cfg.firebaseRelayUrl} apiKey=${cfg.firebaseApiKey.length}")
    val http = Http(createHttpClient())

    class Recorder : PartyPlayback {
        val log = mutableListOf<String>()
        var last: PartySnapshot? = null
        override fun applyRemoteSnapshot(snapshot: PartySnapshot) {
            log.add("applyRemoteSnapshot track=${snapshot.track?.name} pos=${snapshot.positionMs} playing=${snapshot.playing}")
            last = snapshot
        }

        override fun handleRemoteCommand(command: PartyCommand) {
            log.add("handleRemoteCommand ${command.kind} track=${command.track?.name} pos=${command.positionMs} queue=${command.queue.size}")
        }

        override fun currentSnapshot(): PartySnapshot = last ?: PartySnapshot()
    }

    val hostRec = Recorder()
    val guestRec = Recorder()
    val host = FirebasePartyService(http)
    val guest = FirebasePartyService(http)
    host.updateCloudConfig(cfg.firebaseApiKey, cfg.firebaseDatabaseUrl, cfg.firebaseRelayUrl)
    guest.updateCloudConfig(cfg.firebaseApiKey, cfg.firebaseDatabaseUrl, cfg.firebaseRelayUrl)
    host.attach(hostRec)
    guest.attach(guestRec)

    val code = (200000..899999).random().toString()
    val songA = Track(source = MusicSource.NETEASE, id = "186016", name = "歌曲A", artists = "测试歌手", coverUrl = "https://p1.music.126.net/x.jpg", durationMs = 269000)
    val songB = Track(source = MusicSource.NETEASE, id = "347230", name = "歌曲B", artists = "测试歌手2", durationMs = 200000)

    runBlocking {
        println("host: " + host.host(0, "房主", code).fold({ it }, { it.message }))
        delay(1200)
        host.publish(
            PartySnapshot(
                track = songA,
                positionMs = 1234,
                playing = true,
                queue = listOf(songA, songB),
                atEpochMs = Platform.nowEpochMs(),
            ),
        )
        delay(2500)
        println("guest join: " + guest.join("", "客人", code).fold({ "ok" }, { it.message }))
        delay(3500)
        println("guest snapshot=" + guest.state.value.snapshot?.track?.name + " playing=" + guest.state.value.snapshot?.playing)
        println("guest applied=" + guestRec.log)

        // SSE 延迟测试：房主改状态后，客人多快能收到
        val beforeCount = guestRec.log.size
        val t0 = Platform.nowEpochMs()
        host.publish(
            PartySnapshot(
                track = songB,
                positionMs = 500,
                playing = true,
                queue = listOf(songB),
                atEpochMs = t0,
            ),
        )
        var waited = 0L
        while (guestRec.log.size == beforeCount && waited < 6000) {
            delay(50)
            waited = Platform.nowEpochMs() - t0
        }
        println("SSE 推送延迟: ${waited}ms (收到=${guestRec.log.size > beforeCount})")

        guest.requestPlayTrack(songB, listOf(songA, songB))
        delay(3000)
        println("host commands=" + hostRec.log)
        println("host state=" + host.state.value.snapshot?.track?.name + " members=" + host.state.value.members.size)
        println("guest state=" + guest.state.value.snapshot?.track?.name + " members=" + guest.state.value.members.size)
        guest.leave()
        host.leave()
        delay(800)
    }
}
