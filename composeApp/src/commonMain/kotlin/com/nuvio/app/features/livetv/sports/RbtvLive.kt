package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvClock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * RBTV+ (com.rblive.app) live games: the same live-match feed the RBTV+ app reads, decoded here
 * without its ad SDK. The feed is protobuf; stream URLs are ROT47-obfuscated and resolved per
 * stream. Every stream is a direct HLS playlist, so playback never opens a web page or a popup.
 */
internal object RbtvLive {
    const val SOURCE_ID = "rbtv:live"
    const val SOURCE_NAME = "RBTV+"

    private const val DATA_API = "https://apis-data10.tcpwe138stya.ru"
    private const val UA = "rbapp/--dg-snd-app-324/3.0.324/android_34_14/Google_Pixel_7_arm64/UTC/en"
    private const val ORIGIN = "https://www.rbtv77.com"
    private const val REFERER = "https://teagan01bp.mvksstick9uq6cprotection.cfd/"
    private val HEADERS = mapOf("user-agent" to UA, "origin" to ORIGIN, "referer" to REFERER)
    private fun playbackHeaders(custom: Map<String, String>): Map<String, String> =
        mutableMapOf("User-Agent" to UA, "Origin" to ORIGIN, "Referer" to REFERER).apply {
            custom.forEach { (name, value) ->
                keys.firstOrNull { it.equals(name, ignoreCase = true) }?.let { remove(it) }
                put(name, value)
            }
        }

    /** PBSportType values the feed knows. */
    private val SPORT_TYPES = listOf(1, 2, 3, 4, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 90)

    data class RbtvGame(
        val matchId: Long,
        val sportType: Int,
        val leagueName: String,
        val leagueLogo: String?,
        val homeName: String?,
        val awayName: String?,
        val homeLogo: String?,
        val awayLogo: String?,
        val homeScore: Int?,
        val awayScore: Int?,
        val status: Int,
        val startMs: Long,
        val hasStream: Boolean,
        val pageUrl: String?,
    ) {
        val state: GameState get() = when {
            status == 0 -> GameState.PRE
            status == 10000 -> GameState.POST
            status in 10001..10404 -> GameState.OFF
            else -> GameState.LIVE
        }
    }

    data class RbtvStream(
        val streamId: Long,
        val name: String,
        val siteType: Int,
        val url: String,
        val headers: Map<String, String>,
        val priority: Int,
        val matchId: Long = 0L,
    )

    private val versionLock = Mutex()
    @Volatile private var version: String = ""
    @Volatile private var versionAt: Long = 0L

    private suspend fun version(): String {
        val now = LiveTvClock.nowMs()
        if (version.isNotEmpty() && now - versionAt < 5 * 60_000L) return version
        return versionLock.withLock {
            if (version.isNotEmpty() && LiveTvClock.nowMs() - versionAt < 5 * 60_000L) return@withLock version
            val data = responseData(SportsPlatform.getBytes("$DATA_API/api/common/bs/home?sportType=1", HEADERS))
            val v = parseSignature(data)[100].orEmpty()
            if (v.isNotEmpty()) {
                version = v
                versionAt = LiveTvClock.nowMs()
            }
            v
        }
    }

    /** Every live and upcoming game the feed lists, across all its sports. */
    suspend fun fetchLive(): List<RbtvGame> = coroutineScope {
        val v = version()
        val results = SPORT_TYPES.map { type ->
            async {
                runCatching {
                    val data = responseData(SportsPlatform.getBytes("$DATA_API/sfver$v/api/match/live?language=0&sportType=$type&stream=true", HEADERS))
                    parseMatchLive(data)
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        val withStreams = results.flatMap { it.second }.toSet()
        results.flatMap { it.first }
            .distinctBy { it.matchId }
            .map { it.copy(hasStream = it.hasStream || it.matchId in withStreams) }
    }

    /** The playable streams of one game: match detail lists them, stream detail gives the URL. */
    suspend fun fetchStreams(game: RbtvGame): List<RbtvStream> {
        val v = version()
        val detail = responseData(SportsPlatform.getBytes("$DATA_API/sfver$v/api/match/detail?matchId=${game.matchId}&language=0&sportType=${game.sportType}&stream=true", HEADERS))
        val listed = parseMatchDetail(detail)
        val country = SportsPlatform.countryCode().ifBlank { "GB" }
        val continent = continentFor(country)
        return listed.mapNotNull { s ->
            runCatching {
                val raw = SportsPlatform.getBytes(
                    "$DATA_API/api/stream/detail?matchId=${game.matchId}&sportType=${game.sportType}&streamId=${s.streamId}&siteType=${s.siteType}&continent=$continent&country=$country&digit=snd",
                    HEADERS,
                )
                val resolved = parseStreamResp(responseData(raw)) ?: return@runCatching null
                val url = decodeStreamUrl(resolved.url)
                if (url.isBlank()) null else resolved.copy(url = url, name = resolved.name.ifBlank { s.name })
            }.getOrNull()
        }.sortedWith(compareByDescending<RbtvStream> { it.priority }.thenBy { it.streamId })
    }

    fun leagueId(sportType: Int): String = "rbtv/" + sportKey(sportType)

    fun toSportsEvent(game: RbtvGame): SportsEvent {
        val leagueId = leagueId(game.sportType)
        val home = game.homeName?.takeIf { it.isNotBlank() }
        val away = game.awayName?.takeIf { it.isNotBlank() }
        val title = when {
            home != null && away != null -> "$home v $away"
            home != null -> home
            away != null -> away
            else -> game.leagueName.ifBlank { "RBTV+ game" }
        }
        val state = game.state
        val homeScore = game.homeScore
        val awayScore = game.awayScore
        val homeSide = home?.let {
            side(leagueId, it, game.homeLogo, homeScore, home = true, winner = state == GameState.POST && (homeScore ?: 0) > (awayScore ?: 0))
        }
        val awaySide = away?.let {
            side(leagueId, it, game.awayLogo, awayScore, home = false, winner = state == GameState.POST && (awayScore ?: 0) > (homeScore ?: 0))
        }
        return SportsEvent(
            id = "rbtv:${game.matchId}",
            leagueId = leagueId,
            startMs = game.startMs,
            hasTime = true,
            state = state,
            title = title,
            subtitle = game.leagueName.takeIf { it.isNotBlank() },
            status = when (state) {
                GameState.LIVE -> "Live"
                GameState.POST -> "FT"
                GameState.OFF -> "Postponed"
                GameState.PRE -> null
            },
            statusCode = when (state) {
                GameState.LIVE -> "live"
                GameState.POST -> "final"
                GameState.OFF -> "postponed"
                GameState.PRE -> null
            },
            away = awaySide,
            home = homeSide,
            source = EventSource.RBTV,
        )
    }

    fun channelMatches(game: RbtvGame, streams: List<RbtvStream>): List<ChannelMatch> = streams.mapIndexed { i, s ->
        val label = s.name.ifBlank { "Stream ${i + 1}" }
        ChannelMatch(
            channel = LiveChannel(
                key = "rbtv:${game.matchId}:${s.streamId}",
                sourceId = SOURCE_ID,
                sourceName = SOURCE_NAME,
                name = "$SOURCE_NAME · $label",
                tvgId = null,
                tvgName = null,
                logo = game.leagueLogo,
                groupId = SOURCE_ID,
                group = SOURCE_NAME,
                number = 0,
                url = s.url,
                headers = playbackHeaders(s.headers),
            ),
            score = SportsAddonSource.ADDON_SCORE,
            how = MatchReason.FromAddon(SOURCE_NAME),
            program = null,
            quality = null,
            catchup = false,
        )
    }

    private fun side(leagueId: String, name: String, logo: String?, score: Int?, home: Boolean, winner: Boolean): Side =
        Side(
            team = TeamInfo(
                leagueId = leagueId,
                id = name,
                name = name,
                fullName = name,
                abbr = abbrOf(name),
                location = null,
                color = null,
                altColor = null,
                logo = logo?.takeIf { it.isNotBlank() },
            ),
            score = score?.toString(),
            record = null,
            winner = winner,
            home = home,
        )

    private fun abbrOf(name: String): String {
        val words = name.split(' ', '-', '.').filter { it.isNotBlank() }
        return when {
            words.size >= 2 -> words.take(3).joinToString("") { it.first().uppercase() }
            name.length <= 4 -> name.uppercase()
            else -> name.take(3).uppercase()
        }
    }

    private fun continentFor(country: String): String = when (country.uppercase()) {
        "US", "CA", "MX" -> "NA"
        "BR", "AR", "CL", "CO", "PE", "UY", "EC", "VE", "BO", "PY" -> "SA"
        "AU", "NZ", "FJ", "PG" -> "AU"
        "ZA", "NG", "KE", "GH", "EG", "MA", "DZ", "TN", "ET", "TZ", "UG" -> "AF"
        "CN", "JP", "KR", "IN", "ID", "TH", "VN", "PH", "MY", "SG", "PK", "BD", "HK", "TW", "SA", "AE", "QA", "IL", "TR", "IR", "IQ" -> "AS"
        else -> "EU"
    }

    // ------------------------------------------------------------------ protobuf

    private class ProtoReader(private val data: ByteArray, private var pos: Int = 0, private val end: Int = data.size) {
        fun hasMore(): Boolean = pos < end
        fun readTag(): Int = readVarint().toInt()
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) throw IllegalArgumentException("malformed varint")
            }
        }
        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            if (len < 0 || pos + len > end) throw IllegalArgumentException("malformed length")
            val out = data.copyOfRange(pos, pos + len)
            pos += len
            return out
        }
        fun readString(): String = readBytes().decodeToString()
        fun skip(wire: Int) {
            when (wire) {
                0 -> readVarint()
                1 -> pos += 8
                2 -> pos += readVarint().toInt()
                5 -> pos += 4
                else -> throw IllegalArgumentException("unsupported wire type $wire")
            }
        }
    }

    private fun responseData(bytes: ByteArray): ByteArray {
        val r = ProtoReader(bytes)
        var data = ByteArray(0)
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                10 -> if (tag and 7 == 2) data = r.readBytes() else r.skip(tag and 7)
                else -> r.skip(tag and 7)
            }
        }
        return data
    }

    private fun parseSignature(data: ByteArray): Map<Int, String> {
        val out = HashMap<Int, String>()
        val r = ProtoReader(data)
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag ushr 3 == 1 && tag and 7 == 2) {
                val e = ProtoReader(r.readBytes())
                var key = 0
                var value = ""
                while (e.hasMore()) {
                    val t = e.readTag()
                    when (t ushr 3) {
                        1 -> key = e.readVarint().toInt()
                        2 -> value = e.readString()
                        else -> e.skip(t and 7)
                    }
                }
                out[key] = value
            } else r.skip(tag and 7)
        }
        return out
    }

    private fun parseMatchLive(data: ByteArray): Pair<List<RbtvGame>, List<Long>> {
        val games = ArrayList<RbtvGame>()
        val streamMatchIds = ArrayList<Long>()
        val r = ProtoReader(data)
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> if (tag and 7 == 2) parseMatch(r.readBytes())?.let { games += it } else r.skip(tag and 7)
                2 -> if (tag and 7 == 2) parseStream(r.readBytes())?.let { if (it.matchId != 0L) streamMatchIds += it.matchId } else r.skip(tag and 7)
                else -> r.skip(tag and 7)
            }
        }
        return games to streamMatchIds
    }

    private fun parseMatch(data: ByteArray): RbtvGame? {
        val r = ProtoReader(data)
        var matchId = 0L
        var sportType = 0
        var startMs = 0L
        var status = 0
        var leagueName = ""
        var leagueLogo: String? = null
        var homeName: String? = null
        var awayName: String? = null
        var homeLogo: String? = null
        var awayLogo: String? = null
        var homeScore: Int? = null
        var awayScore: Int? = null
        var pageUrl: String? = null
        val contenders = ArrayList<Pair<String?, String?>>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> matchId = r.readVarint()
                2 -> sportType = r.readVarint().toInt()
                3 -> startMs = r.readVarint()
                4 -> status = r.readVarint().toInt()
                10 -> if (tag and 7 == 2) {
                    val l = parseLeague(r.readBytes())
                    leagueName = l.first
                    leagueLogo = l.second
                } else r.skip(tag and 7)
                19 -> r.readString()
                20 -> if (tag and 7 == 2) {
                    val c = parseContender(r.readBytes())
                    homeName = c.first
                    homeLogo = c.second
                } else r.skip(tag and 7)
                21 -> if (tag and 7 == 2) {
                    val c = parseContender(r.readBytes())
                    awayName = c.first
                    awayLogo = c.second
                } else r.skip(tag and 7)
                22 -> homeScore = r.readVarint().toInt()
                23 -> awayScore = r.readVarint().toInt()
                30 -> if (tag and 7 == 2) contenders += parseContender(r.readBytes()) else r.skip(tag and 7)
                85 -> pageUrl = r.readString()
                else -> r.skip(tag and 7)
            }
        }
        if (matchId == 0L) return null
        if (homeName.isNullOrBlank() && awayName.isNullOrBlank()) {
            val named = contenders.filter { !it.first.isNullOrBlank() }
            if (named.size >= 2) {
                homeName = named[0].first
                homeLogo = named[0].second
                awayName = named[1].first
                awayLogo = named[1].second
            } else if (named.size == 1) {
                homeName = named[0].first
                homeLogo = named[0].second
            }
        }
        return RbtvGame(
            matchId = matchId,
            sportType = sportType,
            leagueName = leagueName,
            leagueLogo = leagueLogo,
            homeName = homeName,
            awayName = awayName,
            homeLogo = homeLogo,
            awayLogo = awayLogo,
            homeScore = homeScore,
            awayScore = awayScore,
            status = status,
            startMs = startMs,
            hasStream = false,
            pageUrl = pageUrl,
        )
    }

    private fun parseLeague(data: ByteArray): Pair<String, String?> {
        val r = ProtoReader(data)
        var name = ""
        var logo: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                3 -> if (tag and 7 == 2) {
                    val n = parseNameMap(r.readBytes())
                    if (n.first == 0 || name.isEmpty()) name = n.second
                } else r.skip(tag and 7)
                4 -> logo = r.readString()
                else -> r.skip(tag and 7)
            }
        }
        return name to logo
    }

    private fun parseContender(data: ByteArray): Pair<String?, String?> {
        val r = ProtoReader(data)
        var name: String? = null
        var logo: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                2 -> name = r.readString()
                10 -> if (tag and 7 == 2) {
                    val t = parseTeam(r.readBytes())
                    if (name.isNullOrBlank()) name = t.first
                    logo = t.second
                } else r.skip(tag and 7)
                else -> r.skip(tag and 7)
            }
        }
        return name to logo
    }

    private fun parseTeam(data: ByteArray): Pair<String, String?> {
        val r = ProtoReader(data)
        var name = ""
        var logo: String? = null
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                3 -> if (tag and 7 == 2) {
                    val n = parseNameMap(r.readBytes())
                    if (n.first == 0 || name.isEmpty()) name = n.second
                } else r.skip(tag and 7)
                4 -> logo = r.readString()
                else -> r.skip(tag and 7)
            }
        }
        return name to logo
    }

    /** A map<int32, string> entry: 1 = language, 2 = name. */
    private fun parseNameMap(data: ByteArray): Pair<Int, String> {
        val r = ProtoReader(data)
        var key = 0
        var value = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> key = r.readVarint().toInt()
                2 -> value = r.readString()
                else -> r.skip(tag and 7)
            }
        }
        return key to value
    }

    private fun parseMatchDetail(data: ByteArray): List<RbtvStream> {
        val out = ArrayList<RbtvStream>()
        val r = ProtoReader(data)
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag ushr 3 == 2 && tag and 7 == 2) parseStream(r.readBytes())?.let { out += it } else r.skip(tag and 7)
        }
        return out
    }

    private fun parseStreamResp(data: ByteArray): RbtvStream? {
        val r = ProtoReader(data)
        while (r.hasMore()) {
            val tag = r.readTag()
            if (tag ushr 3 == 2 && tag and 7 == 2) return parseStream(r.readBytes())
            r.skip(tag and 7)
        }
        return null
    }

    private fun parseStream(data: ByteArray): RbtvStream? {
        val r = ProtoReader(data)
        var streamId = 0L
        var name = ""
        var url = ""
        var siteType = 0
        var priority = 0
        var matchId = 0L
        val headers = LinkedHashMap<String, String>()
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> streamId = r.readVarint()
                3 -> name = r.readString()
                4 -> url = r.readString()
                8 -> priority = r.readVarint().toInt()
                9 -> siteType = r.readVarint().toInt()
                20 -> if (tag and 7 == 2) {
                    val h = parseHeader(r.readBytes())
                    if (h.first.isNotEmpty()) headers[h.first] = h.second
                } else r.skip(tag and 7)
                50 -> matchId = r.readVarint()
                else -> r.skip(tag and 7)
            }
        }
        if (streamId == 0L && url.isEmpty() && matchId == 0L) return null
        return RbtvStream(streamId = streamId, name = name, siteType = siteType, url = url, headers = headers, priority = priority, matchId = matchId)
    }

    private fun parseHeader(data: ByteArray): Pair<String, String> {
        val r = ProtoReader(data)
        var key = ""
        var value = ""
        while (r.hasMore()) {
            val tag = r.readTag()
            when (tag ushr 3) {
                1 -> key = r.readString()
                2 -> value = r.readString()
                else -> r.skip(tag and 7)
            }
        }
        return key to value
    }

    // ------------------------------------------------------------------ stream URL

    /** The feed's stream URLs are ROT47 with an 8-character prefix. */
    fun decodeStreamUrl(raw: String): String {
        if (raw.length <= 8) return ""
        return rot47(raw).substring(8)
    }

    private fun rot47(s: String): String = buildString(s.length) {
        for (ch in s) {
            val c = ch.code
            append(if (c in 33..126) (((c + 14) % 94) + 33).toChar() else ch)
        }
    }

    private fun sportKey(sportType: Int): String = when (sportType) {
        1 -> "football"
        2 -> "basketball"
        3 -> "tennis"
        4 -> "baseball"
        6 -> "cricket"
        7 -> "moto"
        8 -> "rugby"
        9 -> "am-football"
        10 -> "aussie-rules"
        11 -> "hockey"
        12 -> "badminton"
        13 -> "volleyball"
        14 -> "fighting"
        15 -> "cycling"
        16 -> "handball"
        17 -> "golf"
        18 -> "darts"
        19 -> "athletics"
        else -> "other"
    }
}
