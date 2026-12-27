package app.listentogether.core

sealed interface Page {
    /** 舞台：正在播放 + 歌词，默认首页 */
    data object Stage : Page
    data object Home : Page
    data object Search : Page
    data object Party : Page
    data object Settings : Page
    data class PlaylistDetail(val playlist: Playlist) : Page
}

data class ToastMessage(
    val id: Long,
    val text: String,
    val kind: ToastKind = ToastKind.INFO,
)

enum class ToastKind { INFO, SUCCESS, ERROR }

enum class SearchKind { SONG, PLAYLIST }

data class SearchUiState(
    val query: String = "",
    val source: MusicSource = MusicSource.NETEASE,
    val kind: SearchKind = SearchKind.SONG,
    val results: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val searched: Boolean = false,
)

data class HomeUiState(
    val source: MusicSource = MusicSource.NETEASE,
    val playlists: List<Playlist> = emptyList(),
    val toplists: List<Playlist> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class PlaylistUiState(
    val playlist: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)
