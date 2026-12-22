package com.nuvio.app.features.livetv.sports

import com.nuvio.app.features.livetv.ui.filterOrSame
import com.nuvio.app.features.livetv.model.BackupOrder
import com.nuvio.app.features.livetv.data.LiveTvDirs
import com.nuvio.app.features.livetv.data.LiveTvFiles
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.data.LiveTvRepository
import com.nuvio.app.features.livetv.data.NowNext
import com.nuvio.app.features.livetv.data.EpgStore
import com.nuvio.app.features.livetv.model.EpgProgram
import com.nuvio.app.features.livetv.data.VideoPlaying
import com.nuvio.app.features.livetv.model.LiveTvLoadReport
import com.nuvio.app.features.livetv.model.LiveChannel
import com.nuvio.app.features.livetv.model.LiveTvSettings
import com.nuvio.app.features.livetv.model.LiveUserState
import com.nuvio.app.features.livetv.model.LiveTvClock
import com.nuvio.app.features.livetv.parental.ParentalControls
import com.nuvio.app.features.livetv.player.LiveTvPlayback
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.iptv_sports_no_answer
import nuvio.composeapp.generated.resources.iptv_sports_scores_unreachable
import nuvio.composeapp.generated.resources.iptv_sports_shared_copy_not_yet
import nuvio.composeapp.generated.resources.iptv_sports_shared_copy_out_of_date
import nuvio.composeapp.generated.resources.livetv_sports_afcon_cant_qualify
import nuvio.composeapp.generated.resources.livetv_sports_afcon_in_place
import nuvio.composeapp.generated.resources.livetv_sports_afcon_qualified_finals
import nuvio.composeapp.generated.resources.livetv_sports_afcon_qualified_hosts
import nuvio.composeapp.generated.resources.livetv_sports_standings_group
import org.jetbrains.compose.resources.getString

/**
 * Everything behind the Sports hub: today's games from ESPN (refreshed every 30 seconds while
 * a game is on and you're looking, much less otherwise), sports found in your guide, and which
 * of your channels show each one. Kept on the device so the page opens straight away.
 *
 * The TV app's SportsRepository, on the phone's stores: Live TV's preferences hold the settings
 * and follows (under the TV's keys, so they sync through the Drive backup), the guide database
 * answers the channel search, and the saved feeds live in Live TV's files.
 */
@OptIn(FlowPreview::class)
internal object SportsRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = LiveTvPreferences
    private val liveRepo = LiveTvRepository
    private val feeds = SportsFeeds()
    private val matchCenterTables = SportsMatchCenterTables(feeds)
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube via TheSportsDB).
    private val videos = SportsVideos { feeds.dataRaw(it) }
    private val matcher = SportsMatcher()
    private const val DIR = LiveTvDirs.SPORTS

    // Sports on/off is chosen per profile (Settings → Menu & Features): the shared settings
    // carry the first profile's choice, and each other profile's own choice sits on top.
    val settings: StateFlow<SportsSettings> = combine(prefs.sportsSettingsJson, prefs.sportsShowInSidebar) { json, flag ->
        SportsSettings.fromJson(json).let { if (flag == null) it else it.copy(showInSidebar = flag) }
    }.stateIn(scope, SharingStarted.Eagerly, SportsSettings())

    val follows: StateFlow<SportsFollows> = prefs.sportsMineJson
        .map { SportsFollows.fromJson(it) }
        .stateIn(scope, SharingStarted.Eagerly, SportsFollows())

    /**
     * League Networks: the channels whose names say they're a league's own channel (NFL Network,
     * NBA TV…), by network id. Found by name only, so it's redone only when the channel list
     * changes; channels you've hidden or locked are left out.
     */
    val leagueNetworks: StateFlow<Map<String, List<LiveChannel>>> = combine(
        liveRepo.allDisplayChannels
            .distinctUntilChangedBy { list -> list.size to list.fold(0) { h, c -> h * 31 + c.name.hashCode() } }
            .map { LeagueNetworks.find(it) }
            .flowOn(Dispatchers.Default),
        prefs.userState,
        prefs.settings,
        prefs.sportsSettingsJson.map { SportsSettings.fromJson(it).includeHiddenGroups }.distinctUntilChanged(),
    ) { found, user, live, includeHidden ->
        found.mapValues { (_, list) ->
            list.filter { ch ->
                ch.key !in user.hiddenChannels && (includeHidden || ch.groupId !in user.hiddenGroups) && !user.hidesPlaylistOf(ch) &&
                    !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
                    !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
            }
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private class LeagueData(val events: List<SportsEvent>, val fetchedAt: Long, val error: String?)

    private val leagueData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** ESPN games from the day after tomorrow to a week ahead (updated a few times a day). */
    private val weekData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    private val fixtureData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /**
     * Leagues you follow or show on My Sports: a week ahead to five weeks ahead, and their last
     * race or round within [LEAGUE_BACK_DAYS] days, so a league that doesn't play every week
     * (Formula 1, the Champions League) still has its last results in its row.
     */
    private val aheadData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Followed teams' whole seasons from ESPN, by followed team key. */
    private val scheduleData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Non-league football (nuvio-data files): whole seasons, by league id. */
    private val tsdbData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    private val tsdbTeams = SyncMap<String, List<TeamInfo>>()
    /** The app's own leagues filled from the nuvio-data files (WWE, MotoGP…): league id -> TheSportsDB id. */
    @Volatile private var tsdbAlias: Map<String, String> = emptyMap()
    private val listingAliasIds = MutableStateFlow<Set<String>>(emptySet())
    val scheduledGuideLeagues: StateFlow<Set<String>> = listingAliasIds.asStateFlow()
    private fun fromTsdb(id: String) = id.startsWith("tsdb/") || id in tsdbAlias
    private fun tsdbFileId(id: String) = tsdbAlias[id] ?: id.removePrefix("tsdb/")
    /** Games of teams looked up on a table (their card), by team key: so their game pages open. */
    private val lookedUp = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Shows found in the guide, by day (the day's start). */
    private val guideCandidates = MutableStateFlow<Map<Long, List<SportsMatcher.GuideCandidate>>>(emptyMap())
    private val guideExclusions = follows.map { it.excludedGuideTitles }.distinctUntilChanged().map(::SportsGuideTitleExclusions)
    private val guideData = combine(guideCandidates, guideExclusions) { days, excluded ->
        val now = LiveTvClock.nowMs()
        days.mapValues { (_, candidates) -> matcher.guideEvents(candidates, excluded, now) }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** TheSportsDB's TV listings (nuvio-data's sportsdb/tv.json): channels in many countries, for [events]. */
    private val tvData = MutableStateFlow<List<TvListing>>(emptyList())
    private val tvCache = SportsTvListings.Cache()
    private val tvCountries = settings.map { SportsTvListings.countriesFor(it) }.distinctUntilChanged()

    /** TheSportsDB's live rugby (match minute), read while a rugby game is on: see [RugbyLive]. */
    private val rugbyLive = MutableStateFlow<RugbyLive.Snapshot?>(null)
    private var rugbyLiveReadAt = 0L

    /** RBTV+ live games (see [RbtvLive]), refreshed with the scores. */
    private val rbtvLive = MutableStateFlow<List<SportsEvent>>(emptyList())
    private val rbtvGames = MutableStateFlow<Map<String, RbtvLive.RbtvGame>>(emptyMap())
    private var rbtvReadAt = 0L
    private val _rbtvMatches = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    private val rbtvJobs = SyncMap<String, kotlinx.coroutines.Job>()

    private class EventInputs(
        val l: Map<String, LeagueData>, val w: Map<String, LeagueData>,
        val f: Map<String, LeagueData>, val g: Map<Long, List<SportsEvent>>, val t: Map<String, LeagueData>,
        val r: List<SportsEvent>,
    )

    private val guideAndRbtv = combine(guideData, rbtvLive) { g, r -> g to r }

    /** Every game and event on the page's days (a week back to a week ahead), before the TV listings. */
    private val plainEvents: StateFlow<List<SportsEvent>> = combine(
        combine(leagueData, weekData, fixtureData, guideAndRbtv, tsdbData) { l, w, f, gr, t -> EventInputs(l, w, f, gr.first, t, gr.second) },
        rugbyLive,
    ) { inputs, rugby ->
        val l = inputs.l; val w = inputs.w; val f = inputs.f; val g = inputs.g; val t = inputs.t
        val now = LiveTvClock.nowMs()
        val guide = mergeWrestlingAirings(g.values.flatten()).map { timed(it, now) }
        val from = dayStart(-DAYS_BACK - 1)
        val to = dayStart(DAYS_AHEAD + 2)
        val tsdbAll = t.values.flatMap { it.events }.filter { it.startMs in from until to }.map { timed(it, now) }
        // A league with TheSportsDB's schedule (WWE, MotoGP…) doesn't also take the older one.
        val tsdbLeagues = t.filterValues { it.events.isNotEmpty() }.keys
        val (tsdbNamed, tsdb) = tsdbAll.partition { it.home == null }
        // A scheduled event (sporting-events.org, TheSportsDB's races and shows) gives way to the
        // same event found in the guide: one of its league within 3 hours of its start (or, for
        // events with a date only, that day). Anything else in the guide doesn't hide it.
        val guideByLeague = guide.groupBy { it.leagueId }
        // Fights: only a listing of the same fight (both fighters named) counts as the same event;
        // the guide's general "Boxing" or another fight doesn't hide it. And when that listing has
        // already ended (a preview or early replay) while the fight is still on, the schedule's
        // entry is the one kept, so the fight shows as live with its own channels.
        val replacedGuide = HashSet<String>()
        val fixtures = (f.values.flatMap { it.events }.map { timed(it, now) }.filter { it.leagueId !in tsdbLeagues } + tsdbNamed).filter { fx ->
            val same = guideByLeague[fx.leagueId].orEmpty()
            if (fx.hasTime) {
                val near = same.filter { kotlin.math.abs(it.startMs - fx.startMs) <= 3 * HOUR || sameShowShifted(it, fx) }
                val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
                if (sides == null) near.isEmpty()
                else {
                    val sameFight = near.filter { gEv ->
                        val text = SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: ""))
                        sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                    }
                    val ended = sameFight.filter { it.state == GameState.POST && fx.state != GameState.POST }
                    if (sameFight.isNotEmpty() && ended.size == sameFight.size) { ended.forEach { replacedGuide += it.id }; true }
                    else sameFight.isEmpty()
                }
            }
            else {
                // A date only: anything of its league that day stands in for it, except for a fight
                // (a Zuffa card, say), which only gives way to a listing of the same fight.
                val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
                same.none { gEv ->
                    dayOf(gEv.startMs) == dayOf(fx.startMs) && (sides == null || SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: "")).let { text ->
                        sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                    })
                }
            }
        }
        // Rugby: ESPN's match minute stays at 1', so TheSportsDB's minute (or the half) instead.
        val espn = RugbyLive.fixAll(l.values.flatMap { it.events } + w.values.flatMap { it.events }, rugby, now)
        // A match ESPN lists, found again in the guide (or a schedule file) under a guide-only
        // league of the same sport, shows once: the ESPN one, with its score.
        val espnBySport = (espn + tsdb).filter { it.away != null && it.home != null }
            .groupBy { SportsCatalog.league(it.leagueId)?.sport }
        fun coveredByEspn(ev: SportsEvent): Boolean {
            val league = SportsCatalog.league(ev.leagueId) ?: return false
            if (league.espnPath != null) return false
            val same = espnBySport[league.sport] ?: return false
            val t = SportsCatalog.norm(ev.title + " " + (ev.subtitle ?: ""))
            return same.any { r ->
                kotlin.math.abs(r.startMs - ev.startMs) <= 3 * HOUR &&
                    listOfNotNull(r.away, r.home).any { sd -> SportsCatalog.norm(sd.team.name).trim().let { it.length >= 3 && t.contains(it) } }
            }
        }
        (espn + (fixtures + guide.filterNot { it.id in replacedGuide }).filterNot(::coveredByEspn) + tsdb + inputs.r).distinctBy { it.id }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The newest data, before Score Delay: only [events] reads it. */
    private val withChannels: StateFlow<List<SportsEvent>> = combine(plainEvents, tvData, tvCountries, TeamColors.version) { ev, tv, countries, _ ->
        val listed = runCatching { SportsTvListings.addChannels(ev, tv, countries, tvCache) }.getOrDefault(ev)
        // Each team in the same colours everywhere (see TeamColors).
        TeamColors.learnAll(listed)
        TeamColors.paintAll(listed)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Score Delay (Sports settings), see [SportsScoreDelay]. */
    private val scoreDelay = SportsScoreDelay()
    private val scoreDelayMs: StateFlow<Long> = settings.map { it.scoreDelaySeconds * 1_000L }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, settings.value.scoreDelaySeconds * 1_000L)
    /** Moves on when a held-back change is due, so it shows without waiting for new data. */
    private val delayTick = MutableStateFlow(0)

    /**
     * Every game and event on the page's days (a week back to a week ahead), with your country's
     * channels from the TV listings, and scores as late as Score Delay says.
     */
    val events: StateFlow<List<SportsEvent>> = combine(withChannels, scoreDelayMs, delayTick) { ev, delayMs, _ ->
        scoreDelay.apply(ev, delayMs, LiveTvClock.nowMs())
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * A scheduled or guide event's state from the clock: these were worked out once, when the
     * file or guide was read (schedule files only every 12 hours), so a fight read in the morning
     * never went live, and one read mid-card could stay live too long.
     */
    private fun timed(ev: SportsEvent, now: Long): SportsEvent {
        // Only events without two teams (fights, races, shows): a team game's state comes from its feed.
        if (ev.source == EventSource.ESPN || !ev.hasTime || ev.state == GameState.OFF || ev.home != null || ev.away != null) return ev
        val end = ev.endMs ?: return ev
        val state = when {
            now >= end -> GameState.POST
            now >= ev.startMs -> GameState.LIVE
            else -> GameState.PRE
        }
        return if (state == ev.state) ev else ev.copy(state = state)
    }

    /**
     * Everything we know, for My Sports: the page's days plus your teams' whole seasons and the
     * non-league seasons. A game in both counts once (the fresher copy, from the page's days).
     */
    val known: StateFlow<List<SportsEvent>> = combine(
        combine(events, scheduleData, tsdbData, aheadData, lookedUp) { ev, s, t, a, lu ->
            val seen = HashSet<String>(ev.size * 2)
            ev.forEach { seen += dedupeKey(it) }
            val extra = (a.values.flatMap { it.events } + s.values.flatMap { it.events } + t.values.flatMap { it.events } + lu.values.flatMap { it.events })
                .filter { seen.add(dedupeKey(it)) }
            ev + extra
        },
        TeamColors.version
    ) { all, _ ->
        // Games further ahead come from team schedules and season files, which often have no
        // colours: the same ones as the page's own days and the rest of the app.
        TeamColors.learnAll(all)
        TeamColors.paintAll(all)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val listingModes = follows.map { f ->
        f.listingSources.filterValues { it != SportsListingSource.BOTH }
    }.distinctUntilChanged()

    /** Raw cards omitted by the combined list are restored only for explicit source choices. */
    private val listingContext: StateFlow<List<SportsEvent>> = combine(fixtureData, tsdbData, guideData, listingModes) { fixtures, tsdb, guide, selected ->
        if (selected.isEmpty()) emptyList() else {
            val scheduled = selected.filterValues { it == SportsListingSource.SCHEDULE }.keys.flatMap { id ->
                if (tsdb[id]?.events?.isNotEmpty() == true) emptyList() else fixtures[id]?.events.orEmpty()
            }
            scheduled + guide.values.flatten().filter { selected[it.leagueId] == SportsListingSource.GUIDE }
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Extra listing context leaves the repository's raw events and known/matching contract intact. */
    val listingKnown: StateFlow<List<SportsEvent>> = combine(known, listingContext) { all, context ->
        SportsEventListings.withContext(all, context, LiveTvClock.nowMs())
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Saved reminder IDs keep their matching context even when their cards are hidden again. */
    private val reminderContext = combine(fixtureData, guideData,
        follows.map { it.reminders.mapTo(HashSet()) { reminder -> reminder.eventId } }.distinctUntilChanged()
    ) { fixtures, guides, ids ->
        if (ids.isEmpty()) emptyList() else fixtures.values.flatMap { data -> data.events.filter { it.id in ids } } +
            guides.values.flatMap { list -> list.filter { it.id in ids } }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val openedListingIds = MutableStateFlow<Set<String>>(emptySet())
    /** Only newly exposed cached IDs absent the raw lists need this extra matching context. */
    private val openedContext = combine(openedListingIds, events, known, fixtureData, guideData) { ids, current, known, fixtures, guides ->
        if (ids.isEmpty()) emptyList() else {
            val present = current.mapTo(HashSet()) { it.id }.apply { known.forEach { add(it.id) } }
            val missing = ids - present
            if (missing.isEmpty()) emptyList() else fixtures.values.flatMap { data -> data.events.filter { it.id in missing } } +
                guides.values.flatMap { list -> list.filter { it.id in missing } }
        }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun listingMatchEvents(now: Long, guideContext: (() -> List<SportsEvent>)? = null): List<SportsEvent> {
        val mine = follows.value
        val opened = openedContext.value
        if (mine.listingSources.values.none { it != SportsListingSource.BOTH } && mine.reminders.isEmpty() && opened.isEmpty()) return events.value
        return SportsEventListings.forMatching(events.value,
            SportsEventListings.withContext(known.value, listingContext.value + reminderContext.value + opened, now),
            mine, settings.value, now, guideContext?.invoke() ?: guideData.value.values.flatten(), opened.mapTo(HashSet()) { it.id })
    }

    private fun sameShowShifted(guide: SportsEvent, fx: SportsEvent): Boolean {
        if (SportsCatalog.league(fx.leagueId)?.sport != Sport.WRESTLING) return false
        if (kotlin.math.abs(guide.startMs - fx.startMs) > 30 * HOUR) return false
        val a = SportsCatalog.norm(wrestlingHeadline(guide.title)).trim()
        val b = SportsCatalog.norm(wrestlingHeadline(fx.title)).trim()
        return a.length >= 3 && b.length >= 3 && (a == b || a.contains(b) || b.contains(a))
    }

    /** One wrestling show aired at different times: one entry, at the earliest airing, with every channel. */
    private fun mergeWrestlingAirings(guide: List<SportsEvent>): List<SportsEvent> {
        val (wrestling, rest) = guide.partition { SportsCatalog.league(it.leagueId)?.sport == Sport.WRESTLING }
        if (wrestling.size < 2) return guide
        val out = ArrayList<SportsEvent>(wrestling.size)
        val byShow = wrestling.groupBy { it.leagueId + "|" + SportsCatalog.norm(wrestlingHeadline(it.title)).trim() }
        for ((_, airings) in byShow) {
            var run = ArrayList<SportsEvent>()
            fun flush() {
                if (run.isEmpty()) return
                val first = run.first()
                out += if (run.size == 1) first else first.copy(
                    state = if (run.any { it.state == GameState.LIVE }) GameState.LIVE else first.state,
                    guideHits = run.flatMap { it.guideHits }.distinctBy { (key, p) -> key + "|" + p.startMs },
                    endMs = run.mapNotNull { it.endMs }.maxOrNull() ?: first.endMs,
                    subtitle = first.subtitle ?: run.firstNotNullOfOrNull { it.subtitle },
                    word = first.word ?: run.firstNotNullOfOrNull { it.word }
                )
                run = ArrayList()
            }
            for (ev in airings.sortedBy { it.startMs }) {
                if (run.isNotEmpty() && ev.startMs - run.first().startMs > 12 * HOUR) flush()
                run += ev
            }
            flush()
        }
        return rest + out
    }

    private fun dedupeKey(ev: SportsEvent): String = ev.espnId?.let { "e:$it" } ?: ev.id

    private val _matches = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    private val visibleChannelMatches = combine(_matches, guideExclusions) { matches, excluded ->
        excluded.visibleMatches(matches)
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val _addonLive = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    private val channelRanking = prefs.settings.map(BackupOrder::ranking).distinctUntilChanged()
    /**
     * Event id -> the channels showing it, best first, with your "Channels from" region's
     * channels moved up (done here, on what's already matched: changing the region is instant).
     */
    val matches: StateFlow<Map<String, List<ChannelMatch>>> = combine(
        visibleChannelMatches,
        settings.map { it.channelRegion }.distinctUntilChanged(),
        _addonLive,
        _rbtvMatches,
        channelRanking,
    ) { channels, region, addon, rbtv, ranking ->
        val extraAll = if (rbtv.isEmpty()) addon else HashMap(addon).apply {
            for ((id, list) in rbtv) if (list.isNotEmpty()) put(id, get(id).orEmpty() + list)
        }
        val m = if (ranking == null && region.isBlank()) channels else channels.mapValues { (_, list) ->
            ChannelRegions.regionFirst(orderSportsMatches(list, ranking), region)
        }
        // Keep addons after your playlist channels until you customize Channel Order.
        if (extraAll.isEmpty()) m else HashMap(m).apply {
            for ((id, extra) in extraAll) if (extra.isNotEmpty()) {
                put(id, if (ranking == null) m[id].orEmpty() + extra else
                    ChannelRegions.regionFirst(orderSportsMatches(channels[id].orEmpty() + extra, ranking), region))
            }
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    // ---- games from the sports addons you have installed (see SportsAddonSource)

    private val _addonVod = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their replays and highlights from your sports addons. */
    val vodMatches: StateFlow<Map<String, List<ChannelMatch>>> = _addonVod.asStateFlow()
    private val _vodAddons = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Finished games, once looked for: event id -> names of your addons that offer replays at all (empty: none). */
    val vodAddons: StateFlow<Map<String, List<String>>> = _vodAddons.asStateFlow()
    private val _suggestNuvioSports = MutableStateFlow(false)
    /** Nuvio Live Sports isn't installed: a finished game with no replays recommends it. */
    val suggestNuvioSports: StateFlow<Boolean> = _suggestNuvioSports.asStateFlow()
    private val addonJobs = mutableMapOf<String, kotlinx.coroutines.Job>()

    /**
     * A game page opened: look for it in your sports addons (live streams, or for a finished game its
     * replays and highlights). Nothing is asked until a game is opened; while it's open and nothing
     * is found yet, it looks again every minute and a half (streams appear close to the start).
     */
    fun openGame(ev: SportsEvent) {
        openedListingIds.update { it + ev.id }
        addonJobs.remove(ev.id)?.cancel()
        lookForVideos(ev)
        findChannelsNow(ev)
        if (ev.source == EventSource.RBTV) lookForRbtvStreams(ev)
        // Replays found for this game a few minutes ago at most: no need to ask again.
        if (ev.state == GameState.POST && _addonVod.value[ev.id]?.isNotEmpty() == true &&
            LiveTvClock.nowMs() - (vodAt.value[ev.id] ?: 0L) < VOD_FRESH_MS
        ) return
        addonJobs[ev.id] = scope.launch {
            var round = 0
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val got = lookInAddons(ev)
                if (ev.state == GameState.POST || got || ++round >= 20) break
                delay(90_000L)
            }
        }
    }

    private val vodAt = MutableStateFlow<Map<String, Long>>(emptyMap())

    // ---- official videos (see SportsVideos)

    private val _videos = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their official highlights, recaps and condensed games. */
    val videoMatches: StateFlow<Map<String, List<ChannelMatch>>> = _videos.asStateFlow()
    private val videoAt = SyncMap<String, Long>()
    private val videoJobs = SyncMap<String, kotlinx.coroutines.Job>()

    /** A finished game's official videos, looked for once (again after a while: they keep coming for a few hours). */
    private fun lookForVideos(ev: SportsEvent) {
        if (ev.state != GameState.POST) return
        val at = videoAt[ev.id]
        val fresh = if (_videos.value[ev.id].isNullOrEmpty()) VIDEO_EMPTY_FRESH_MS else VIDEO_FRESH_MS
        if (at != null && LiveTvClock.nowMs() - at < fresh) return
        if (videoJobs[ev.id]?.isActive == true) return
        videoJobs[ev.id] = scope.launch {
            try {
                val espn = runCatching { summaryFor(ev)?.videos }.getOrNull().orEmpty()
                val found = videos.find(ev, espn).map { SportsVideos.match(it) }
                _videos.update { it + (ev.id to found) }
                videoAt[ev.id] = LiveTvClock.nowMs()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                _videos.update { if (it.containsKey(ev.id)) it else it + (ev.id to emptyList()) }
            } finally {
                videoJobs.remove(ev.id)
            }
        }
    }

    /** A picked video ready to play (NHL's and YouTube's links are worked out now); null: it can't be. */
    suspend fun playableVideo(ch: LiveChannel): LiveChannel? =
        if (SportsVideos.needsResolving(ch)) videos.playable(ch) else ch

    /** Official videos found: asked again after half an hour (more get added for a few hours). */
    private const val VIDEO_FRESH_MS = 30 * 60_000L
    /** None found yet: asked again after five minutes. */
    private const val VIDEO_EMPTY_FRESH_MS = 5 * 60_000L

    /** One look through your sports addons for [ev], shown add-on by add-on as each answers; true when something was found. */
    private suspend fun lookInAddons(ev: SportsEvent): Boolean {
        fun show(found: SportsAddonSource.Found, done: Boolean) {
            if (done || found.live.isNotEmpty()) _addonLive.update { it + (ev.id to found.live) }
            if (done || found.vod.isNotEmpty()) _addonVod.update { it + (ev.id to found.vod) }
            _vodAddons.update { it + (ev.id to found.vodAddons) }
            _suggestNuvioSports.value = found.suggestNuvioSports
        }
        val found = try {
            SportsAddonSource.find(ev) { show(it, false) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (found != null) {
            show(found, true)
            if (ev.state == GameState.POST) vodAt.update { it + (ev.id to LiveTvClock.nowMs()) }
        } else if (ev.state == GameState.POST) {
            // Couldn't ask: show the "nothing found" text rather than "looking" forever.
            _addonVod.update { it + (ev.id to emptyList()) }
        }
        return found != null && (found.live.isNotEmpty() || found.vod.isNotEmpty())
    }

    /** Replays found this recently aren't asked for again when the game is opened. */
    private const val VOD_FRESH_MS = 10 * 60_000L

    /** The game page was closed: stop looking. */
    fun closeGame(eventId: String) {
        openedListingIds.update { it - eventId }
        addonJobs.remove(eventId)?.cancel()
        findJobs.remove(eventId)?.cancel()
        rbtvJobs.remove(eventId)?.cancel()
    }

    /** Whether the game's page is open now. */
    fun isGameOpen(eventId: String): Boolean = eventId in openedListingIds.value

    private val findJobs = SyncMap<String, kotlinx.coroutines.Job>()

    /**
     * A game that's on (or coming up) with no channel yet was opened: look for its channels right
     * now, on their own, instead of waiting for the next full search (which can be ten minutes
     * off), and keep looking every minute while its page is open (as on the TV).
     */
    fun findChannelsNow(ev: SportsEvent) {
        if (ev.state == GameState.POST || !ev.hasTime) return
        if (ev.startMs > LiveTvClock.nowMs() + SportsMatcher.AHEAD_MS) return
        if (!_matches.value[ev.id].isNullOrEmpty()) return
        if (findJobs[ev.id]?.isActive == true) return
        findJobs[ev.id] = scope.launch {
            var round = 0
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val found = try {
                    findChannelsForGame(ev) > 0
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
                if (found || ++round >= 10 || !isGameOpen(ev.id)) break
                delay(60_000L)
            }
        }
    }

    private val backupOn: StateFlow<Boolean> = prefs.settings.map { it.autoBackupChannel }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, true)

    /**
     * The next channel for the game [failedKey] is showing: its other copies (FHD, HD, SD) first,
     * then the other channels sure to be showing it, in the game page's order (your region first).
     */
    private fun nextChannelForGame(failedKey: String, tried: Set<String>): LiveChannel? {
        if (!backupOn.value) return null
        val now = LiveTvClock.nowMs()
        val evs = events.value.associateBy { it.id }
        val list = matches.value.entries.firstOrNull { (id, l) ->
            val ev = evs[id] ?: return@firstOrNull false
            val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 15 * MINUTE)
            on && l.any { it.channel.key == failedKey && (it.sure || it.score >= 150) }
        }?.value ?: return null
        val failed = list.first { it.channel.key == failedKey }
        val copyKey = SportsMatcher.copyKey(failed.channel)
        val left = list.filter { it.channel.key != failedKey && it.channel.key !in tried }
        val copies = left.filter { SportsMatcher.copyKey(it.channel) == copyKey }
        val others = left.filter { (it.sure || it.score >= 150) && it !in copies }
        return (copies + others).firstOrNull()?.channel
    }

    /**
     * The game [channelKey] is showing now (live, or starting within 15 minutes) and every
     * channel sure to be showing it: your own first, then streams from your sports addons. For
     * the player's Backups list. Null when the channel isn't showing a game.
     */
    fun liveGameOn(channelKey: String): SportsWatchGame? {
        val now = LiveTvClock.nowMs()
        val evs = events.value.associateBy { it.id }
        val all = matches.value
        fun strong(list: List<ChannelMatch>) = list.filter { it.sure || it.score >= 150 }
        // The game you started this channel from on its game page (any stream, guide or not).
        SportsLive.picked.value?.takeIf { it.first == channelKey }?.let { (_, id) ->
            evs[id]?.takeIf { it.state == GameState.LIVE }?.let { return SportsWatchGame(it, strong(all[id].orEmpty())) }
        }
        for ((id, list) in all) {
            val ev = evs[id] ?: continue
            val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 15 * MINUTE)
            if (!on || list.none { it.channel.key == channelKey && (it.sure || it.score >= 150) }) continue
            return SportsWatchGame(ev, strong(list))
        }
        // A channel the Sports page lists under only one live game (no guide to be sure of).
        SportsLive.cardByChannel.value[channelKey]?.takeIf { it.state == GameState.LIVE }?.let { ev ->
            return SportsWatchGame(ev, strong(all[ev.id].orEmpty()))
        }
        return null
    }

    private val liveLookAt = MutableStateFlow<Map<String, Long>>(emptyMap())

    /**
     * A game is playing in the player: look in your sports addons for its live streams too, so
     * they show in the Backups list (and the automatic switch can reach them). At most every
     * [LIVE_LOOK_MS] per game, only while it's live or about to start, and not while its game
     * page is already looking.
     */
    fun lookForLiveStreams(eventId: String) {
        val ev = events.value.firstOrNull { it.id == eventId } ?: return
        val now = LiveTvClock.nowMs()
        if (!(ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 30 * MINUTE))) return
        if (addonJobs[eventId]?.isActive == true) return
        var go = false
        liveLookAt.update { m ->
            if (now - (m[eventId] ?: 0L) < LIVE_LOOK_MS) m.also { go = false }
            else { go = true; m.filterValues { now - it < 6 * 60 * MINUTE } + (eventId to now) }
        }
        if (go) scope.launch { lookInAddons(ev) }
    }

    private const val LIVE_LOOK_MS = 3 * 60_000L

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _matching = MutableStateFlow(false)
    /** Looking through your channels and guide (the first time takes a few seconds). */
    val matching: StateFlow<Boolean> = _matching.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null)
    /** Something went wrong getting scores (shown quietly on the page). */
    val problem: StateFlow<String?> = _problem.asStateFlow()
    private val _updatedAt = MutableStateFlow(0L)
    val updatedAt: StateFlow<Long> = _updatedAt.asStateFlow()

    private val viewers = MutableStateFlow(0)
    private val matchCenterLeagues = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val foreground = MutableStateFlow(true)
    /** Live scores are being watched in the background (a team you follow is playing, see [SportsLiveWatch]). */
    private val watching = MutableStateFlow(false)
    /** The games saved last time have been read back (see [awaitSaved]). */
    private val cacheReady = MutableStateFlow(false)
    private val kick = MutableStateFlow(0)
    @Volatile private var started = false

    /** Starts the background updates (once). Called by the app as it starts. */
    fun start() {
        if (started) return
        started = true
        LiveTvPlayback.gameFailover = { key, tried -> nextChannelForGame(key, tried) }
        watchDelayedScores()
        // A game picked to watch, or streams found in your sports add-ons: the channel list's
        // score and the player's game info follow them straight away.
        scope.launch {
            combine(_addonLive, SportsLive.picked) { _, _ -> Unit }.collect { runCatching { rebuildLiveScores() } }
        }
        scope.launch {
            // The Sports page's own leagues (yours and your region's) first, so the page has
            // something to show sooner; everything else after.
            val first = runCatching {
                val f = SportsFollows.fromJson(prefs.sportsMineJson.first())
                val st = SportsSettings.fromJson(prefs.sportsSettingsJson.first())
                    .copy(showInSidebar = prefs.sportsShowInSidebarNow())
                SportsCatalog.leagues.filter { it.espnPath != null && (isMine(it, f) || SportsCatalog.shown(it, st)) }.map { it.id }.toSet()
            }.getOrDefault(emptySet())
            val t0 = LiveTvClock.nowMs()
            runCatching { withContext(Dispatchers.Default) { leagueData.update { it + readSavedScores(first) } } }
            // Everything you follow, as last saved (weeks ahead and seasons of your leagues, last
            // week's results, your teams' seasons): My Sports rows like UFC's or F1's show at once.
            runCatching {
                withContext(Dispatchers.Default) {
                    val mine = SportsFollows.fromJson(prefs.sportsMineJson.first())
                    val saved = readSavedAhead(mine)
                    // Anything fetched meanwhile is newer than the saved copy.
                    if (saved.isNotEmpty()) aheadData.update { saved + it }
                    readSavedMine(mine)
                }
            }
            val tFirst = LiveTvClock.nowMs()
            // The other leagues' saved scores (well over a hundred files) are read when something
            // needs them (the Sports page, a Home Sports row, a followed game, a game picked to
            // watch) or a few minutes after the app opened, not at start-up: that read took the
            // processor and memory the first screen needed.
            awaitOtherLeaguesWanted()
            runCatching { withContext(Dispatchers.Default) { loadCache(skip = first) } }
            cacheReady.value = true
            LiveTvLoadReport.add(
                "Sports: saved scores read in ${LiveTvLoadReport.seconds(LiveTvClock.nowMs() - t0)} s (${leagueData.value.size} leagues; " +
                    "${first.size} of the page's own in ${LiveTvLoadReport.seconds(tFirst - t0)} s)"
            )
            runCatching { updateLoop() }
        }
        scope.launch { runCatching { matchLoop() } }
    }

    /** A Home Sports row is shown (or a reminder woke the app): every league's saved scores are wanted now. */
    fun wantAllSavedScores() { otherLeaguesWanted.value = true }

    private val otherLeaguesWanted = MutableStateFlow(false)

    private suspend fun awaitOtherLeaguesWanted() {
        val t0 = LiveTvClock.nowMs()
        while (viewers.value == 0 && !otherLeaguesWanted.value && !followedGameOn() && SportsLive.picked.value == null &&
            !com.nuvio.app.features.livetv.AppSettled.settledFor(OTHER_LEAGUES_AFTER_HOME, OTHER_LEAGUES_FALLBACK)
        ) {
            withTimeoutOrNull(1_000) { combine(viewers, otherLeaguesWanted) { v, w -> v > 0 || w }.first { it } }
        }
        val waited = LiveTvClock.nowMs() - t0
        if (waited > 1_000) LiveTvLoadReport.add("Sports: other leagues' saved scores read ${waited / 1000} s after start-up")
    }

    /** A team you follow (with Scoring Alerts) or a game you asked alerts for is about to start or playing. */
    private fun followedGameOn(): Boolean {
        val f = follows.value
        val alerts = settings.value.scoringAlerts && f.teams.isNotEmpty()
        val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
        if (!alerts && picked.isEmpty()) return false
        val now = LiveTvClock.nowMs()
        return (leagueData.value.values + weekData.value.values).any { d ->
            d.events.any { ev ->
                ev.hasTime && ev.state != GameState.POST && now >= ev.startMs - 5 * MINUTE && now < ev.startMs + 4 * HOUR &&
                    (ev.id in picked || (alerts && ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) }))
            }
        }
    }

    /** The Sports page (or a game) is on screen: keep scores fresh. */
    fun setViewing(on: Boolean) {
        viewers.update { (it + if (on) 1 else -1).coerceAtLeast(0) }
        if (on) {
            liveRepo.ensureLoaded(updateCheckDelayMs = 20_000)
            kick.value++
            // Nothing matched yet, one was put off (app away, video playing), or the last is hours old.
            if (_matches.value.isEmpty() || matchMissed || LiveTvClock.nowMs() - lastMatchAt > SAFETY_ROUND) kickMatch("Sports page opened")
        }
    }

    /** Keep the open Match Center's league fresh while the current player stays mounted. */
    internal fun acquireMatchCenter(leagueId: String): AutoCloseable {
        start()
        matchCenterLeagues.update { it + (leagueId to ((it[leagueId] ?: 0) + 1)) }
        kick.update { it + 1 }
        val closed = atomic(false)
        return AutoCloseable {
            if (closed.compareAndSet(expect = false, update = true)) matchCenterLeagues.update { leagues ->
                val remaining = (leagues[leagueId] ?: 0) - 1
                if (remaining > 0) leagues + (leagueId to remaining) else leagues - leagueId
            }
        }
    }

    /**
     * Starts the updates if they aren't running and waits (a few seconds at most) for the games
     * saved last time: an alarm can wake the app before anything is loaded.
     */
    suspend fun awaitSaved() {
        start()
        wantAllSavedScores()
        withTimeoutOrNull(3_000) { cacheReady.first { it } }
    }

    /** Your follows and reminders as stored (right after the app wakes, [follows] may still be catching up). */
    suspend fun storedFollows(): SportsFollows = SportsFollows.fromJson(prefs.sportsMineJson.first())

    /** The Sports settings as stored (see [storedFollows]), with this profile's Sports on/off. */
    suspend fun storedSettings(): SportsSettings = SportsSettings.fromJson(prefs.sportsSettingsJson.first())
        .copy(showInSidebar = prefs.sportsShowInSidebarNow())

    /** Keeps the scores of your teams' games coming while the app is in the background. */
    fun setWatching(on: Boolean) {
        if (watching.value == on) return
        watching.value = on
        if (on) kick.value++
    }

    fun setForeground(on: Boolean) {
        foreground.value = on
        if (on) {
            kick.value++
            // Something changed while the app was away: find channels for it now.
            if (matchMissed) kickMatch("app back in front")
        }
    }

    /** Update now (the page's refresh, a day picked). */
    fun refreshNow() {
        forceAll = true
        forceExtras = true
        rbtvReadAt = 0L
        kick.value++
    }

    @Volatile private var forceAll = false
    @Volatile private var forceExtras = false

    // ------------------------------------------------------------------ which leagues

    /**
     * Leagues shown on the Sports page by default (your region), plus any league you follow a
     * team or the whole league in, or have chosen to show from the Leagues dialog.
     */
    fun activeLeagues(s: SportsSettings = settings.value, f: SportsFollows = follows.value): List<League> {
        val mine = followedLeagueIds(f)
        return SportsCatalog.ordered(s).filter { SportsCatalog.shown(it, s) || it.id in mine }
    }

    /** Every built-in league ESPN has data for, region and follows aside: the fetch scope. */
    fun allEspnLeagues(): List<League> = SportsCatalog.leagues.filter { it.espnPath != null }

    /** Leagues you follow something in: your teams' leagues and the competitions they play in, whole leagues, top-bar leagues. */
    fun followedLeagueIds(f: SportsFollows = follows.value): Set<String> {
        val out = LinkedHashSet<String>()
        f.teams.forEach { t -> out += t.leagueId; out += SportsCatalog.relatedLeagues(t.leagueId) }
        out += f.leagues
        out += f.pins
        return out
    }

    private fun isMine(l: League, f: SportsFollows) = l.id in followedLeagueIds(f) || l.id in alertLeagueIds(f)

    /** Leagues of single games with score alerts on that haven't long finished (kept as up to date as your teams'). */
    private fun alertLeagueIds(f: SportsFollows): Set<String> {
        if (f.alertGames.isEmpty()) return emptySet()
        val since = LiveTvClock.nowMs() - ALERT_GAME_KEEP
        return f.alertGames.filter { it.startMs > since }.mapTo(HashSet()) { it.leagueId }
    }

    // ------------------------------------------------------------------ updates

    /**
     * How old nuvio-data's list of ready-made score files may get before it's asked for again:
     * every minute while someone is looking at scores (the Sports page or a game, the match
     * centre, a followed team's game on, a game channel playing); otherwise every 5 minutes.
     * With nobody looking, the leagues that use it are only checked every 45 minutes or more
     * anyway, so asking every minute only cost requests.
     */
    @Volatile private var indexMaxAge = MINUTE

    private suspend fun updateLoop() {
        var lastKick = -1
        var lastFixtures = 0L
        var lastTv = 0L
        var lastColors = 0L
        var extrasJob: Job? = null
        while (true) {
            val full = foreground.value && (settings.value.showInSidebar || viewers.value > 0)
            // Watching your teams' games in the background: only the scores, nothing else.
            val active = full || watching.value
            val requested = if (foreground.value) matchCenterLeagues.value.keys else emptySet()
            indexMaxAge = if (viewers.value > 0 || requested.isNotEmpty() || watching.value || SportsLive.picked.value != null) MINUTE else 5 * MINUTE
            if (active || requested.isNotEmpty()) runCatching {
                updateOnce(LiveTvClock.nowMs(), requested, onlyRequested = !active)
            }
            if (active) runCatching { updateRbtv(LiveTvClock.nowMs()) }
            if (active) runCatching { updateRugbyLive(LiveTvClock.nowMs()) }
            // Week, past and non-league requests can take minutes: the live-score round keeps its
            // own clock while they're still going.
            if (full && extrasJob?.isActive != true) extrasJob = scope.launch {
                val force = forceExtras.also { forceExtras = false }
                // Your own leagues' rows (weeks ahead, the season, recent results) first: the week
                // for every league takes a while, and rows like UFC's or F1's (nothing this week)
                // stayed missing until it was done.
                runCatching { updateAhead(LiveTvClock.nowMs(), force) }
                runCatching { updatePast(LiveTvClock.nowMs()) }
                runCatching { updateWeek(LiveTvClock.nowMs(), force) }
                runCatching { updateTsdb(LiveTvClock.nowMs(), force) }
                runCatching { updateSchedules(LiveTvClock.nowMs(), force) }
                if (LiveTvClock.nowMs() - lastTv > 4 * HOUR) {
                    lastTv = LiveTvClock.nowMs()
                    runCatching { updateTv() }
                }
                if (LiveTvClock.nowMs() - lastColors > 12 * HOUR) {
                    lastColors = LiveTvClock.nowMs()
                    runCatching { updateTeamColors() }
                }
                if (LiveTvClock.nowMs() - lastFixtures > 12 * HOUR) {
                    lastFixtures = LiveTvClock.nowMs()
                    runCatching { updateFixtures() }
                }
            }
            val wait = if (viewers.value > 0 || requested.isNotEmpty()) 10_000L else 30_000L
            lastKick = kick.value
            withTimeoutOrNull(wait) { kick.first { it != lastKick } }
        }
    }

    /** RBTV+ live games: every 30 seconds while the page is open, every five minutes otherwise. */
    private suspend fun updateRbtv(now: Long) {
        val viewing = viewers.value > 0
        val interval = if (viewing) 30_000L else 5 * 60_000L
        if (now - rbtvReadAt < interval) return
        rbtvReadAt = now
        val games = runCatching { RbtvLive.fetchLive() }.getOrNull() ?: return
        rbtvGames.value = games.associateBy { "rbtv:${it.matchId}" }
        rbtvLive.value = games.map { RbtvLive.toSportsEvent(it) }
    }

    /** A game page opened: resolve its RBTV+ streams (direct HLS, no web page or popup). */
    private fun lookForRbtvStreams(ev: SportsEvent) {
        if (rbtvJobs[ev.id]?.isActive == true) return
        val game = rbtvGames.value[ev.id] ?: return
        rbtvJobs[ev.id] = scope.launch {
            try {
                var round = 0
                while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                    val streams = runCatching { RbtvLive.fetchStreams(game) }.getOrNull()
                    val found = streams?.let { RbtvLive.channelMatches(game, it) }.orEmpty()
                    if (found.isNotEmpty()) {
                        _rbtvMatches.update { it + (ev.id to found) }
                        break
                    }
                    if (ev.state == GameState.POST || ++round >= 20) break
                    delay(90_000L)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } finally {
                rbtvJobs.remove(ev.id)
            }
        }
    }

    /** The last "leagues failed" line written to the report (the same one isn't written again). */
    private var lastFailLine: String? = null
    /** Only the first score round (and slow ones) go in the report: a round runs every 30 seconds. */
    private var firstScoresReported = false

    private suspend fun updateOnce(now: Long, requested: Set<String>, onlyRequested: Boolean) {
        val s = settings.value
        val f = follows.value
        val viewing = viewers.value > 0
        val force = forceAll.also { forceAll = false }
        val data = leagueData.value
        val playingKey = LiveTvPlayback.currentKey
        val scoreIds = SportsLive.pins.value.visible(prefs.activeProfile.value, s)
        val pinnedLeagues = if (scoreIds.isEmpty()) emptySet() else events.value
            .filter { it.id in scoreIds && it.state == GameState.LIVE }.map { it.leagueId }.toSet()
        val playingLeagues = pinnedLeagues + if (playingKey == null) emptySet() else visibleChannelMatches.value
            .filter { (_, list) -> list.any { it.channel.key == playingKey && it.sure } }
            .keys.mapNotNull { id -> events.value.firstOrNull { it.id == id && it.state == GameState.LIVE }?.leagueId }.toSet()
        // A league counts as "fast" when it needs to be right up to date: one you follow, one
        // whose game is on screen, or one on the hub's default view while you're looking at it.
        // Every other league is kept warm through the shared cache in nuvio-data instead.
        fun fastLeague(l: League) = isMine(l, f) || l.id in playingLeagues || SportsCatalog.shown(l, s)
        val due = allEspnLeagues().filter { l ->
            if (onlyRequested && l.id !in requested) return@filter false
            val d = data[l.id]
            val age = now - (d?.fetchedAt ?: 0L)
            val live = d?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE)) } == true
            // A game within a few hours of now: kept as fresh as the hub's own leagues while you're looking.
            val nearNow = d?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
            val mine = isMine(l, f)
            when {
                l.id in requested -> age > 20_000
                force -> age > 15_000
                viewing && (live || nearNow) -> age > (if (live) 30_000 else 5 * MINUTE)
                viewing && fastLeague(l) -> age > (if (live) 30_000 else 5 * MINUTE)
                l.id in pinnedLeagues || (l.id in playingLeagues && s.scoreOnInfoBar) -> age > 60_000
                mine && live -> age > (if (s.scoringAlerts || l.id in alertLeagueIds(f)) 45_000 else 90_000)
                mine -> age > 30 * MINUTE
                d == null -> age > 6 * HOUR
                else -> age > 45 * MINUTE
            }
        }.sortedWith(compareByDescending<League> { l ->
            // Fetched in this order: the game on screen and yours first, then live ones, then ones about to start.
            val evs = data[l.id]?.events.orEmpty()
            when {
                l.id in requested -> 5
                l.id in playingLeagues || isMine(l, f) -> 4
                evs.any { it.state == GameState.LIVE } -> 3
                evs.any { it.startMs in (now - HOUR)..(now + HOUR) } -> 2
                SportsCatalog.shown(l, s) -> 1
                else -> 0
            }
        })
        if (due.isEmpty()) return
        _loading.value = true
        try {
            val days = espnDays(now)
            val gate = Semaphore(4)
            val failed = ArrayList<String>()
            val reasons = LinkedHashSet<String>()
            val failLock = Mutex()
            val roundT0 = LiveTvClock.nowMs()
            // For the Start-Up Report: unchanged ready-made files, ready-made files read, direct reads.
            val counts = IntArray(3)
            suspend fun count(i: Int) { failLock.lock(); try { counts[i]++ } finally { failLock.unlock() } }
            coroutineScopeFetch(due) { l ->
                gate.withPermit {
                    val nearNow = data[l.id]?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
                    val useDirect = l.id in requested || isMine(l, f) || l.id in playingLeagues ||
                        (viewing && (SportsCatalog.shown(l, s) || nearNow))
                    // Leagues nobody is looking at: nuvio-data's ready-made file when it's fresh
                    // (already read, and only downloaded when it changed); otherwise as before.
                    // ESPN turning this phone away (e.g. behind some VPNs): the shared copy for every league.
                    val espnRefused = feeds.espnRefused(now)
                    val compact = if (useDirect && !espnRefused) null else runCatching {
                        fromCompact(l, "d", days, now, leagueData.value[l.id] != null) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
                    }.getOrNull()
                    if (compact != null) {
                        val at = LiveTvClock.nowMs()
                        val games = compact.games
                        if (games == null) {
                            // Same file as last time: nothing to read or save.
                            leagueData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at, null)) }
                            count(0)
                            return@withPermit
                        }
                        val before = leagueData.value[l.id]?.events
                        leagueData.update { it + (l.id to LeagueData(games, at, null)) }
                        runCatching { LiveTvFiles.writeSmall(DIR, "sb_${safe(l.id)}.json", "$at\n" + GAMES_MARK + SportsEventCodec.encode(games)) }
                        compact.hash?.let { compactSeen["d|" + l.id] = it }
                        compactDirty = true
                        if (before != null && scoreDelayMs.value <= 0) noticeScoring(l, before, games)
                        count(1)
                        return@withPermit
                    }
                    val r = runCatching {
                        if (!useDirect || espnRefused) fetchViaSharedCache(l, days, now)
                        else try {
                            fetchScoreboard(l, days)
                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // ESPN wouldn't answer: the shared copy instead of nothing.
                            fetchViaSharedCache(l, days, now, espnProblem = describe(e))
                        }
                    }
                    if (r.isSuccess) count(2)
                    r.onSuccess { raws ->
                        if (compactSeen.remove("d|" + l.id) != null) compactDirty = true
                        val parsed = raws.flatMap { raw -> runCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrElse { emptyList() } }
                            .distinctBy { it.id }
                        val before = leagueData.value[l.id]?.events
                        leagueData.update { it + (l.id to LeagueData(parsed, LiveTvClock.nowMs(), null)) }
                        runCatching { LiveTvFiles.writeSmall(DIR, "sb_${safe(l.id)}.json", "${LiveTvClock.nowMs()}\n" + raws.joinToString(RAW_SEP)) }
                        // With Score Delay on, alerts come from the delayed scores instead (see watchDelayedScores).
                        if (before != null && scoreDelayMs.value <= 0) noticeScoring(l, before, parsed)
                    }.onFailure { e ->
                        failLock.lock()
                        try { failed += l.name; reasons += describe(e) } finally { failLock.unlock() }
                        leagueData.update { m ->
                            val old = m[l.id]
                            m + (l.id to LeagueData(old?.events.orEmpty(), old?.fetchedAt ?: (LiveTvClock.nowMs() - 4 * MINUTE), e.message))
                        }
                    }
                }
            }
            val why = reasons.take(2).joinToString(", ")
            if (failed.isNotEmpty()) {
                val line = "Sports scores: ${failed.size} of ${due.size} leagues failed (${failed.take(4).joinToString()}${if (failed.size > 4) "…" else ""}): $why"
                if (line != lastFailLine) { lastFailLine = line; LiveTvLoadReport.add(line) }
            } else lastFailLine = null
            val took = LiveTvClock.nowMs() - roundT0
            if (!firstScoresReported || took > 5_000) {
                firstScoresReported = true
                LiveTvLoadReport.add("Sports scores: ${due.size} leagues checked in ${LiveTvLoadReport.seconds(took)} s (${counts[0]} unchanged, ${counts[1] + counts[2]} read, ${counts[1]} of them ready-made, ${failed.size} failed)")
            }
            _problem.value = if (failed.size >= due.size && due.isNotEmpty()) getString(Res.string.iptv_sports_scores_unreachable, why) else null
            _updatedAt.value = LiveTvClock.nowMs()
            saveCompactSeen()
            rebuildLiveScores()
        } finally {
            _loading.value = false
        }
    }

    // ------------------------------------------------------------------ the week ahead, seasons

    /** ESPN games from the day after tomorrow to a week ahead: a few times a day. */
    /**
     * While a rugby game is on: TheSportsDB's live rugby file (its match minute), read every minute
     * while Sports is open and every 3 minutes otherwise. Each reading moves the minute on, even
     * when the file hasn't changed. Nothing is read when no rugby is on.
     */
    private suspend fun updateRugbyLive(now: Long) {
        val on = (leagueData.value.values.asSequence() + weekData.value.values.asSequence())
            .flatMap { it.events.asSequence() }.any(RugbyLive::applies)
        if (!on) {
            if (rugbyLive.value != null) rugbyLive.value = null
            return
        }
        val every = if (viewers.value > 0) 60_000L else 3 * MINUTE
        if (now - rugbyLiveReadAt < every) return
        rugbyLiveReadAt = now
        val raw = runCatching { feeds.rugbyLiveRaw() }.getOrNull()
        // Not there (yet) or unreadable: the half is shown instead, from the last reading's age.
        rugbyLive.value = raw?.let { RugbyLive.parse(it, now) } ?: rugbyLive.value?.let { RugbyLive.Snapshot(it.atMs, now, it.games) }
    }

    private suspend fun updateWeek(now: Long, force: Boolean) {
        val s = settings.value
        val f = follows.value
        val viewing = viewers.value > 0
        val due = allEspnLeagues().filter { l ->
            val age = now - (weekData.value[l.id]?.fetchedAt ?: 0L)
            when {
                force -> age > 30 * MINUTE
                viewing && (isMine(l, f) || SportsCatalog.shown(l, s)) -> age > 3 * HOUR
                isMine(l, f) -> age > 6 * HOUR
                else -> age > 5 * HOUR
            }
        }
        if (due.isEmpty()) return
        val singleDays = (2..DAYS_AHEAD).map { d -> SportsDates.dayKey(now + d * DAY) }
        val gate = Semaphore(3)
        coroutineScopeFetch(due) { l ->
            gate.withPermit {
                val useDirect = isMine(l, f) || (viewing && SportsCatalog.shown(l, s))
                // Leagues nobody is looking at: nuvio-data's ready-made week file when it's fresh.
                val compact = if (useDirect) null else runCatching {
                    fromCompact(l, "w", singleDays, now, weekData.value[l.id] != null) { 6 * HOUR }
                }.getOrNull()
                if (compact != null) {
                    val at = LiveTvClock.nowMs()
                    val games = compact.games
                    if (games == null) {
                        weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at, null)) }
                        return@withPermit
                    }
                    weekData.update { it + (l.id to LeagueData(games, at, null)) }
                    runCatching { LiveTvFiles.writeSmall(DIR, "wk_${safe(l.id)}.json", "$at\n" + GAMES_MARK + SportsEventCodec.encode(games)) }
                    compact.hash?.let { compactSeen["w|" + l.id] = it }
                    compactDirty = true
                    return@withPermit
                }
                // A day at a time (ESPN turns down a range of days).
                val raws: List<String> = if (useDirect && !feeds.espnRefused(now))
                    singleDays.mapNotNull { d -> runCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull() }
                        // ESPN wouldn't answer for any day: the shared copy instead of nothing.
                        .ifEmpty { fetchWeekViaSharedCache(l, singleDays, now) }
                else fetchWeekViaSharedCache(l, singleDays, now)
                val at = LiveTvClock.nowMs()
                if (raws.isEmpty()) {
                    // Try again in an hour, not straight away.
                    weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 2 * HOUR, "failed")) }
                    LiveTvLoadReport.add("Sports: couldn't get the week ahead for ${l.name}")
                    return@withPermit
                }
                val parsed = raws.flatMap { raw -> runCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }.distinctBy { it.id }
                weekData.update { it + (l.id to LeagueData(parsed, at, null)) }
                runCatching { LiveTvFiles.writeSmall(DIR, "wk_${safe(l.id)}.json", "$at\n" + raws.joinToString(RAW_SEP)) }
                if (compactSeen.remove("w|" + l.id) != null) compactDirty = true
            }
        }
        saveCompactSeen()
    }

    /** Leagues you follow or show on My Sports: up to five weeks ahead (one request each, a few times a day). */
    private suspend fun updateAhead(now: Long, force: Boolean) {
        val f = follows.value
        val noSchedule = f.teams.flatMap { listOf(it.leagueId) + SportsCatalog.relatedLeagues(it.leagueId) }
            .filter { it.startsWith("rugby/") || it.startsWith("rugby-league/") || it.startsWith("australian-football/") }
        val ids = (f.pins + f.leagues + noSchedule).toSet()
        val dropped = aheadData.value.keys.filter { it.removePrefix(SEASON_KEY) !in ids }
        if (dropped.isNotEmpty()) {
            aheadData.update { m -> m.filterKeys { it.removePrefix(SEASON_KEY) in ids } }
            dropped.forEach { k -> runCatching { LiveTvFiles.delete(DIR, aheadFile(k)) } }
        }
        val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
            l.espnPath != null && now - (aheadData.value[l.id]?.fetchedAt ?: 0L) > (if (force) HOUR else 6 * HOUR)
        }
        // Nothing due here still checks the seasons (they have their own clock, and may not be saved yet).
        if (due.isEmpty()) { updateSeasonPast(now, ids); return }
        // ESPN takes a whole month ("202611") though not a range of days: the months ahead, and
        // the months the last [LEAGUE_BACK_DAYS] days touch, for their results.
        val wanted = listOf(now - LEAGUE_BACK_DAYS * DAY, now, now + (DAYS_AHEAD + 1) * DAY, now + 35 * DAY).map { SportsDates.monthKey(it) }.distinct()
        val keepFrom = dayStart(DAYS_AHEAD + 1)
        val keepTo = now + 36 * DAY
        val backFrom = now - LEAGUE_BACK_DAYS * DAY
        val backTo = now - DAY
        for (l in due) {
            val raws = wanted.mapNotNull { m -> runCatching { feeds.scoreboardDayRaw(l, m) }.getOrNull() }
            val at = LiveTvClock.nowMs()
            if (raws.isEmpty()) {
                aheadData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
                continue
            }
            val parsed = raws.flatMap { raw -> runCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                .filter { it.startMs in keepFrom until keepTo || (it.startMs in backFrom until backTo && it.state != GameState.PRE) }
                .distinctBy { it.id }
                .let { list ->
                    // Of the results, only the last race or round (a few days): a busy league
                    // like the NBA would otherwise keep hundreds of games no row shows.
                    val newest = list.filter { it.startMs < backTo }.maxOfOrNull { it.startMs } ?: 0L
                    list.filter { it.startMs >= keepFrom || it.startMs >= newest - 4 * DAY }
                }
            aheadData.update { it + (l.id to LeagueData(parsed, at, null)) }
            saveGames(aheadFile(l.id), at, parsed)
        }
        updateSeasonPast(now, ids)
    }

    /**
     * Followed leagues made of a few big events (Formula 1, NASCAR, UFC, golf and tennis tours):
     * every result of the last year, so their row goes back through the whole season (each with
     * its highlights and replays). Months that are over don't change: once a day is plenty.
     */
    private suspend fun updateSeasonPast(now: Long, ids: Set<String>) {
        val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
            l.kind == LeagueKind.EVENT && l.espnPath != null && now - (aheadData.value[SEASON_KEY + l.id]?.fetchedAt ?: 0L) > DAY
        }
        if (due.isEmpty()) return
        val thisMonth = SportsDates.monthKey(now)
        // The months before this one (this month's results come with the weeks ahead above).
        val wanted = (1..SEASON_MONTHS).map { SportsDates.monthKey(now - it * 30L * DAY) }.distinct().filter { it != thisMonth }
        val from = now - SEASON_MONTHS * 31L * DAY
        for (l in due) {
            val raws = wanted.mapNotNull { m -> runCatching { feeds.scoreboardDayRaw(l, m) }.getOrNull() }
            val at = LiveTvClock.nowMs()
            if (raws.isEmpty()) {
                aheadData.update { m -> m + (SEASON_KEY + l.id to LeagueData(m[SEASON_KEY + l.id]?.events.orEmpty(), at - 20 * HOUR, "failed")) }
                continue
            }
            val parsed = raws.flatMap { raw -> runCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                .filter { it.startMs in from until now - DAY && it.state != GameState.PRE }
                .distinctBy { it.id }
            aheadData.update { it + (SEASON_KEY + l.id to LeagueData(parsed, at, null)) }
            saveGames(aheadFile(SEASON_KEY + l.id), at, parsed)
        }
    }

    @Volatile private var pastWanted = 0L

    /** A day before yesterday is on screen: get the week back (once, then every couple of hours while looked at). */
    fun wantPast() {
        val now = LiveTvClock.nowMs()
        if (now - pastWanted > 60_000L) {
            pastWanted = now
            kick.value++
        }
    }

    /**
     * The week before yesterday: for the page's past days when someone has looked at one, and for
     * My Sports' league rows (they keep the last week's results, so a weekly league like the NFL
     * still has last weekend's games midweek): only those leagues, every 6 hours.
     */
    private suspend fun updatePast(now: Long) {
        val pageWants = now - pastWanted <= 30 * MINUTE
        val f = follows.value
        val rowLeagues = HashSet<String>().apply { addAll(f.pins); addAll(f.leagues) }
        if (!pageWants && rowLeagues.isEmpty()) return
        val pool = if (pageWants) activeLeagues() else allEspnLeagues().filter { it.id in rowLeagues }
        val due = pool.filter { l ->
            l.espnPath != null && now - (weekData.value["p|" + l.id]?.fetchedAt ?: 0L) > (if (pageWants) 2 * HOUR else 6 * HOUR)
        }
        if (due.isEmpty()) return
        val singleDays = (2..DAYS_BACK).map { d -> SportsDates.dayKey(now - d * DAY) }
        val gate = Semaphore(3)
        coroutineScopeFetch(due) { l ->
            gate.withPermit {
                val raws: List<String> = singleDays.mapNotNull { d -> runCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull() }
                val at = LiveTvClock.nowMs()
                val parsed = raws.flatMap { raw -> runCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }.distinctBy { it.id }
                weekData.update { it + ("p|" + l.id to LeagueData(parsed, if (raws.isEmpty()) at - HOUR else at, null)) }
                // A league with a My Sports row: kept for next time (see readSavedMine).
                if (raws.isNotEmpty() && l.id in rowLeagues) saveGames(pastFile(l.id), at, parsed)
            }
        }
    }

    /** Your teams' whole seasons (every competition), from ESPN: every 6 hours. */
    private suspend fun updateSchedules(now: Long, force: Boolean) {
        val f = follows.value
        val keys = f.teams.map { it.key }.toSet()
        if (scheduleData.value.keys.any { it !in keys }) scheduleData.update { m -> m.filterKeys { it in keys } }
        for (t in f.teams) {
            val l = SportsCatalog.league(t.leagueId) ?: continue
            val path = l.espnPath ?: continue
            val cur = scheduleData.value[t.key]
            if (cur != null && now - cur.fetchedAt < (if (force) HOUR else 6 * HOUR)) continue
            val raws = ArrayList<Pair<League, String>>()
            runCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = false) }.getOrNull()?.let { raws += l to it }
            if (path.startsWith("soccer/") || l.national) {
                runCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = true) }.getOrNull()?.let { raws += l to it }
                // The team's other competitions: results as well as games to come (ESPN gives a
                // league's results only when asked for that league, so England's Nations League
                // games and friendlies, or a club's cup games, need their own request).
                for (rid in SportsCatalog.relatedLeagues(l.id)) {
                    val rl = SportsCatalog.league(rid) ?: continue
                    val rp = rl.espnPath ?: continue
                    for (fixtures in listOf(false, true)) {
                        runCatching { feeds.teamScheduleRaw(rp, t.teamId, fixtures = fixtures) }.getOrNull()?.let { raws += rl to it }
                    }
                }
            }
            val at = LiveTvClock.nowMs()
            if (raws.isNotEmpty()) runCatching { leagueTeams(l) }
            if (raws.isEmpty()) {
                scheduleData.update { m -> m + (t.key to LeagueData(m[t.key]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
                continue
            }
            val list = mergeSchedule(raws)
            scheduleData.update { it + (t.key to LeagueData(list, at, null)) }
            runCatching {
                LiveTvFiles.writeSmall(DIR, "ts_${safe(t.key)}.json", "$at\n" + raws.joinToString(RAW_SEP) { (rl, raw) -> rl.id + "\t" + raw })
            }
        }
    }

    /** One list from a team's schedule answers: each game once, under the first competition it came with. */
    private fun mergeSchedule(raws: List<Pair<League, String>>): List<SportsEvent> {
        val byId = LinkedHashMap<String, SportsEvent>()
        for ((rl, raw) in raws) {
            runCatching { SportsFeeds.parseSchedule(rl, raw) }.getOrDefault(emptyList()).forEach { ev ->
                val k = ev.espnId ?: ev.id
                if (k !in byId) byId[k] = ev
            }
        }
        // A team's schedule from ESPN leaves out the teams' colours: filled in from the league's team list and games we know.
        val known = HashMap<String, TeamInfo>()
        fun learn(t: TeamInfo) {
            // Only real colours: the feed's stand-in for a team it gave none for doesn't count.
            if (!TeamColors.isReal(t)) return
            TeamColors.learn(t)
            val k = SportsCatalog.teamFamily(t.leagueId) + "|" + t.id
            if (k !in known) known[k] = t
        }
        raws.map { it.first }.distinctBy { it.id }.forEach { l -> cachedTeams(l).forEach(::learn) }
        (leagueData.value.values + weekData.value.values).forEach { d -> d.events.forEach { ev -> ev.sides.forEach { learn(it.team) } } }
        teamCache.values().forEach { list -> list.forEach(::learn) }
        fun fill(side: Side?): Side? {
            // The schedule has no colours, so each team got a stand-in from its name: replaced
            // with the real ones whenever the league's list or today's games have them.
            if (side == null || TeamColors.isReal(side.team)) return side
            val k = known[SportsCatalog.teamFamily(side.team.leagueId) + "|" + side.team.id] ?: return side
            return side.copy(team = side.team.copy(color = k.color, altColor = k.altColor, logo = side.team.logo ?: k.logo))
        }
        return byId.values.map { ev -> if (ev.sides.all { TeamColors.isReal(it.team) }) ev else ev.copy(away = fill(ev.away), home = fill(ev.home)) }
            .sortedBy { it.startMs }
    }

    /** A league's teams as already saved (no download): for colours. */
    private fun cachedTeams(league: League): List<TeamInfo> {
        teamCache[league.id]?.let { return it }
        val text = LiveTvFiles.readSmall(DIR, "teams_${safe(league.id)}.json") ?: return emptyList()
        return runCatching { SportsFeeds.parseTeams(league, text) }.getOrDefault(emptyList())
    }

    @Volatile private var tsdbIndexAt = 0L

    /** Non-league football and the other TheSportsDB leagues: the list (twice a day) and the seasons. */
    private suspend fun updateTsdb(now: Long, force: Boolean) {
        val viewing = viewers.value > 0
        val f = follows.value
        val indexAge = now - tsdbIndexAt
        if ((viewing && indexAge > 12 * HOUR) || (force && indexAge > 30 * MINUTE)) {
            runCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
                if (applyTsdbIndex(raw)) {
                    tsdbIndexAt = LiveTvClock.nowMs()
                    runCatching { LiveTvFiles.writeSmall(DIR, "tsdb_index.json", raw) }
                }
            } ?: run { tsdbIndexAt = now - 11 * HOUR }
        }
        val wanted = (followedLeagueIds(f) + SportsCatalog.all.map { it.id }).distinct().filter { fromTsdb(it) }
        for (id in wanted) {
            val l = SportsCatalog.league(id) ?: continue
            val cur = tsdbData.value[id]
            val busy = cur?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 20 * MINUTE)..(now + 15 * MINUTE)) } == true
            val maxAge = when {
                busy && (viewing || force) -> 4 * MINUTE
                busy -> 10 * MINUTE
                force -> 30 * MINUTE
                else -> 3 * HOUR
            }
            if (cur != null && now - cur.fetchedAt < maxAge) continue
            val tid = tsdbFileId(id)
            val raw = runCatching { feeds.footballLeagueRaw(tid) }.getOrNull()
            val at = LiveTvClock.nowMs()
            if (raw == null) {
                tsdbData.update { m -> m + (id to LeagueData(m[id]?.events.orEmpty(), at - maxAge + 5 * MINUTE, "failed")) }
                continue
            }
            val teams = tsdbTeams[id].orEmpty().associateBy { it.id }
            val list = runCatching { SportsFeeds.parseFootballLeague(l, raw, teams) }.getOrDefault(emptyList())
            tsdbData.update { it + (id to LeagueData(list, at, null)) }
            runCatching { LiveTvFiles.writeSmall(DIR, "tsdb_$tid.json", raw) }
        }
        // Only tidy up once the league list has loaded: without it, every league that only comes
        // from that list looks unwanted, and their games (already fetched) were thrown away.
        if (SportsCatalog.extra.isNotEmpty() && tsdbData.value.keys.any { it !in wanted }) {
            tsdbData.update { m -> m.filterKeys { it in wanted } }
        }
    }

    /** The non-league leagues and their teams, from the list file. False if it couldn't be read. */
    private fun applyTsdbIndex(raw: String): Boolean {
        val list = runCatching { SportsFeeds.parseFootballIndex(raw) }.getOrNull() ?: return false
        if (list.isEmpty()) return false
        list.forEach { if (!it.alias) tsdbTeams[it.league.id] = it.teams }
        tsdbAlias = list.filter { it.alias }.associate { it.league.id to it.tsdbId }
        listingAliasIds.value = tsdbAlias.keys
        SportsCatalog.setExtra(list.filterNot { it.alias }.map { it.league })
        return true
    }

    /** A league's games for the three days around today: a day at a time; failing that, whatever day the feed picks. */
    private suspend fun fetchScoreboard(l: League, days: List<String>): List<String> {
        var firstError: Throwable? = null
        val singles = days.mapNotNull { d ->
            runCatching { feeds.scoreboardDayRaw(l, d) }.onFailure { if (firstError == null) firstError = it }.getOrNull()
        }
        if (singles.isNotEmpty()) return singles
        runCatching { feeds.scoreboardDefaultRaw(l) }.getOrNull()?.let { return listOf(it) }
        throw firstError ?: FeedError(getString(Res.string.iptv_sports_no_answer))
    }

    /** [l]'s scoreboard for [days] from the shared cache nuvio-data keeps; ESPN itself only for a day the cache hasn't reached. */
    private suspend fun fetchViaSharedCache(l: League, days: List<String>, now: Long, espnProblem: String? = null): List<String> {
        val read = feeds.espnShared(l.id)
        val shared = read.raw
        val got = feeds.espnSharedDays(shared, days, 90 * MINUTE, now) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
        val byDay = days.map { d -> d to got[d] }
        val have = byDay.mapNotNull { it.second }
        val missing = byDay.filter { it.second == null }.map { it.first }
        if (missing.isEmpty()) return have
        val longStale = now - (leagueData.value[l.id]?.fetchedAt ?: 0L) > 90 * MINUTE
        // ESPN asked only when it hasn't just turned this phone away (or was asked a moment ago).
        var espnWhy = espnProblem
        val direct = if (espnProblem == null && !feeds.espnRefused(now) && (longStale || have.isEmpty())) missing.mapNotNull { d ->
            runCatching { feeds.scoreboardDayRaw(l, d) }.onFailure { if (espnWhy == null) espnWhy = describe(it) }.getOrNull()
        } else emptyList()
        val all = have + direct
        if (all.isEmpty()) {
            val espn = espnWhy ?: if (feeds.espnRefused(now)) "HTTP 403" else getString(Res.string.iptv_sports_no_answer)
            val sharedWhy = read.problem ?: if (shared != null) getString(Res.string.iptv_sports_shared_copy_out_of_date) else getString(Res.string.iptv_sports_shared_copy_not_yet)
            throw FeedError("ESPN: $espn; $sharedWhy")
        }
        return all
    }

    private suspend fun fetchWeekViaSharedCache(l: League, singleDays: List<String>, now: Long): List<String> {
        val shared = feeds.espnSharedRaw(l.id)
        val got = feeds.espnSharedDays(shared, singleDays, 6 * HOUR, now)
        val byDay = singleDays.map { d -> d to got[d] }
        val have = byDay.mapNotNull { it.second }
        val missing = byDay.filter { it.second == null }.map { it.first }
        if (missing.isEmpty()) return have
        val longStale = now - (weekData.value[l.id]?.fetchedAt ?: 0L) > 8 * HOUR
        val direct = if (!feeds.espnRefused(now) && (longStale || have.isEmpty())) missing.mapNotNull { d -> runCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull() } else emptyList()
        return have + direct
    }

    // ------------------------------------------------------------------ ready-made score files (nuvio-data)

    /** What a ready-made file gave: new [games], or null games when it's the same file as last time. */
    private class Compact(val games: List<SportsEvent>?, val hash: String?)

    /**
     * The fingerprint of the ready-made file each league's games last came from ("d|<id>" for
     * yesterday to tomorrow, "w|<id>" for the week ahead). Saved, so after a restart a league
     * that hasn't changed isn't downloaded again.
     */
    private val compactSeen = SyncMap<String, String>()
    @Volatile private var compactDirty = false

    /**
     * [l]'s games for [days] from nuvio-data's ready-made files: already worked out the same way
     * the app does, so nothing to work through here. Null when they can't be used (not made yet,
     * a day missing, not fresh enough by [maxAgeFor], other days than wanted, or can't be
     * reached): the caller then reads the old way. [have]: there are games for this league
     * already, so the same file as last time needn't be downloaded.
     */
    private suspend fun fromCompact(l: League, window: String, days: List<String>, now: Long, have: Boolean, maxAgeFor: (Int) -> Long): Compact? {
        val index = feeds.compactIndex(now, indexMaxAge) ?: return null
        if ((if (window == "d") index.day else index.week) != days) return null
        val entry = index.leagues[l.id] ?: return null
        val hash = (if (window == "d") entry.dayHash else entry.weekHash) ?: return null
        val stamps = if (window == "d") entry.dayStamps else entry.weekStamps
        if (stamps.size != days.size || stamps.withIndex().any { (i, at) -> at <= 0L || now - at > maxAgeFor(i) }) return null
        if (have && compactSeen["$window|${l.id}"] == hash) return Compact(null, hash)
        val file = feeds.compactFile(l.id, if (window == "d") "day" else "week") ?: return null
        file.logo?.let { logo -> SportsFeeds.leagueLogos.getOrPut(l.id) { logo } }
        return Compact(file.games, file.hash)
    }

    private fun saveCompactSeen() {
        if (!compactDirty) return
        compactDirty = false
        runCatching {
            val o = JSONObject()
            compactSeen.snapshot().forEach { (k, v) -> o.put(k, v) }
            LiveTvFiles.writeSmall(DIR, "compact_seen.json", o.toString())
        }
    }

    private fun loadCompactSeen() {
        runCatching {
            val o = JSONObject(LiveTvFiles.readSmall(DIR, "compact_seen.json") ?: return)
            o.keys().forEach { k -> o.optString(k).ifBlank { null }?.let { compactSeen[k] = it } }
        }
    }

    /** A saved scores file's games: ready-made ones (see [GAMES_MARK]) or the feed's own answers. */
    private fun savedGames(l: League, body: String): List<SportsEvent> =
        if (body.startsWith(GAMES_MARK)) SportsEventCodec.decode(body.substring(GAMES_MARK.length)).orEmpty()
        else body.split(RAW_SEP).flatMap { SportsFeeds.parseScoreboard(l, it) }.distinctBy { it.id }

    private fun describe(e: Throwable): String = e.message?.take(80)?.ifBlank { null } ?: "unknown problem"

    private suspend fun coroutineScopeFetch(list: List<League>, block: suspend (League) -> Unit) {
        coroutineScope { list.map { l -> async { block(l) } }.awaitAll() }
    }

    /** TheSportsDB's team colours (nuvio-data's sportsdb/colors.json); the saved copy when it can't be reached. */
    private suspend fun updateTeamColors() {
        val raw = runCatching { feeds.teamColorsRaw() }.getOrNull() ?: return
        if (TeamColors.loadFile(raw)) runCatching { LiveTvFiles.writeSmall(DIR, "team_colors.json", raw) }
    }

    /** TheSportsDB's TV listings (a few hundred games' channels in many countries); the last saved copy when the file can't be reached. */
    private suspend fun updateTv() {
        val raw = runCatching { feeds.tvListingsRaw() }.onSuccess { runCatching { LiveTvFiles.writeSmall(DIR, "tv.json", it) } }.getOrNull() ?: return
        val list = runCatching { SportsTvListings.parse(raw) }.getOrDefault(emptyList())
        if (list.isNotEmpty()) tvData.value = list
    }

    private suspend fun updateFixtures() {
        val leagues = SportsCatalog.all.filter { it.fixtureSlug != null && it.id !in tsdbAlias }
        for (l in leagues) {
            val slug = l.fixtureSlug ?: continue
            val name = "fx_$slug.json"
            val raw = runCatching { feeds.fixturesRaw(slug) }.onSuccess { runCatching { LiveTvFiles.writeSmall(DIR, name, it) } }.getOrNull()
                ?: LiveTvFiles.readSmall(DIR, name) ?: continue
            val list = runCatching { SportsFeeds.parseFixtures(l, raw) }.getOrDefault(emptyList())
            fixtureData.update { it + (l.id to LeagueData(list, LiveTvClock.nowMs(), null)) }
        }
        // Wrestling's schedule (and boxing's fight cards), one file for all of them.
        val wrestling = SportsCatalog.all.filter { (it.sport == Sport.WRESTLING || it.id == "guide/boxing") && it.id !in tsdbAlias }.map { it.id }.toSet()
        if (wrestling.isNotEmpty()) {
            val raw = runCatching { feeds.wrestlingRaw() }.onSuccess { runCatching { LiveTvFiles.writeSmall(DIR, "fx_wrestling.json", it) } }.getOrNull()
                ?: LiveTvFiles.readSmall(DIR, "fx_wrestling.json")
            if (raw != null) {
                val byLeague = runCatching { SportsFeeds.parseWrestling(raw) }.getOrDefault(emptyMap())
                val at = LiveTvClock.nowMs()
                fixtureData.update { cur -> cur + byLeague.filterKeys { it in wrestling }.mapValues { (_, list) -> LeagueData(list, at, null) } }
            }
        }
    }

    /** The saved scores of [ids] (leagues read from their files; too old ones are left out). */
    private fun readSavedScores(ids: Set<String>): Map<String, LeagueData> {
        val now = LiveTvClock.nowMs()
        val m = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            if (l.espnPath == null || l.id !in ids) continue
            readSavedLeague(l, now)?.let { m[l.id] = it }
        }
        return m
    }

    private fun readSavedLeague(l: League, now: Long): LeagueData? {
        val text = LiveTvFiles.readSmall(DIR, "sb_${safe(l.id)}.json") ?: return null
        return runCatching {
            val nl = text.indexOf('\n')
            val at = text.substring(0, nl).toLong()
            if (now - at > 2 * DAY) return@runCatching null
            LeagueData(savedGames(l, text.substring(nl + 1)), at, null)
        }.getOrNull()
    }

    /** Where a followed league's weeks ahead ("ah_") or season ("as_", [SEASON_KEY]) are saved. */
    private fun aheadFile(key: String): String =
        if (key.startsWith(SEASON_KEY)) "as_${safe(key.removePrefix(SEASON_KEY))}.json" else "ah_${safe(key)}.json"

    /** Where a followed league's last week of results (2 to 7 days back) is saved. */
    private fun pastFile(leagueId: String): String = "pa_${safe(leagueId)}.json"

    private fun saveGames(name: String, at: Long, games: List<SportsEvent>) {
        runCatching { LiveTvFiles.writeSmall(DIR, name, "$at\n" + GAMES_MARK + SportsEventCodec.encode(games)) }
    }

    /** A saved file's games and when they were fetched (null when missing or older than [maxAgeMs]). */
    private fun readSavedFile(l: League, name: String, now: Long, maxAgeMs: Long): LeagueData? {
        val text = LiveTvFiles.readSmall(DIR, name) ?: return null
        return runCatching {
            val nl = text.indexOf('\n')
            val at = text.substring(0, nl).toLong()
            if (now - at > maxAgeMs) return@runCatching null
            LeagueData(savedGames(l, text.substring(nl + 1)), at, null)
        }.getOrNull()
    }

    /** A league's week ahead as last saved (left out when over 3 days old). */
    private fun readSavedWeek(l: League, now: Long): LeagueData? = readSavedFile(l, "wk_${safe(l.id)}.json", now, 3 * DAY)

    /**
     * Your leagues' weeks ahead and seasons as last saved, so their My Sports rows (UFC, F1,
     * golf: nothing this week) show as soon as the page opens instead of after every league's
     * week has been fetched. Kept at their saved time, so they're fetched again when due.
     */
    private fun readSavedAhead(f: SportsFollows): Map<String, LeagueData> {
        val now = LiveTvClock.nowMs()
        val out = HashMap<String, LeagueData>()
        for (id in (f.pins + f.leagues).toSet()) {
            val l = SportsCatalog.league(id)?.takeIf { it.espnPath != null } ?: continue
            for (key in listOf(id, SEASON_KEY + id)) readSavedFile(l, aheadFile(key), now, 7 * DAY)?.let { out[key] = it }
        }
        return out
    }

    /**
     * Everything you follow, as last saved, read straight away so My Sports has it when the
     * page opens: your leagues' week ahead and last week's results, and your teams' seasons
     * (these used to wait for the slower read of everything else, and last week's results
     * weren't saved at all).
     */
    private fun readSavedMine(f: SportsFollows) {
        val now = LiveTvClock.nowMs()
        val wk = HashMap<String, LeagueData>()
        for (l in followedLeagueIds(f).mapNotNull { SportsCatalog.league(it) }.filter { it.espnPath != null }) {
            readSavedWeek(l, now)?.let { wk[l.id] = it }
        }
        // Last week's results, for the leagues with a row of their own.
        for (id in (f.pins + f.leagues).toSet()) {
            val l = SportsCatalog.league(id)?.takeIf { it.espnPath != null } ?: continue
            readSavedFile(l, pastFile(id), now, 2 * DAY)?.let { wk["p|$id"] = it }
        }
        if (wk.isNotEmpty()) weekData.update { wk + it }
        val sched = HashMap<String, LeagueData>()
        for (t in f.teams) {
            val text = LiveTvFiles.readSmall(DIR, "ts_${safe(t.key)}.json") ?: continue
            runCatching {
                val nl = text.indexOf('\n')
                val at = text.substring(0, nl).toLong()
                val raws = text.substring(nl + 1).split(RAW_SEP).mapNotNull { part ->
                    val tab = part.indexOf('\t')
                    if (tab <= 0) null else SportsCatalog.league(part.substring(0, tab))?.let { it to part.substring(tab + 1) }
                }
                if (raws.isNotEmpty()) sched[t.key] = LeagueData(mergeSchedule(raws), at, null)
            }
        }
        if (sched.isNotEmpty()) scheduleData.update { sched + it }
    }

    /** Everything else saved last time ([skip]: leagues whose scores were already read). */
    private fun loadCache(skip: Set<String> = emptySet()) {
        val now = LiveTvClock.nowMs()
        loadCompactSeen()
        val m = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            if (l.espnPath == null || l.id in skip) continue
            readSavedLeague(l, now)?.let { m[l.id] = it }
        }
        runCatching { LiveTvFiles.readSmall(DIR, "tsdb_index.json")?.let { applyTsdbIndex(it) } }
        val fx = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            val slug = l.fixtureSlug ?: continue
            val text = LiveTvFiles.readSmall(DIR, "fx_$slug.json") ?: continue
            runCatching { fx[l.id] = LeagueData(SportsFeeds.parseFixtures(l, text), 0L, null) }
        }
        runCatching {
            LiveTvFiles.readSmall(DIR, "fx_wrestling.json")?.let { text -> SportsFeeds.parseWrestling(text).forEach { (id, list) -> fx[id] = LeagueData(list, 0L, null) } }
        }
        // Added to the page's own leagues, read first (see start).
        leagueData.update { it + m }
        fixtureData.value = fx
        // (Your own leagues' weeks and your teams' seasons were read first, see start.)
        val wk = HashMap<String, LeagueData>()
        for (l in SportsCatalog.leagues) {
            if (l.espnPath == null || l.id in weekData.value) continue
            readSavedWeek(l, now)?.let { wk[l.id] = it }
        }
        // Added to what's there: anything already in is yours, or newer.
        weekData.update { wk + it }
        val f = follows.value
        val ts = HashMap<String, LeagueData>()
        for (id in (followedLeagueIds(f).filter { it.startsWith("tsdb/") } + tsdbAlias.keys).distinct()) {
            val l = SportsCatalog.league(id) ?: continue
            val text = LiveTvFiles.readSmall(DIR, "tsdb_${tsdbFileId(id)}.json") ?: continue
            runCatching { ts[id] = LeagueData(SportsFeeds.parseFootballLeague(l, text, tsdbTeams[id].orEmpty().associateBy { it.id }), 0L, null) }
        }
        tsdbData.value = ts
        runCatching {
            LiveTvFiles.readSmall(DIR, "tv.json")?.let { raw ->
                val list = SportsTvListings.parse(raw)
                if (list.isNotEmpty()) tvData.value = list
            }
        }
        runCatching { LiveTvFiles.readSmall(DIR, "team_colors.json")?.let { TeamColors.loadFile(it) } }
    }

    // ------------------------------------------------------------------ matching channels

    /**
     * Finding channels for the games is heavy (it reads the whole guide), so it only runs when
     * something it depends on has really changed: the games (a new game, a start time moved, a
     * network added), your channels, the guide being replaced, Sports settings or follows, a new
     * day, or a Fix channel pick. Plus one round every few hours as a safety net (it used to run
     * every 15 minutes). Never while the player is open, unless you're on the Sports page.
     */
    private suspend fun matchLoop() {
        val trigger = combine(
            // The games: only what changes the search (not scores or clocks), as numbers: which
            // games there are, and their details (start times, how many networks listed). The
            // details move often while games are on (a network added, a time nudged), so on
            // their own they only get a quick match.
            combine(events, listingKnown, reminderContext, openedContext, follows) { current, known, reminders, opened, mine ->
                val now = LiveTvClock.nowMs()
                SportsEventListings.forMatching(current, SportsEventListings.withContext(known, reminders + opened, now),
                    mine, settings.value, now, opened = opened.mapTo(HashSet()) { it.id })
            }.distinctUntilChanged().map { list ->
                var games = 17L
                var details = 17L
                var n = 0
                for (e in list) {
                    if (e.source == EventSource.GUIDE) continue
                    games = games * 31 + e.id.hashCode()
                    details = details * 31 + e.startMs; details = details * 31 + e.broadcasts.size
                    n++
                }
                GamesKey(n, games, details)
            }.distinctUntilChanged(),
            // Your channels (any added, removed or renamed in a playlist update).
            liveRepo.allDisplayChannels.map { list ->
                var h = 17L
                for (c in list) h = h * 31 + c.key.hashCode()
                list.size to h
            }.distinctUntilChanged(),
            combine(
                settings.map { listOf(it.networkChannels, it.eventChannels, it.teamChannels, it.leagueChannels, it.blocked, it.bestChannelFirst, it.hiddenLeagues, it.region, it.preferredGroups) }.distinctUntilChanged(),
                channelRanking,
            ) { rules, ranking -> rules to ranking },
            follows.map { listOf(it.words, it.leagues, it.excludedGuideTitles, it.listingSources) }.distinctUntilChanged(),
            liveRepo.guideGeneration
        ) { a, b, c, d, e -> listOf(a, b, c, d, e) }
        var lastRun = 0L
        scope.launch {
            // Safety net: a round every few hours, in case something changed that we didn't hear about.
            while (true) {
                delay(15 * MINUTE)
                if (LiveTvClock.nowMs() - lastRun > SAFETY_ROUND) kickMatch("a few hours since the last search")
            }
        }
        scope.launch {
            // A new day: "yesterday to tomorrow" moves on, so other games come into range.
            while (true) {
                delay((dayStart(1) + MINUTE - LiveTvClock.nowMs()).coerceAtLeast(MINUTE))
                kickMatch("a new day")
            }
        }
        scope.launch {
            // A round put off because Live TV was busy updating: run it once the update is done.
            liveRepo.status.map { it.loading }.distinctUntilChanged().collect { loading ->
                if (!loading && matchMissed) kickMatch("Live TV update done")
            }
        }
        // Last time's matches straight away, so the page isn't empty while the new round runs.
        scope.launch {
            val saved = LiveTvFiles.readSmall(DIR, "matches.json")
            if (saved != null) {
                val all = liveRepo.allDisplayChannels.first { it.isNotEmpty() }
                runCatching { restoreMatches(saved, all) }
            }
            val pendingWrite = synchronized(publishLock) {
                initialMatchesRead = true
                recentSearches.isNotEmpty() || fullMatchesPublished
            }
            if (pendingWrite) runCatching { saveMatches() }
        }
        // Not before the saved games are read: a search with no games found nothing, then ran again.
        cacheReady.first { it }
        // What the last full search was run for, to tell a real change from games' details moving.
        var lastFullKey: List<Any?>? = null
        var lastFullKick = -1
        var lastFullAt = 0L
        var lastQuickAt = 0L
        combine(trigger, matchKick) { t, k -> t to k }.debounce { if (_matches.value.isEmpty()) 0L else 1_500L }.collect { (key, kick) ->
            // Put off (not lost): it runs when the app is back in front / the update is done.
            if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
            if (!settings.value.showInSidebar && viewers.value == 0) { matchMissed = true; return@collect }
            val status = liveRepo.status.value
            // Never the very first match against a guide that's still being built.
            if (!status.loadedOnce) { matchMissed = true; return@collect }
            if (status.loading && _matches.value.isNotEmpty() && !pickPending) { matchMissed = true; return@collect }
            // Cleared when the full search starts (below), so a pick made while it waits still counts.
            val picked = pickPending
            val firstSearch = _matches.value.isEmpty()
            if (_matches.value.isEmpty() && status.loading) {
                _matching.value = true
                val w0 = LiveTvClock.nowMs()
                withTimeoutOrNull(10 * MINUTE) { liveRepo.status.first { !it.loading } }
                _matching.value = false
                LiveTvLoadReport.add("Sports matching waited ${(LiveTvClock.nowMs() - w0) / 1000} s for the guide to finish loading")
            }
            // Not while the player is open (unless you're on the Sports page).
            awaitNotWatching()
            matchMissed = false
            // Only the details of games already listed moved (a score update brought a network or
            // a nudged start time): the quick match (no guide read), at most every 2 minutes. The
            // next full search picks the details up. A full search for every such wiggle ran one
            // after another all afternoon on busy sports days.
            val games = key.firstOrNull() as? GamesKey
            val lastGames = lastFullKey?.firstOrNull() as? GamesKey
            val sameAsLastFull = lastFullKey != null && kick == lastFullKick &&
                key.drop(1) == lastFullKey?.drop(1) && games?.count == lastGames?.count && games?.games == lastGames?.games
            if (!firstSearch && !picked && sameAsLastFull) {
                if (LiveTvClock.nowMs() - lastQuickAt >= QUICK_MATCH_GAP) {
                    lastQuickAt = LiveTvClock.nowMs()
                    runCatching { runMatch(quickOnly = true) }
                }
                return@collect
            }
            // A real change soon after the last full search: quick channels now, the full search
            // once 10 minutes have passed since the last one (a channel pick doesn't wait).
            val wait = MIN_FULL_MATCH_GAP - (LiveTvClock.nowMs() - lastFullAt)
            if (!firstSearch && !picked && lastFullAt > 0L && wait > 0L) {
                if (LiveTvClock.nowMs() - lastQuickAt >= QUICK_MATCH_GAP) {
                    lastQuickAt = LiveTvClock.nowMs()
                    runCatching { runMatch(quickOnly = true) }
                }
                val until = LiveTvClock.nowMs() + wait
                while (LiveTvClock.nowMs() < until && !pickPending) delay(1_000)
                if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
                awaitNotWatching()
            }
            lastFullKey = key
            lastFullKick = kick
            lastFullAt = LiveTvClock.nowMs()
            lastQuickAt = lastFullAt
            pickPending = false
            lastRun = LiveTvClock.nowMs()
            val why = kickReason ?: "games, channels or settings changed"
            kickReason = null
            val t0 = LiveTvClock.nowMs()
            runCatching { runMatch() }.onFailure { LiveTvLoadReport.add("Sports matching failed (${it.message?.take(120) ?: it::class.simpleName})") }
            val took = LiveTvClock.nowMs() - t0
            if (took > 2_000) LiveTvLoadReport.add("Sports matching took ${LiveTvLoadReport.seconds(took)} s (page open: ${viewers.value > 0}; for: $why)")
            lastMatchAt = LiveTvClock.nowMs()
            runCatching { saveMatches() }
        }
    }

    /** The games, for telling a new or removed game from details moving (see [matchLoop]). */
    private data class GamesKey(val count: Int, val games: Long, val details: Long)
    private val matchKick = MutableStateFlow(0)
    /** What asked for the next search. */
    @Volatile private var kickReason: String? = null
    private fun kickMatch(reason: String) { kickReason = reason; matchKick.value++ }
    @Volatile private var lastMatchAt = 0L
    /** A round was put off (app in the background, Live TV updating): run it at the next chance. */
    @Volatile private var matchMissed = false

    /** Waits while a player screen is open; the Sports page being open ends the wait. */
    private suspend fun awaitNotWatching() {
        if (viewers.value == 0) VideoPlaying.awaitLiveTune()
        if (viewers.value > 0 || VideoPlaying.open.value == 0) return
        val t0 = LiveTvClock.nowMs()
        combine(VideoPlaying.open, viewers) { playing, v -> v > 0 || playing == 0 }.first { it }
        // Back from the video: a moment for the screen to settle first.
        if (viewers.value == 0) delay(5_000)
        LiveTvLoadReport.add("Sports matching waited ${(LiveTvClock.nowMs() - t0) / 1000} s while video was playing")
    }

    private val saveMatchLock = SynchronizedObject()
    private fun saveMatches() = synchronized(saveMatchLock) {
        if (!initialMatchesRead) return@synchronized
        val arr = JSONArray()
        for ((id, list) in _matches.value) {
            val o = JSONObject().put("id", id)
            val items = JSONArray()
            list.forEach { m ->
                items.put(JSONObject().put("k", m.channel.key).put("s", m.score).put("h", m.how.englishText()).put("hr", m.how.encode())
                    .put("q", m.quality ?: JSONObject.NULL).put("c", m.catchup)
                    .also { row -> m.guideEvidenceTitle?.let { row.put("guideTitle", it) } })
            }
            arr.put(o.put("m", items))
        }
        LiveTvFiles.writeSmall(DIR, "matches.json", arr.toString())
    }

    private fun restoreMatches(text: String, all: List<LiveChannel>) {
        val arr = JSONArray(text)
        // Only the channels last time's games used, not a lookup of every channel.
        val wanted = HashSet<String>()
        for (i in 0 until arr.length()) {
            val items = arr.getJSONObject(i).getJSONArray("m")
            for (j in 0 until items.length()) wanted += items.getJSONObject(j).getString("k")
        }
        val chans = HashMap<String, LiveChannel>(wanted.size * 2)
        if (wanted.isNotEmpty()) all.forEach { if (it.key in wanted) chans[it.key] = it }
        val out = HashMap<String, List<ChannelMatch>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val items = o.getJSONArray("m")
            val list = ArrayList<ChannelMatch>()
            for (j in 0 until items.length()) {
                val it = items.getJSONObject(j)
                val ch = chans[it.getString("k")] ?: continue
                val how = it.optString("hr").takeIf { hr -> hr.isNotEmpty() }?.let(MatchReason::decode)
                    ?: MatchReason.fromEnglish(it.optString("h"))
                val title = if (!it.isNull("guideTitle")) it.getString("guideTitle") else how.guideEvidenceTitle(null)
                list += ChannelMatch(ch, it.getInt("s"), how, null, if (it.isNull("q")) null else it.getString("q"), it.optBoolean("c"), title)
            }
            if (list.isNotEmpty()) out[o.getString("id")] = list
        }
        synchronized(publishLock) {
            if (!fullMatchesPublished && out.isNotEmpty()) {
                _matches.update { current -> restoreUnsearchedMatches(out, current, recentSearches.keys) }
                LiveTvLoadReport.add("Sports: read last time's channels for ${out.size} games while matching again")
            }
        }
    }

    @Volatile private var pickPending = false

    private fun matchingChannels(all: List<LiveChannel>, live: LiveTvSettings, user: LiveUserState, resolved: SportsSettings): List<LiveChannel> {
        // Picks in hidden groups still count. Hidden playlists and parental controls always apply.
        val picked = SportsPickedChannels.keys(resolved)
        // Nothing hidden or locked: the channel list itself, not another copy of it.
        return all.filterOrSame { ch ->
            (ch.key in picked || (ch.key !in user.hiddenChannels && (resolved.includeHiddenGroups || ch.groupId !in user.hiddenGroups))) &&
                !user.hidesPlaylistOf(ch) &&
                !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
                !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
        }
    }

    // A completed explicit search wins over a bulk scan which started earlier. Remember the last
    // few searched games so the next regular scan can use their wider window too.
    private val recentSearches = LinkedHashMap<String, Long>()
    private var searchSequence = 0L
    @Volatile private var initialMatchesRead = false
    private var fullMatchesPublished = false
    private val publishLock = SynchronizedObject()
    private val manualSearch = Mutex()

    suspend fun findChannelsForGame(event: SportsEvent): Int = withContext(Dispatchers.Default) {
        manualSearch.withLock {
            val profile = prefs.activeProfile.value
            val generation = liveRepo.guideGeneration.value
            val all = liveRepo.allDisplayChannels.value
            check(all.isNotEmpty() || liveRepo.status.value.loadedOnce) { "Channels are still loading" }
            val before = prefs.sportsSettingsNow()
            val resolved = SportsPickedChannels.resolve(
                SportsSettings.fromJson(before).copy(showInSidebar = prefs.sportsShowInSidebarNow()), all)
            val live = prefs.currentSettings()
            val user = prefs.currentUserState()
            val channels = matchingChannels(all, live, user, resolved)
            val current = eventById(event.id) ?: event
            val peers = events.value.filterNot { it.id == current.id }
            val found = SportsMatcher().match(SportsMatcher.Input(peers + current, channels, user.channelQuality,
                live.epgOffsetMinutes * MINUTE, resolved, LiveTvClock.nowMs(), onlyEventId = current.id,
                excludedGuideTitles = SportsGuideTitleExclusions(follows.value.excludedGuideTitles),
                channelRanking = BackupOrder.ranking(live))).matches
            currentCoroutineContext().ensureActive()
            val rows = found[current.id].orEmpty()
            synchronized(publishLock) {
                check(profile == prefs.activeProfile.value && generation == liveRepo.guideGeneration.value &&
                    before == prefs.sportsSettingsNow() && all === liveRepo.allDisplayChannels.value &&
                    live == prefs.currentSettings() && user == prefs.currentUserState()) {
                    "Channels or guide changed during the search"
                }
                recentSearches.remove(current.id)
                recentSearches[current.id] = ++searchSequence
                if (recentSearches.size > 32) recentSearches.remove(recentSearches.keys.first())
                _matches.update { previous -> if (rows.isEmpty()) previous - current.id else previous + (current.id to rows) }
            }
            rebuildLiveScores()
            runCatching { saveMatches() }
            rows.size
        }
    }

    private suspend fun runMatch(quickOnly: Boolean = false) = withContext(Dispatchers.Default) {
        val requested = synchronized(publishLock) { recentSearches.toMap() }
        val live = prefs.currentSettings()
        val ranking = BackupOrder.ranking(live)
        val user = prefs.currentUserState()
        val all = liveRepo.allDisplayChannels.value
        val saved = settings.value
        val s = SportsPickedChannels.resolve(saved, all)
        val channels = matchingChannels(all, live, user, s)
        if (channels.isEmpty()) return@withContext
        _matching.value = true
        try {
            val now = LiveTvClock.nowMs()
            val shift = live.epgOffsetMinutes * MINUTE
            val f = follows.value
            val excluded = SportsGuideTitleExclusions(f.excludedGuideTitles)
            val guideLeagues = SportsCatalog.all.filter { it.guideOnly }
            val keys = channels.associateBy { it.key }
            // Channels found from names, listed networks and your picks go on game cards before
            // the much longer guide search. Channel names (event channels like "SMU @ Notre Dame")
            // are looked for in every game, since that's quick and such channels rarely have
            // guide listings; networks only for games on now or starting within 3 hours. Added
            // to what's already shown; the guide search's results replace them when it finishes.
            val quickAt = LiveTvClock.nowMs()
            val quickEvents = listingMatchEvents(now)
            if (quickEvents.isNotEmpty()) runCatching {
                matcher.match(SportsMatcher.Input(events = quickEvents, channels = channels, quality = user.channelQuality,
                    shiftMs = shift, settings = s, now = now, readGuide = false, networksUntil = now + 3 * HOUR,
                    excludedGuideTitles = excluded, channelRanking = ranking, byKey = keys))
            }.onSuccess { quick ->
                if (!quickOnly) LiveTvLoadReport.add("Sports quick channels: ${quick.matches.size} games in ${LiveTvClock.nowMs() - quickAt} ms")
                if (quick.matches.isNotEmpty()) {
                    synchronized(publishLock) {
                        // Quick (name-only) matches must not bring a stale channel back after an explicit search.
                        addMatches(quick.matches - recentSearches.keys, s)
                    }
                    rebuildLiveScores()
                }
            }
            if (quickOnly) return@withContext
            val days = HashMap<Long, List<SportsMatcher.GuideCandidate>>()
            for (offset in -1..1) {
                val start = dayStart(offset)
                days[start] = runCatching {
                    matcher.guideCandidates(start, dayStart(offset + 1), guideLeagues, f.words, keys, shift)
                }.getOrDefault(emptyList())
            }
            guideCandidates.value = days
            // This round's guide hits (the published copy catches up a moment later).
            val scheduled = listingMatchEvents(now) { days.values.flatMap { matcher.guideEvents(it, excluded, now) } }
            val extra = if (requested.isEmpty()) emptyList() else {
                val missing = requested.keys - scheduled.map { it.id }.toSet()
                known.value.filter { it.id in missing }
            }
            val result = matcher.match(
                SportsMatcher.Input(
                    events = scheduled + extra,
                    requestedIds = requested.keys,
                    channels = channels,
                    quality = user.channelQuality,
                    shiftMs = shift,
                    settings = s,
                    now = now,
                    // Nobody is looking at the Sports page: take short breaks so the phone stays smooth.
                    excludedGuideTitles = excluded,
                    gentle = viewers.value == 0,
                    channelRanking = ranking,
                    byKey = keys,
                )
            )
            synchronized(publishLock) {
                val refreshed = keepPicksMadeMeanwhile(result.matches, saved).toMutableMap()
                for ((id, search) in recentSearches) if (search != requested[id]) {
                    val newer = _matches.value[id]
                    if (newer == null) refreshed.remove(id) else refreshed[id] = newer
                }
                _matches.value = refreshed
                fullMatchesPublished = true
            }
            LiveTvLoadReport.add(result.summary)
            rebuildLiveScores()
        } finally {
            _matching.value = false
        }
    }

    /** [found] added to the channels already shown for each game (a channel already there keeps the higher score). */
    private fun addMatches(found: Map<String, List<ChannelMatch>>, s: SportsSettings) {
        val rank = SportsMatcher.preferenceRank(s)
        _matches.update { prev ->
            val next = prev.toMutableMap()
            for ((id, list) in found) {
                val byChannel = prev[id].orEmpty().associateByTo(LinkedHashMap()) { it.channel.key }
                for (m in list) {
                    val old = byChannel[m.channel.key]
                    if (old == null || m.score > old.score) byChannel[m.channel.key] = m
                }
                next[id] = SportsMatcher.sortMatches(byChannel.values.toList(), s.bestChannelFirst, rank).take(40)
            }
            next
        }
    }

    /**
     * A channel you fixed (or said isn't showing a game) while a search was already running:
     * that search started before your fix, so its results put the old channels back and your
     * fix looked wiped until the next search. Your fixes made since [before] go back on top of
     * the results straight away.
     */
    private fun keepPicksMadeMeanwhile(found: Map<String, List<ChannelMatch>>, before: SportsSettings): Map<String, List<ChannelMatch>> {
        val latest = settings.value
        if (latest.eventChannels == before.eventChannels && latest.blocked == before.blocked) return found
        val channels = liveRepo.allDisplayChannels.value
        val now = SportsPickedChannels.resolve(latest, channels)
        // Only the picks that changed, not a lookup of every channel.
        val wanted = now.eventChannels.filter { (id, _) -> before.eventChannels[id] != latest.eventChannels[id] }
            .values.mapTo(HashSet()) { it.substringBeforeLast('|') }
        val byKey = HashMap<String, LiveChannel>()
        if (wanted.isNotEmpty()) channels.forEach { if (it.key in wanted) byKey[it.key] = it }
        val out = HashMap(found)
        for ((id, v) in now.eventChannels) {
            if (before.eventChannels[id] == latest.eventChannels[id]) continue
            val ch = byKey[v.substringBeforeLast('|')] ?: continue
            val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
            out[id] = listOf(mine) + out[id].orEmpty().filter { it.channel.key != ch.key }
        }
        for (b in latest.blocked - before.blocked) {
            val id = out.keys.firstOrNull { b.startsWith("$it|") } ?: continue
            val key = b.removePrefix("$id|")
            out[id] = out[id].orEmpty().filter { it.channel.key != key }
        }
        return out
    }

    // ------------------------------------------------------------------ scores elsewhere in the app

    /**
     * Channel key -> the live game it's showing: the game you picked to watch on that channel
     * (from its game page), else a sure match, else a likely one when it's the only live game
     * that channel could be showing, else any match the Sports page shows when it's the only live
     * game on that channel (a channel with no guide, matched only by its network's name). Two
     * live games on one channel and nothing we're sure of: no game, rather than the wrong score.
     * Streams from your sports add-ons belong to their game, so they count as that game too.
     */
    private fun rebuildLiveScores() {
        val evs = events.value.associateBy { it.id }
        val perChannel = HashMap<String, MutableList<Pair<SportsEvent, ChannelMatch>>>()
        val excluded = SportsGuideTitleExclusions(follows.value.excludedGuideTitles)
        // A channel found through its guide or its network drops the game once its guide has had
        // something else entirely on for a while (Saturday Night Live after the game was matched).
        val guideNow = LiveTvClock.nowMs() - (runCatching { LiveTvPreferences.currentSettings().epgOffsetMinutes }.getOrDefault(0) * MINUTE)
        val shows = liveRepo.programs.value
        fun somethingElseOn(ev: SportsEvent, m: ChannelMatch): Boolean {
            if (m.how !is MatchReason.Guide && m.how !is MatchReason.ListedByEspn) return false
            val p = shows[m.channel.key]?.firstOrNull { guideNow >= it.startMs && guideNow < it.stopMs } ?: return false
            // A game often runs past its slot in the guide: give it a while before believing the guide.
            if (guideNow - p.startMs < OVERRUN_GRACE_MS) return false
            return !SportsMatcher.couldBeGame(ev, p)
        }
        fun collect(all: Map<String, List<ChannelMatch>>) {
            for ((id, list) in all) {
                val ev = evs[id] ?: continue
                if (ev.state != GameState.LIVE) continue
                list.filter { it.score > 0 && !excluded.hides(it) && !somethingElseOn(ev, it) }.forEach { m -> perChannel.getOrPut(m.channel.key) { ArrayList() } += ev to m }
            }
        }
        collect(_matches.value)
        collect(_addonLive.value)
        val out = HashMap<String, SportsEvent>()
        val cards = HashMap<String, SportsEvent>()
        for ((key, found) in perChannel) {
            val sure = found.filter { it.second.sure }
            val likely = found.filter { it.second.score >= LIKELY_SCORE }
            val ev = when {
                sure.isNotEmpty() -> sure.maxByOrNull { it.second.score }?.first
                likely.isNotEmpty() -> likely.takeIf { l -> l.map { it.first.id }.distinct().size == 1 }?.first()?.first
                found.map { it.first.id }.distinct().size == 1 -> found.first().first
                else -> null
            } ?: continue
            cards[key] = ev
            if (ev.hasScore) out[key] = ev
        }
        // The game you picked on this channel wins: you told us what it's showing.
        SportsLive.picked.value?.let { (key, id) ->
            val ev = evs[id]?.takeIf { it.state == GameState.LIVE } ?: return@let
            cards[key] = ev
            if (ev.hasScore) out[key] = ev else out.remove(key)
        }
        SportsLive.byChannel.value = out
        SportsLive.cardByChannel.value = cards
    }

    /**
     * Score Delay: held-back changes show when they're due, scores elsewhere in the app follow
     * what the Sports page shows, and Scoring Alerts go off when the delayed score moves.
     */
    private fun watchDelayedScores() {
        scope.launch {
            scoreDelay.nextChangeAt.collectLatest { at ->
                if (at == null) return@collectLatest
                delay((at - LiveTvClock.nowMs()).coerceAtLeast(0L) + 50L)
                delayTick.value++
            }
        }
        scope.launch {
            var before: Map<String, SportsEvent> = emptyMap()
            events.collect { list ->
                val now = list.associateBy { it.id }
                if (scoreDelayMs.value > 0 && before.isNotEmpty()) {
                    runCatching { rebuildLiveScores() }
                    list.filter { ev -> before[ev.id].let { it != null && it !== ev && (it.sides != ev.sides || it.state != ev.state) } }
                        .groupBy { it.leagueId }
                        .forEach { (leagueId, changed) ->
                            val league = SportsCatalog.league(leagueId) ?: return@forEach
                            noticeScoring(league, changed.mapNotNull { before[it.id] }, changed)
                        }
                }
                before = now
            }
        }
    }

    /**
     * A team you follow (or a game you asked alerts for) scored, or its game just finished:
     * tell the app (Scoring Alerts; full time comes with the final score).
     */
    private fun noticeScoring(league: League, before: List<SportsEvent>, after: List<SportsEvent>) {
        val f = follows.value
        val alerts = settings.value.scoringAlerts
        val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
        if (!alerts && picked.isEmpty()) return
        val old = before.associateBy { it.id }
        for (ev in after) {
            val prev = old[ev.id] ?: continue
            val chosen = ev.id in picked
            fun mine(teamId: String) = alerts && (f.followsTeam(league.id, teamId) || league.id in f.leagues)
            // Full time: once, as the game goes from live to finished.
            if (ev.state == GameState.POST && prev.state == GameState.LIVE) {
                if (ev.hasScore && (chosen || ev.sides.any { mine(it.team.id) })) {
                    val side = ev.sides.firstOrNull { mine(it.team.id) } ?: ev.sides.firstOrNull() ?: continue
                    SportsLive.alert(SportsAlert(ev, side.team, league, final = true))
                }
                continue
            }
            if (ev.state != GameState.LIVE || !ev.hasScore) continue
            if (!prev.hasScore) continue
            for (side in ev.sides) {
                if (!chosen && !mine(side.team.id)) continue
                val was = prev.sides.firstOrNull { it.team.id == side.team.id }?.score?.toDoubleOrNull() ?: continue
                val nowScore = side.score?.toDoubleOrNull() ?: continue
                if (nowScore > was) SportsLive.alert(SportsAlert(RugbyLive.fix(ev, rugbyLive.value, LiveTvClock.nowMs()), side.team, league))
            }
        }
    }

    // ------------------------------------------------------------------ tables

    private val teamCache = SyncMap<String, List<TeamInfo>>()
    private val _standings = MutableStateFlow<Map<String, Standings>>(emptyMap())
    /** League tables looked at (or needed for My Sports' row headers), by league id. */
    val standings: StateFlow<Map<String, Standings>> = _standings.asStateFlow()
    private val noTable = SyncMap<String, Long>()
    private val tableLocks = SyncMap<String, Mutex>()

    /** Whether [league] might have a table (it's asked once; one without is left out after that). */
    fun mayHaveTable(league: League): Boolean {
        if (noTable.containsKey(league.id) && LiveTvClock.nowMs() - (noTable[league.id] ?: 0L) < 12 * HOUR) return false
        if (league.guideOnly) return false
        if (league.id.startsWith("tsdb/")) return league.kind != LeagueKind.EVENT
        if (league.espnPath == null) return false
        if (league.espnPath == "cricket/panel") return false
        if (league.kind == LeagueKind.EVENT) return league.sport == Sport.RACING && league.id in RACING_TABLES
        return league.sport !in setOf(Sport.GOLF, Sport.TENNIS, Sport.FIGHTING, Sport.WRESTLING, Sport.DARTS, Sport.SNOOKER)
    }

    internal suspend fun matchCenterStandings(event: SportsEvent): MatchCenterStandings? {
        val policy = settings.value
        if (policy.hideScores) return null
        val league = SportsCatalog.league(event.leagueId)?.takeIf(::mayHaveTable) ?: return null
        val table = matchCenterTables.load(league, event, _standings.value[league.id], policy.scoreDelaySeconds * 1_000L) { events.value }
        val current = settings.value
        return table.takeIf { !current.hideScores && current.scoreDelaySeconds == policy.scoreDelaySeconds }
    }

    /** Leagues for the Tables page, in My Sports' order. */
    fun tableLeagues(f: SportsFollows = follows.value): List<League> {
        val ids = LinkedHashSet<String>()
        for (key in SportsRows.rowKeys(f)) {
            when {
                key.startsWith("t:") -> f.teams.firstOrNull { "t:${it.key}" == key }?.let { t ->
                    ids += t.leagueId
                    SportsCatalog.relatedLeagues(t.leagueId).filter { it in EUROPEAN_TABLES }.forEach { ids += it }
                }
                key.startsWith("l:") -> ids += key.removePrefix("l:")
            }
        }
        return ids.mapNotNull { SportsCatalog.league(it) }.filter { mayHaveTable(it) }
    }

    /**
     * [leagueId]'s table: from memory when it's under an hour old ([force]: fetched again),
     * otherwise from ESPN or the nuvio-data file, with recent form and places moved since the
     * last round. Null when the league has no table (or it can't be had right now).
     */
    suspend fun standings(leagueId: String, force: Boolean = false): Standings? = withContext(Dispatchers.Default) {
        val league = SportsCatalog.league(leagueId) ?: return@withContext null
        val lock = tableLocks.getOrPut(leagueId) { Mutex() }
        lock.lock()
        try {
            val now = LiveTvClock.nowMs()
            _standings.value[leagueId]?.let { if (!force && now - it.fetchedAt < HOUR) return@withContext it }
            if (!mayHaveTable(league)) return@withContext null
            val fileName = "table_${safe(leagueId)}.json"
            val raw = runCatching {
                if (leagueId.startsWith("tsdb/")) feeds.footballLeagueRaw(leagueId.removePrefix("tsdb/"))
                else feeds.standingsRaw(Standings.espnUrl(league) ?: return@withContext null)
            }.getOrElse {
                // No connection: the last copy (it says how old it is on the page).
                val old = LiveTvFiles.readSmall(DIR, fileName)
                val at = old?.substringBefore('\n')?.toLongOrNull() ?: return@withContext _standings.value[leagueId]
                return@withContext (parseTable(league, old.substringAfter('\n'), at) ?: _standings.value[leagueId])
                    ?.also { st -> _standings.update { it + (leagueId to st) } }
            }
            var table = parseTable(league, raw, now)
            if (table == null) {
                noTable[leagueId] = now
                return@withContext null
            }
            runCatching { LiveTvFiles.writeSmall(DIR, fileName, "$now\n$raw") }
            // Form (the last five as squares): from the last six weeks' results (one request).
            if (table.kind != StandingsKind.RACING && table.source == "ESPN") {
                val recent = known.value.filter { it.leagueId == leagueId }
                val past = runCatching {
                    SportsFeeds.parseScoreboard(league, feeds.scoreboardRaw(league, SportsDates.dayKey(now - 42 * DAY), SportsDates.dayKey(now)))
                }.getOrDefault(emptyList())
                table = Standings.withForm(table, Standings.formFrom((past + recent).distinctBy { it.espnId ?: it.id }, leagueId))
            }
            // Team colours for the rows: the league's team list (kept for a week), else games we know.
            if (table.kind != StandingsKind.RACING) {
                val listed = if (league.espnPath != null) runCatching { leagueTeams(league) }.getOrDefault(emptyList()).associateBy { it.id } else emptyMap()
                val fam = SportsCatalog.teamFamily(leagueId)
                val seen = HashMap<String, TeamInfo>()
                if (listed.size < table.groups.sumOf { it.rows.size }) known.value.forEach { ev ->
                    ev.sides.forEach { sd -> if (sd.team.color != null && SportsCatalog.teamFamily(sd.team.leagueId) == fam && sd.team.id !in seen) seen[sd.team.id] = sd.team }
                }
                table = table.copy(groups = table.groups.map { g ->
                    g.copy(rows = g.rows.map { r ->
                        val t = listed[r.id]?.takeIf { it.color != null || it.altColor != null } ?: seen[r.id]
                        if (t == null) r else r.copy(color = t.color, altColor = t.altColor, logo = r.logo ?: t.logo)
                    })
                })
            }
            // Places moved since the last round (remembered on this device).
            val memName = "table_moves_${safe(leagueId)}.json"
            val (moved, save) = Standings.withChanges(table, LiveTvFiles.readSmall(DIR, memName))
            runCatching { LiveTvFiles.writeSmall(DIR, memName, save) }
            _standings.update { it + (leagueId to moved) }
            moved
        } finally {
            lock.unlock()
        }
    }

    private suspend fun parseTable(league: League, raw: String, at: Long): Standings? = runCatching {
        val labels = standingsLabels()
        if (league.id.startsWith("tsdb/")) Standings.parseTsdb(league, raw, at, labels) else Standings.parseEspn(league, raw, at, labels)
    }.getOrNull()?.takeIf { s -> s.groups.any { it.rows.isNotEmpty() } }

    /** The table's words (AFCON zones, "Group A") in the language on screen. */
    private suspend fun standingsLabels() = StandingsLabels(
        afconQualified = getString(Res.string.livetv_sports_afcon_qualified_finals),
        afconHosts = getString(Res.string.livetv_sports_afcon_qualified_hosts),
        afconInPlace = getString(Res.string.livetv_sports_afcon_in_place),
        afconOut = getString(Res.string.livetv_sports_afcon_cant_qualify),
        groupTemplate = getString(Res.string.livetv_sports_standings_group),
    )

    /** The tables My Sports' row headers need ("2nd in Premier League"): your teams' own leagues. */
    suspend fun loadTeamTables() {
        val ids = follows.value.teams.map { it.leagueId }.distinct()
        for (id in ids) {
            val l = SportsCatalog.league(id) ?: continue
            if (!mayHaveTable(l)) continue
            runCatching { standings(id) }
        }
    }

    /** A team as the app knows it (colours and logo from its league's team list), for a row of a table. */
    fun teamFor(leagueId: String, row: StandingsRow): TeamInfo {
        val league = SportsCatalog.league(leagueId)
        val info = league?.let { l -> (teamCache[l.id] ?: cachedTeams(l)).firstOrNull { it.id == row.id } }
            ?: tsdbTeams[leagueId]?.firstOrNull { it.id == row.id }
            ?: known.value.asSequence().flatMap { it.sides.asSequence() }.map { it.team }
                .firstOrNull { it.id == row.id && SportsCatalog.teamFamily(it.leagueId) == SportsCatalog.teamFamily(leagueId) }
        return info?.copy(leagueId = leagueId, logo = info.logo ?: row.logo)
            ?: TeamInfo(leagueId, row.id, row.shortName, row.name, row.abbr, null, null, null, row.logo)
    }

    /** A team's games for its card: results and games to come (another team's season is fetched and kept for an hour). */
    suspend fun teamGames(team: TeamInfo): List<SportsEvent> = withContext(Dispatchers.Default) {
        val fam = SportsCatalog.teamFamily(team.leagueId)
        fun mine(ev: SportsEvent) = ev.sides.any { it.team.id == team.id && SportsCatalog.teamFamily(it.team.leagueId) == fam }
        val now = LiveTvClock.nowMs()
        val league = SportsCatalog.league(team.leagueId)
        val followed = follows.value.teams.any { it.leagueId == team.leagueId && it.teamId == team.id }
        val cur = lookedUp.value[team.key]
        val path = league?.espnPath
        if (!followed && league != null && path != null && (cur == null || now - cur.fetchedAt > HOUR)) {
            val raws = ArrayList<Pair<League, String>>()
            runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = false) }.getOrNull()?.let { raws += league to it }
            if (path.startsWith("soccer/") || league.national) {
                runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = true) }.getOrNull()?.let { raws += league to it }
            }
            if (raws.isNotEmpty()) {
                val list = mergeSchedule(raws)
                lookedUp.update { m -> (m + (team.key to LeagueData(list, now, null))).entries.sortedByDescending { it.value.fetchedAt }.take(6).associate { it.key to it.value } }
            }
        }
        known.value.filter(::mine).distinctBy { dedupeKey(it) }.sortedBy { it.startMs }
    }

    suspend fun teams(league: League): List<TeamInfo> = withContext(Dispatchers.Default) {
        if (league.id.startsWith("tsdb/")) {
            if (tsdbTeams[league.id] == null) runCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
                if (applyTsdbIndex(raw)) {
                    tsdbIndexAt = LiveTvClock.nowMs()
                    runCatching { LiveTvFiles.writeSmall(DIR, "tsdb_index.json", raw) }
                }
            }
            return@withContext tsdbTeams[league.id].orEmpty()
        }
        // Countries: the same list whichever international competition you open.
        if (league.national) {
            val all = LinkedHashMap<String, TeamInfo>()
            for (l in SportsCatalog.leagues.filter { it.national && it.nationalGroup == league.nationalGroup }) {
                leagueTeams(l).forEach { t -> if (t.id !in all) all[t.id] = if (l.id == league.id) t else t.copy(leagueId = league.id) }
            }
            return@withContext all.values.sortedBy { it.fullName.lowercase() }
        }
        leagueTeams(league)
    }

    private suspend fun leagueTeams(league: League): List<TeamInfo> {
        teamCache[league.id]?.let { return it }
        if (league.espnPath == null) return emptyList()
        val name = "teams_${safe(league.id)}.json"
        val fresh = LiveTvFiles.exists(DIR, name) && LiveTvClock.nowMs() - LiveTvFiles.lastModified(DIR, name) < 7 * DAY
        val raw = (if (fresh) LiveTvFiles.readSmall(DIR, name) else null)
            ?: runCatching { feeds.teamsRaw(league).also { runCatching { LiveTvFiles.writeSmall(DIR, name, it) } } }.getOrNull()
            ?: LiveTvFiles.readSmall(DIR, name)
            ?: return emptyList()
        val list = runCatching { SportsFeeds.parseTeams(league, raw) }.getOrDefault(emptyList())
            .sortedBy { (it.location ?: it.fullName).lowercase() }
        if (list.isNotEmpty()) teamCache[league.id] = list
        return list
    }

    /** A game's summary as last asked: when, the score then, its scoring plays and the rest. */
    private class GameSummary(
        val at: Long, val sig: String, val plays: List<ScoringPlay>, val extras: GameExtras,
        /** The game's videos in ESPN's summary (highlights, big plays). */
        val videos: List<SportsVideos.Video> = emptyList()
    )
    private val summaryCache = SyncMap<String, GameSummary>()

    private suspend fun summaryFor(ev: SportsEvent): GameSummary? = withContext(Dispatchers.Default) {
        val league = SportsCatalog.league(ev.leagueId) ?: return@withContext null
        if (league.kind != LeagueKind.TEAMS) return@withContext null
        val tsdbId = if (league.espnPath == null && ev.id.startsWith("tsdb:") && ev.home != null) ev.id.substringAfterLast(':') else null
        val id = ev.espnId ?: tsdbId ?: return@withContext null
        if (league.espnPath == null && tsdbId == null) return@withContext null
        val sig = "${ev.away?.score}-${ev.home?.score}-${ev.state}"
        val cached = summaryCache[ev.id]
        if (cached != null && cached.sig == sig && LiveTvClock.nowMs() - cached.at < (if (ev.state == GameState.LIVE) 25_000 else 30 * MINUTE)) return@withContext cached
        if (tsdbId != null && ev.state == GameState.PRE) return@withContext null
        val root = runCatching {
            if (tsdbId != null) SportsFeeds.tsdbSummary(feeds.tsdbGameRaw(tsdbId), ev) else feeds.summaryJson(league, id)
        }.getOrNull() ?: return@withContext cached
        val plays = if (ev.state == GameState.PRE) emptyList() else runCatching { SportsFeeds.parseSummary(root) }.getOrDefault(emptyList())
        val extras = runCatching { SportsExtras.parse(root, ev, league.sport) }.getOrDefault(GameExtras())
        val clips = if (tsdbId != null || ev.state == GameState.PRE) emptyList() else runCatching { SportsVideos.espn(root) }.getOrDefault(emptyList())
        GameSummary(LiveTvClock.nowMs(), sig, plays, extras, clips).also { summaryCache[ev.id] = it }
    }

    /** The game's scoring plays (touchdowns, goals…), when ESPN has them. */
    suspend fun scoringPlays(ev: SportsEvent): List<ScoringPlay> {
        if (ev.state == GameState.PRE) return emptyList()
        val plays = summaryFor(ev)?.plays.orEmpty()
        // Score Delay: a play past the score shown waits until that score shows.
        return if (scoreDelayMs.value > 0) SportsScoreDelay.playsUpTo(plays, ev) else plays
    }

    /** Everything else about the game ESPN has (see [GameExtras]); null when there's nothing to ask. */
    suspend fun gameExtras(ev: SportsEvent): GameExtras? = gameExtras(ev, scoreDelayMs.value)

    private suspend fun gameExtras(ev: SportsEvent, delayMs: Long): GameExtras? {
        val summary = summaryFor(ev) ?: return null
        if (delayMs <= 0 || ev.state != GameState.LIVE) return summary.extras
        // Score Delay: live stats and win chances as they were that long ago (none until then).
        return synchronized(delayedExtrasLock) {
            // Moved to the end: the games looked at most recently are the ones kept.
            val l = delayedExtras.remove(ev.id) ?: ArrayDeque()
            delayedExtras[ev.id] = l
            if (l.lastOrNull()?.first != summary.at) l.addLast(summary.at to summary.extras)
            val cutoff = LiveTvClock.nowMs() - delayMs
            while (l.size > 1 && l[1].first <= cutoff) l.removeFirst()
            while (delayedExtras.size > 12) delayedExtras.remove(delayedExtras.keys.first())
            l.first().takeIf { it.first <= cutoff }?.second
        }
    }

    internal suspend fun matchCenterExtras(event: SportsEvent): GameExtras? {
        val policy = settings.value
        if (policy.hideScores) return null
        val extras = gameExtras(event, policy.scoreDelaySeconds * 1_000L) ?: return null
        val current = settings.value
        if (current.hideScores || current.scoreDelaySeconds != policy.scoreDelaySeconds) return null
        return if (event.state == GameState.PRE) extras.copy(stats = emptyList(), incidents = emptyList()) else extras
    }

    /** Score Delay: a live game's extras by when they arrived, oldest first. */
    private val delayedExtras = LinkedHashMap<String, ArrayDeque<Pair<Long, GameExtras>>>()
    private val delayedExtrasLock = SynchronizedObject()

    // ------------------------------------------------------------------ your choices

    fun updateSettings(transform: (SportsSettings) -> SportsSettings) {
        // The change starts from what this profile sees (its own Sports on/off included);
        // saving keeps the shared settings' on/off as the first profile's (see
        // LiveTvPreferences.editSportsSettings).
        val flag = prefs.sportsShowInSidebarNow()
        prefs.editSportsSettings { raw -> editSportsSettingsJson(raw) { s -> transform(s.copy(showInSidebar = flag)) } }
    }

    /** Sports on or off for the profile in use (Settings → Menu & Features). */
    fun setShowInSidebar(on: Boolean) = prefs.setSportsShowInSidebar(on)

    /** Turn a league on or off for All Events (Edit League List); a league just turned on is fetched right away. */
    fun toggleLeagueShown(league: League) {
        updateSettings { SportsCatalog.toggleShown(league, it) }
        kick.value++
    }

    /** Turns all of [leagues] on or off for All Events (leagues you follow stay on). */
    fun setLeaguesShown(leagues: Collection<League>, on: Boolean) {
        val mine = followedLeagueIds(follows.value)
        updateSettings { SportsCatalog.setShown(leagues, on, mine, it) }
        kick.value++
    }

    /** In your region and switched off (not counting leagues you follow): the "hidden" count on All Events. */
    fun hiddenLeagueCount(s: SportsSettings = settings.value, f: SportsFollows = follows.value): Int {
        val region = SportsCatalog.regionOf(s)
        val mine = followedLeagueIds(f)
        return SportsCatalog.all.count { region in it.regions && !SportsCatalog.shown(it, s) && it.id !in mine }
    }

    fun updateFollows(transform: (SportsFollows) -> SportsFollows) {
        var listingChanged = false
        prefs.editSportsMine { raw ->
            val previous = SportsFollows.fromJson(raw)
            val next = transform(previous)
            listingChanged = previous.listingSources != next.listingSources
            next.toJson()
        }
        if (listingChanged) {
            pickPending = true
            kickMatch("event listings changed")
        }
        kick.value++
    }

    fun toggleTeam(team: TeamInfo) {
        val adding = follows.value.followedTeam(team) == null
        updateFollows { f ->
            val had = f.followedTeam(team)
            if (had != null) f.copy(teams = f.teams - had)
            else f.copy(teams = f.teams + FollowedTeam(team.leagueId, team.id, team.name, team.abbr, team.color, team.logo), setUp = true)
        }
        if (adding) GameAlerts.onFollowed(team.name)
    }

    /** Moves a row of My Sports from [from] to [to] (Arrange My Sports). */
    fun moveRow(from: Int, to: Int) = updateFollows { f ->
        val keys = SportsRows.rowKeys(f).toMutableList()
        if (from !in keys.indices || to !in keys.indices) f
        else {
            keys.add(to, keys.removeAt(from))
            f.copy(order = keys)
        }
    }

    /** A league's own row under My Sports (and its button in All Events): on or off. */
    /** Follows (or stops following) every one of [ids] at once, e.g. all of a sport's leagues. */
    fun setPins(ids: Collection<String>, on: Boolean) {
        val set = ids.toSet()
        val added = if (on) set.filter { it !in follows.value.pins } else emptyList()
        updateFollows { f ->
            if (on) f.copy(pins = f.pins + ids.filter { it !in f.pins }, unpinned = f.unpinned - set, setUp = true)
            else f.copy(pins = f.pins.filter { it !in set }, unpinned = f.unpinned + set)
        }
        added.forEach { id -> SportsCatalog.league(id)?.let { GameAlerts.onFollowed(it.name) } }
    }

    fun togglePin(leagueId: String) {
        val adding = leagueId !in follows.value.pins
        updateFollows { f ->
            if (leagueId in f.pins) f.copy(pins = f.pins - leagueId, unpinned = f.unpinned + leagueId)
            else f.copy(pins = f.pins + leagueId, unpinned = f.unpinned - leagueId, setUp = true)
        }
        if (adding) SportsCatalog.league(leagueId)?.let { GameAlerts.onFollowed(it.name) }
    }

    fun toggleLeague(leagueId: String) {
        val adding = leagueId !in follows.value.leagues
        updateFollows { f ->
            f.copy(leagues = if (leagueId in f.leagues) f.leagues - leagueId else f.leagues + leagueId, setUp = true)
        }
        if (adding) SportsCatalog.league(leagueId)?.let { GameAlerts.onFollowed(it.name) }
    }

    fun addWord(word: String) {
        val w = word.trim()
        if (w.length < 3) return
        updateFollows { f -> if (f.words.any { it.equals(w, true) }) f else f.copy(words = f.words + w, setUp = true) }
    }

    fun removeWord(word: String) = updateFollows { f -> f.copy(words = f.words.filterNot { it.equals(word, true) }) }

    fun addExcludedGuideTitle(title: String) = updateFollows { f ->
        f.copy(excludedGuideTitles = SportsGuideTitleExclusions.unique(f.excludedGuideTitles + title))
    }

    fun removeExcludedGuideTitle(title: String) = updateFollows { f ->
        f.copy(excludedGuideTitles = f.excludedGuideTitles - title)
    }

    fun markSetUp() = updateFollows { it.copy(setUp = true) }

    fun isReminded(ev: SportsEvent): Boolean = follows.value.reminders.any { it.eventId == ev.id }

    fun toggleReminder(ev: SportsEvent) {
        val adding = !isReminded(ev)
        updateFollows { f ->
            if (f.reminders.any { it.eventId == ev.id }) f.copy(reminders = f.reminders.filterNot { it.eventId == ev.id })
            else f.copy(reminders = (f.reminders.filter { it.startMs > LiveTvClock.nowMs() - 3 * HOUR } + SportsReminder(ev.id, ev.title, ev.startMs)))
        }
        // A reminder can't show without notifications: ask for them now.
        if (adding) GameAlerts.askForNotifications()
    }

    /** This game's reminder: open the game by itself when it starts, or just tell you (sets a reminder if there wasn't one). */
    fun setAutoSwitch(ev: SportsEvent, on: Boolean) {
        updateFollows { f ->
            val has = f.reminders.any { it.eventId == ev.id }
            f.copy(reminders = if (has) f.reminders.map { if (it.eventId == ev.id) it.copy(autoSwitch = on) else it }
                else f.reminders + SportsReminder(ev.id, ev.title, ev.startMs, on))
        }
        GameAlerts.askForNotifications()
    }

    /** Whether [ev]'s reminder opens the game by itself: its own choice, else the setting. */
    fun switchesFor(ev: SportsEvent): Boolean =
        follows.value.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.value.autoSwitch

    fun dropReminder(eventId: String) = updateFollows { f -> f.copy(reminders = f.reminders.filterNot { it.eventId == eventId }) }

    /** Score alerts for just this game (its scores and the final result), without following its teams. */
    fun toggleGameAlerts(ev: SportsEvent) {
        val adding = follows.value.alertGames.none { it.eventId == ev.id }
        updateFollows { f ->
            val since = LiveTvClock.nowMs() - ALERT_GAME_KEEP
            if (f.alertGames.any { it.eventId == ev.id }) f.copy(alertGames = f.alertGames.filterNot { it.eventId == ev.id })
            else f.copy(alertGames = f.alertGames.filter { it.startMs > since } + GameAlertPick(ev.id, ev.leagueId, ev.startMs))
        }
        // Alerts can't show without notifications: ask for them now.
        if (adding) GameAlerts.askForNotifications()
    }

    /** Whether this game's scores come as alerts already: a team or league you follow, with Scoring Alerts on. */
    fun alertsFromFollows(ev: SportsEvent, f: SportsFollows = follows.value): Boolean =
        settings.value.scoringAlerts && (ev.leagueId in f.leagues || ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) })

    /** "This is the right channel" for [ev]. With [forNetworks], also for every game the same network has from now on. */
    fun pickChannel(ev: SportsEvent, channelKey: String, forNetworks: Boolean, forTeam: TeamInfo? = null, forLeague: Boolean = false) {
        updateSettings { s ->
            val keep = s.eventChannels.filterValues { v -> (v.substringAfterLast('|').toLongOrNull() ?: 0L) > LiveTvClock.nowMs() - 3 * DAY }
            s.copy(
                eventChannels = keep + (ev.id to "$channelKey|${ev.startMs}"),
                networkChannels = if (forNetworks) s.networkChannels + ev.broadcasts.associate { SportsMatcher.networkKey(it) to channelKey } else s.networkChannels,
                teamChannels = if (forTeam != null) s.teamChannels + (teamChannelKey(ev.leagueId, forTeam.id) to channelKey) else s.teamChannels,
                leagueChannels = if (forLeague) s.leagueChannels + (ev.leagueId to channelKey) else s.leagueChannels,
                blocked = s.blocked - "${ev.id}|$channelKey"
            )
        }
        // Show it on the game straight away, and search again now.
        liveRepo.allDisplayChannels.value.firstOrNull { it.key == channelKey }?.let { ch ->
            val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
            synchronized(publishLock) {
                _matches.update { old -> old + (ev.id to (listOf(mine) + old[ev.id].orEmpty().filter { it.channel.key != channelKey })) }
            }
        }
        pickPending = true
        kickMatch("a channel pick")
    }

    /** "Not this channel" for [ev] (and it stops being used for its network). */
    fun blockChannel(ev: SportsEvent, channelKey: String) {
        updateSettings { s ->
            s.copy(
                blocked = (s.blocked + "${ev.id}|$channelKey").toList().takeLast(400).toSet(),
                eventChannels = s.eventChannels.filterNot { (id, v) -> id == ev.id && v.substringBeforeLast('|') == channelKey },
                networkChannels = s.networkChannels.filterNot { (n, key) -> key == channelKey && ev.broadcasts.any { SportsMatcher.networkKey(it) == n } },
                teamChannels = s.teamChannels.filterNot { (t, key) -> key == channelKey && ev.sides.any { teamChannelKey(ev.leagueId, it.team.id) == t } },
                leagueChannels = s.leagueChannels.filterNot { (l, key) -> key == channelKey && l == ev.leagueId }
            )
        }
        synchronized(publishLock) {
            _matches.update { old -> old[ev.id]?.let { old + (ev.id to it.filter { m -> m.channel.key != channelKey }) } ?: old }
        }
        pickPending = true
        kickMatch("a channel pick")
    }

    fun clearFixes() = updateSettings { it.copy(networkChannels = emptyMap(), eventChannels = emptyMap(), blocked = emptySet(), teamChannels = emptyMap(), leagueChannels = emptyMap()) }

    /** The channel to tune for a reminder or "watch now": the best match, if any. */
    fun bestChannel(eventId: String): ChannelMatch? =
        visibleChannelMatches.value[eventId]?.let { own ->
            val ranking = BackupOrder.ranking(prefs.settings.value)
            ChannelRegions.regionFirst(orderSportsMatches(own, ranking), settings.value.channelRegion)
        }?.firstOrNull()

    /** Opened cards and explicit reminders still resolve when their listing source is hidden. */
    fun eventById(id: String): SportsEvent? = events.value.firstOrNull { it.id == id } ?: known.value.firstOrNull { it.id == id }
        ?: fixtureData.value.values.firstNotNullOfOrNull { data -> data.events.firstOrNull { it.id == id } }
            ?.let { timed(it, LiveTvClock.nowMs()) }
        ?: guideData.value.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }
            ?.let { timed(it, LiveTvClock.nowMs()) }

    fun channelsForPicker(): List<LiveChannel> = liveRepo.allDisplayChannels.value

    /** League Networks: use this channel for the network (saved, and synced with the other Sports settings). */
    fun pickLeagueNetwork(networkId: String, channelKey: String) =
        updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels + (networkId to channelKey)) }

    /** League Networks: back to the automatic channel. */
    fun resetLeagueNetwork(networkId: String) =
        updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels - networkId) }

    /**
     * What's on now and what's next on each channel, from the stored guide (a week ahead, so a
     * channel that's only on some nights still says when). Times are shifted by the guide offset.
     */
    suspend fun nowAndNext(keys: Collection<String>): Map<String, NowNext> {
        if (keys.isEmpty()) return emptyMap()
        val shift = prefs.currentSettings().epgOffsetMinutes * MINUTE
        val now = LiveTvClock.nowMs()
        // Two indexed rows a channel (on now, next), not a week of listings for every channel each minute.
        val found = runCatching { withContext(Dispatchers.Default) { EpgStore.nowNext(keys, now - shift) } }.getOrDefault(emptyMap())
        fun EpgProgram.shifted() = if (shift == 0L) this else copy(startMs = startMs + shift, stopMs = stopMs + shift)
        return keys.associateWith { k ->
            val nn = found[k]
            NowNext(nn?.now?.shifted(), nn?.next?.shifted())
        }
    }

    // ------------------------------------------------------------------ days

    fun dayStart(offset: Int): Long = SportsDates.dayStart(offset)

    private fun dayOf(ms: Long): Long = SportsDates.dayOf(ms)

    /** The ESPN (US Eastern) dates for yesterday, today and tomorrow. */
    private fun espnDays(now: Long): List<String> = listOf(now - DAY, now, now + DAY).map { SportsDates.dayKey(it) }

    private fun safe(id: String) = id.replace(Regex("[^a-zA-Z0-9]+"), "_")

    /** Racing series with a drivers' table on ESPN. */
    private val RACING_TABLES = setOf("racing/f1", "racing/nascar-premier", "racing/nascar-secondary", "racing/nascar-truck", "racing/irl")
    /** Club competitions with a table of their own (the league phase), shown with your team's league. */
    private val EUROPEAN_TABLES = setOf("soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf")
    private const val MINUTE = 60_000L
    /** How long a non-sports show must have been on before its channel stops showing a game. */
    private const val OVERRUN_GRACE_MS = 15 * MINUTE
    private const val HOUR = 60 * MINUTE
    /** The safety-net round: this long after the last one. */
    private const val SAFETY_ROUND = 4 * HOUR
    /** The other leagues' saved scores: this long after the first screen is drawn… */
    private const val OTHER_LEAGUES_AFTER_HOME = 180_000L
    /** …or this long after the app started, when it's never marked drawn. */
    private const val OTHER_LEAGUES_FALLBACK = 240_000L
    /** Full channel searches (they read the whole guide) at most this often, except a channel pick. */
    private const val MIN_FULL_MATCH_GAP = 10 * MINUTE
    /** Quick matches (names and networks only) for games' details moving, at most this often. */
    private const val QUICK_MATCH_GAP = 2 * MINUTE
    private const val DAY = 24 * HOUR
    /** A single game's score alerts are dropped this long after it started. */
    private const val ALERT_GAME_KEEP = 12 * HOUR
    /** The page's days run from this many days back to [DAYS_AHEAD] ahead. */
    const val DAYS_AHEAD = 7
    const val DAYS_BACK = 7
    /** How far back followed leagues keep results (for leagues that play every few weeks). */
    const val LEAGUE_BACK_DAYS = 45
    /** Event leagues (races, fight cards, tournaments) keep this many months of results. */
    const val SEASON_MONTHS = 12
    private const val SEASON_KEY = "s|"
    /** Between saved answers when a league was asked one day at a time. */
    private const val RAW_SEP = "\n\u0001\n"
    /** Starts a saved scores file holding ready-made games (nuvio-data's) instead of the feed's answers. */
    private const val GAMES_MARK = "\u0002games\n"
    /** A "maybe" channel match good enough to show its game's score when nothing else could be on it. */
    private const val LIKELY_SCORE = 52
}

/** A team you follow just scored, or its game finished ([final]) (shown for a few seconds wherever you are). */
data class SportsAlert(val event: SportsEvent, val team: TeamInfo, val league: League, val final: Boolean = false, val id: Long = LiveTvClock.nowMs())

/** Sports data the rest of the app shows: scores on channel rows, scoring alerts. */
object SportsLive {
    val byChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key -> the live game on it (with or without a score). */
    val cardByChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key to the game picked to watch on it from its game page. */
    val picked = MutableStateFlow<Pair<String, String>?>(null)
    /** Every alert, in turn (several games can score or finish in one update; none is lost). */
    private val _alerts = MutableSharedFlow<SportsAlert>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val alerts: SharedFlow<SportsAlert> = _alerts
    /** The game being watched in the player: no scoring alerts for it (you're already seeing it). */
    val watching = MutableStateFlow<String?>(null)
    val pins = MutableStateFlow(ScorePins())
    fun toggleScore(profile: Int, event: String) { pins.value = pins.value.toggle(profile, event) }
    fun alert(a: SportsAlert) { if (a.event.id != watching.value) _alerts.tryEmit(a) }
}

/** A completed one-game search can also be an empty result. Leave it and newer live rows alone. */
internal fun restoreUnsearchedMatches(
    saved: Map<String, List<ChannelMatch>>,
    current: Map<String, List<ChannelMatch>>,
    searched: Set<String>,
): Map<String, List<ChannelMatch>> = (saved - searched) + current
