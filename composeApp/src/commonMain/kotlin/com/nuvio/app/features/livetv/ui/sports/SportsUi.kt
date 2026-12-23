package com.nuvio.app.features.livetv.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SportsBaseball
import androidx.compose.material.icons.filled.SportsCricket
import androidx.compose.material.icons.filled.SportsFootball
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.rbtv_logo
import nuvio.composeapp.generated.resources.iptv_sports_live
import nuvio.composeapp.generated.resources.iptv_sports_postponed
import nuvio.composeapp.generated.resources.livetv_calendar_cancel_reminder
import nuvio.composeapp.generated.resources.livetv_sports_all_day
import nuvio.composeapp.generated.resources.livetv_sports_badge_ended
import nuvio.composeapp.generated.resources.livetv_sports_badge_final
import nuvio.composeapp.generated.resources.livetv_sports_badge_off
import nuvio.composeapp.generated.resources.livetv_sports_batting
import nuvio.composeapp.generated.resources.livetv_sports_coming_up
import nuvio.composeapp.generated.resources.livetv_sports_ended
import nuvio.composeapp.generated.resources.livetv_sports_final
import nuvio.composeapp.generated.resources.livetv_sports_first_half
import nuvio.composeapp.generated.resources.livetv_sports_half_time
import nuvio.composeapp.generated.resources.livetv_sports_has_possession
import nuvio.composeapp.generated.resources.livetv_sports_highlights
import nuvio.composeapp.generated.resources.livetv_sports_in_days
import nuvio.composeapp.generated.resources.livetv_sports_in_days_hours
import nuvio.composeapp.generated.resources.livetv_sports_in_hours_mins
import nuvio.composeapp.generated.resources.livetv_sports_in_min
import nuvio.composeapp.generated.resources.livetv_sports_live
import nuvio.composeapp.generated.resources.livetv_sports_not_on_channels
import nuvio.composeapp.generated.resources.livetv_sports_not_on_channels_narrow
import nuvio.composeapp.generated.resources.livetv_sports_on_now
import nuvio.composeapp.generated.resources.livetv_sports_race
import nuvio.composeapp.generated.resources.livetv_sports_race_live
import nuvio.composeapp.generated.resources.livetv_sports_race_next
import nuvio.composeapp.generated.resources.livetv_sports_recording_set
import nuvio.composeapp.generated.resources.livetv_sports_remind
import nuvio.composeapp.generated.resources.livetv_sports_reminded
import nuvio.composeapp.generated.resources.livetv_sports_round
import nuvio.composeapp.generated.resources.livetv_sports_second_half
import nuvio.composeapp.generated.resources.livetv_sports_session_live
import nuvio.composeapp.generated.resources.livetv_sports_started_at
import nuvio.composeapp.generated.resources.livetv_sports_starting
import nuvio.composeapp.generated.resources.livetv_sports_starts
import nuvio.composeapp.generated.resources.livetv_sports_starts_today
import nuvio.composeapp.generated.resources.livetv_sports_time_to_be_confirmed
import nuvio.composeapp.generated.resources.livetv_sports_today
import nuvio.composeapp.generated.resources.livetv_sports_tomorrow
import nuvio.composeapp.generated.resources.livetv_sports_until_date
import nuvio.composeapp.generated.resources.livetv_sports_week
import nuvio.composeapp.generated.resources.livetv_sports_yesterday
import nuvio.composeapp.generated.resources.livetv_sports_you_follow_team
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.livetv.data.LiveTvPreferences
import com.nuvio.app.features.livetv.sports.EventSource
import com.nuvio.app.features.livetv.sports.GameState
import com.nuvio.app.features.livetv.sports.League
import com.nuvio.app.features.livetv.sports.SportsArtwork
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import com.nuvio.app.features.livetv.sports.LeagueKind
import com.nuvio.app.features.livetv.sports.Side
import com.nuvio.app.features.livetv.sports.Sport
import com.nuvio.app.features.livetv.sports.SportsCatalog
import com.nuvio.app.features.livetv.sports.SportsDates
import com.nuvio.app.features.livetv.sports.SportsEvent
import com.nuvio.app.features.livetv.sports.SportsFeeds
import com.nuvio.app.features.livetv.sports.SportsFollows
import com.nuvio.app.features.livetv.sports.SportsRecordings
import com.nuvio.app.features.livetv.sports.TeamInfo
import com.nuvio.app.features.livetv.sports.clockText
import com.nuvio.app.features.livetv.sports.wrestlingHeadline
import com.nuvio.app.features.livetv.ui.formatClock

// ------------------------------------------------------------------ colours

/** A team's color that reads on a dark screen: the alternate color when the main one is near white. */
internal fun teamColor(t: TeamInfo?): Color {
    // The same colours for the same team wherever it's shown (see TeamColors).
    val known = t?.let { com.nuvio.app.features.livetv.sports.TeamColors.paint(it) }
    val main = known?.color?.let { Color(it) }
    val alt = known?.altColor?.let { Color(it) }
    val pick = when {
        main == null -> alt
        main.luminance() > 0.62f && alt != null && alt.luminance() < 0.62f -> alt
        else -> main
    }
    return pick ?: Color(0xFF3A4150)
}

/** A team colour made dark enough for white text on top of it (the TV app's rule). */
internal fun bandColor(c: Color): Color =
    lerp(c, Color(0xFF0B0E14), if (c.luminance() > 0.5f) 0.5f else if (c.luminance() > 0.25f) 0.25f else 0.08f)

/**
 * The colour a team's band is made from: [teamColor], except a team whose main colour is nearly
 * black (Bruins, Golden Knights) takes its second colour when that one is clearly lighter, so the
 * band shows against the dark card.
 */
internal fun bandBase(t: TeamInfo?): Color {
    val main = teamColor(t)
    val alt = t?.altColor?.let { Color(it) }
    return if (main.luminance() < 0.04f && alt != null && alt.luminance() > main.luminance() + 0.05f) alt else main
}

/** The TV app's team-colour fade: the team's colour, darkened, strong on the left and gone by the right. */
internal fun teamBandBrush(team: TeamInfo?, strength: Float = 1f): Brush {
    val c = bandColor(bandBase(team))
    return Brush.horizontalGradient(
        0f to c.copy(alpha = 0.92f * strength),
        0.7f to c.copy(alpha = 0.28f * strength),
        1f to c.copy(alpha = 0.05f * strength),
    )
}

internal fun leagueColor(l: League?): Color = Color(l?.color ?: 0xFF2A2F3A)

internal val SportsLiveRed = Color(0xFFE53935)

// ------------------------------------------------------------------ words for times and states

@Composable
internal fun startLabel(ev: SportsEvent, use24h: Boolean): String = when {
    ev.hasTime -> clockText(ev.startMs, use24h)
    ev.endMs != null && ev.endMs - ev.startMs > 20 * 3_600_000L -> stringResource(Res.string.livetv_sports_starts)
    else -> stringResource(Res.string.livetv_sports_all_day)
}

/** What the corner of a card says: the game clock, "Started 1:00", "Final", or the start time. */
@Composable
internal fun cornerStatus(ev: SportsEvent, use24h: Boolean, hideScores: Boolean): String = when (ev.state) {
    GameState.LIVE -> ev.displayStatus()?.takeIf { !hideScores && ev.source != EventSource.GUIDE && ev.hasScore }
        ?: stringResource(Res.string.livetv_sports_started_at, clockText(ev.startMs, use24h))
    GameState.POST -> if (ev.source == EventSource.GUIDE) stringResource(Res.string.livetv_sports_ended) else (ev.displayStatus() ?: stringResource(Res.string.livetv_sports_final))
    GameState.OFF -> ev.displayStatus() ?: stringResource(Res.string.iptv_sports_postponed)
    GameState.PRE -> startLabel(ev, use24h)
}

/** Time bar: how far through, from the game clock when known, otherwise from the start time and usual length. */
internal fun progressOf(ev: SportsEvent, now: Long): Float {
    if (ev.state == GameState.POST) return 1f
    if (ev.state != GameState.LIVE) return 0f
    ev.progress?.let { return it }
    val league = SportsCatalog.league(ev.leagueId)
    val end = ev.endMs ?: (ev.startMs + (league?.minutes ?: 120) * 60_000L)
    return ((now - ev.startMs).toFloat() / (end - ev.startMs).coerceAtLeast(1L)).coerceIn(0.02f, 0.98f)
}

/** A followed team plays, a league you follow, a name you follow, or a reminder you set. */
internal fun isMine(ev: SportsEvent, f: SportsFollows): Boolean =
    ev.leagueId in f.leagues || ev.word != null ||
        (ev.leagueId in f.pins && SportsCatalog.league(ev.leagueId)?.kind == LeagueKind.EVENT) ||
        ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) } ||
        f.reminders.any { it.eventId == ev.id }

/** "Today", "Tomorrow", "Yesterday", or "Sun 2 Nov". */
@Composable
internal fun dayWord(ms: Long, now: Long): String {
    val today = SportsDates.dayOf(now)
    val day = SportsDates.dayOf(ms)
    val diff = ((day - today) / 86_400_000L).toInt()
    return when (diff) {
        0 -> stringResource(Res.string.livetv_sports_today)
        1 -> stringResource(Res.string.livetv_sports_tomorrow)
        -1 -> stringResource(Res.string.livetv_sports_yesterday)
        else -> SportsDates.dayLabel(ms)
    }
}

/** "in 1 day 16 h", "in 5 h 20", "in 12 min". */
@Composable
internal fun countdownLabel(startMs: Long, now: Long): String {
    val m = ((startMs - now) / 60_000L).toInt()
    return when {
        m <= 0 -> stringResource(Res.string.livetv_sports_starting)
        m < 60 -> pluralStringResource(Res.plurals.livetv_sports_in_min, m, m)
        m < 24 * 60 -> stringResource(Res.string.livetv_sports_in_hours_mins, m / 60, m % 60)
        else -> {
            val d = m / (24 * 60); val h = (m % (24 * 60)) / 60
            if (h > 0) pluralStringResource(Res.plurals.livetv_sports_in_days_hours, d, d, h)
            else pluralStringResource(Res.plurals.livetv_sports_in_days, d, d)
        }
    }
}

/** When a game is, in a row card: "Today 7:30 PM", "Final", "2nd · 4:12". */
@Composable
internal fun whenLabel(ev: SportsEvent, now: Long, use24h: Boolean, hideScores: Boolean): String = when (ev.state) {
    GameState.LIVE -> cornerStatus(ev, use24h, hideScores)
    GameState.POST -> (if (ev.source == EventSource.GUIDE) stringResource(Res.string.livetv_sports_ended) else (ev.displayStatus() ?: stringResource(Res.string.livetv_sports_final))) + " · " + dayWord(ev.startMs, now)
    GameState.OFF -> ev.displayStatus() ?: stringResource(Res.string.iptv_sports_postponed)
    GameState.PRE -> dayWord(ev.startMs, now) + (if (ev.hasTime) " " + clockText(ev.startMs, use24h) else "")
}

/**
 * The status word of a game in the phone's language: the stored code says which word it is
 * ("final", "live", "postponed", "halftime", "half1", "half2", "ended"). Without a code the
 * stored English text shows, as it always did (old cached games, clocks like "72'").
 */
@Composable
internal fun SportsEvent.displayStatus(): String? = statusText { res, args -> stringResource(res, *args) }

/** [displayStatus] for code that is not inside a composable (a notification, a toast). */
internal suspend fun SportsEvent.displayStatusText(): String? = statusText { res, args -> getString(res, *args) }

private inline fun SportsEvent.statusText(resolve: (StringResource, Array<out Any>) -> String): String? = when (statusCode) {
    "final", "ft" -> resolve(Res.string.livetv_sports_final, emptyArray())
    "live" -> resolve(Res.string.livetv_sports_live, emptyArray())
    "postponed" -> resolve(Res.string.iptv_sports_postponed, emptyArray())
    "halftime" -> resolve(Res.string.livetv_sports_half_time, emptyArray())
    "half1" -> resolve(Res.string.livetv_sports_first_half, emptyArray())
    "half2" -> resolve(Res.string.livetv_sports_second_half, emptyArray())
    "ended" -> resolve(Res.string.livetv_sports_ended, emptyArray())
    else -> status
}

/**
 * The note of a game in the phone's language: the stored code says which note it is, with the
 * date or session filled in again where shown ("Until …" from [SportsEvent.endMs], "Next: …
 * Race …" from the race session's start). Without a code the stored English text shows.
 */
@Composable
internal fun SportsEvent.displayNote(): String? = noteText { res, args -> stringResource(res, *args) }

/** [displayNote] for code that is not inside a composable. */
internal suspend fun SportsEvent.displayNoteText(): String? = noteText { res, args -> getString(res, *args) }

private inline fun SportsEvent.noteText(resolve: (StringResource, Array<out Any>) -> String): String? = when (noteCode) {
    "tbc" -> resolve(Res.string.livetv_sports_time_to_be_confirmed, emptyArray())
    "starts_today" -> resolve(Res.string.livetv_sports_starts_today, emptyArray())
    "until" -> endMs?.let { resolve(Res.string.livetv_sports_until_date, arrayOf(SportsDates.dayLabel(it))) } ?: note
    "race" -> resolve(Res.string.livetv_sports_race, emptyArray())
    "race_live" -> resolve(Res.string.livetv_sports_race_live, emptyArray())
    "race_session_live" -> noteArg?.let { resolve(Res.string.livetv_sports_session_live, arrayOf(it)) } ?: note
    "race_next" -> {
        val day = sessions.lastOrNull { it.race }?.let { SportsDates.weekdayName(it.startMs) }
        if (noteArg != null && day != null) resolve(Res.string.livetv_sports_race_next, arrayOf(noteArg, day)) else note
    }
    else -> note
}

/**
 * The subtitle with "Round N" / "Week N" in the phone's language: the stored subtitle keeps
 * its English words, and only the round or week part is swapped for the resolved one. When
 * the pattern isn't in the stored text, the subtitle shows unchanged.
 */
@Composable
internal fun SportsEvent.displaySubtitle(): String? {
    var out = subtitle ?: return null
    round?.let { r -> out = Regex("^Round \\d+").replaceFirst(out, stringResource(Res.string.livetv_sports_round, r)) }
    week?.let { w -> out = Regex("Week \\d+").replaceFirst(out, stringResource(Res.string.livetv_sports_week, w)) }
    return out
}

/** The one-line headline of an event: a wrestling show without its promotion, otherwise the title. */
internal fun eventHeadline(ev: SportsEvent, league: League?): String =
    if (league?.sport == Sport.WRESTLING) wrestlingHeadline(ev.title) else ev.title

@Composable
internal fun use24h(): Boolean {
    val settings by LiveTvPreferences.settings.collectAsStateWithLifecycle()
    return settings.use24HourClock
}

// ------------------------------------------------------------------ small pieces

@Composable
internal fun TeamLogo(team: TeamInfo?, size: Dp) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        val original = team?.logo?.takeIf { it.isNotBlank() }
        val logo by key(team?.id, team?.leagueId, original) {
            produceState(original) {
                if (team != null) value = SportsArtwork.crest?.invoke(team) ?: original
            }
        }
        if (logo != null) {
            AsyncImage(model = logo, contentDescription = null, modifier = Modifier.fillMaxSize().padding(size / 8), contentScale = ContentScale.Fit)
        } else {
            Text(
                text = team?.abbr?.take(3)?.ifBlank { null } ?: team?.name?.take(2)?.uppercase() ?: "?",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textInverse,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** A league's logo (from ESPN or the nuvio-data files), or its short name on its colour. */
@Composable
internal fun LeagueMark(league: League?, size: Dp) {
    if (league != null && league.id.startsWith("rbtv/")) {
        androidx.compose.foundation.Image(
            painter = org.jetbrains.compose.resources.painterResource(Res.drawable.rbtv_logo),
            contentDescription = league.name,
            modifier = Modifier.size(size).clip(RoundedCornerShape(NuvioTokens.Radius.sm)),
            contentScale = ContentScale.Fit,
        )
        return
    }
    val original = league?.let { SportsFeeds.leagueLogos[it.id] }
    val logo by key(league?.id, original) {
        produceState(original) {
            if (league != null) value = SportsArtwork.league?.invoke(league, original) ?: original
        }
    }
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(NuvioTokens.Radius.sm)).background(leagueColor(league)),
        contentAlignment = Alignment.Center,
    ) {
        if (logo != null) {
            AsyncImage(model = logo, contentDescription = null, modifier = Modifier.fillMaxSize().padding(size / 8), contentScale = ContentScale.Fit)
        } else {
            Text(
                text = league?.short?.take(5) ?: "?",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun SportsBadge(text: String, background: Color, color: Color = Color.White, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Black,
        maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(NuvioTokens.Radius.xs)).background(background).padding(horizontal = NuvioTokens.Space.s6, vertical = NuvioTokens.Space.s2),
    )
}

/** "LIVE", "FINAL", "7:30 PM" in the corner of a card. */
@Composable
internal fun StateBadge(ev: SportsEvent, use24h: Boolean) {
    val tokens = MaterialTheme.nuvio
    when (ev.state) {
        GameState.LIVE -> SportsBadge(stringResource(Res.string.iptv_sports_live), SportsLiveRed)
        GameState.POST -> SportsBadge(if (ev.source == EventSource.GUIDE) stringResource(Res.string.livetv_sports_badge_ended) else stringResource(Res.string.livetv_sports_badge_final), tokens.colors.surfaceElevated, tokens.colors.textSecondary)
        GameState.OFF -> SportsBadge(stringResource(Res.string.livetv_sports_badge_off), tokens.colors.surfaceElevated, tokens.colors.textMuted)
        GameState.PRE -> SportsBadge(startLabel(ev, use24h), tokens.colors.surfaceElevated, tokens.colors.textPrimary)
    }
}

/**
 * A card's soft wash in the two teams' colours: the first team's on the left fading into the
 * second's, gone by the right edge (drawn over the card's own colour, so text stays readable).
 */
@Composable
internal fun gameWash(sides: List<Side>, strength: Float = 1f): Brush? {
    if (sides.size != 2) return null
    val a = bandColor(bandBase(sides[0].team))
    val b = bandColor(bandBase(sides[1].team))
    val settings by com.nuvio.app.features.livetv.sports.SportsRepository.settings.collectAsStateWithLifecycle()
    when (settings.cardDesign) {
        "studio" -> return null
        "split" -> return Brush.horizontalGradient(
            0f to a.copy(alpha = 0.52f * strength), 0.499f to a.copy(alpha = 0.34f * strength),
            0.501f to b.copy(alpha = 0.34f * strength), 1f to b.copy(alpha = 0.52f * strength),
        )
        "ghost" -> return Brush.horizontalGradient(
            0f to a.copy(alpha = 0.22f * strength), 0.5f to Color.Transparent,
            1f to b.copy(alpha = 0.22f * strength),
        )
    }
    return Brush.horizontalGradient(
        0f to a.copy(alpha = 0.50f * strength),
        0.55f to b.copy(alpha = 0.30f * strength),
        1f to Color.Transparent,
    )
}

/** "3" with a little TV: how many of your channels show the game (the blue number on league rows too). */
@Composable
internal fun ChannelsBadge(count: Int, modifier: Modifier = Modifier) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier.clip(CircleShape).background(tokens.colors.accent.copy(alpha = 0.18f)).padding(horizontal = NuvioTokens.Space.s8, vertical = NuvioTokens.Space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
    ) {
        Icon(Icons.Filled.Tv, contentDescription = null, tint = tokens.colors.accent, modifier = Modifier.size(12.dp))
        Text(count.toString(), style = MaterialTheme.typography.labelSmall, color = tokens.colors.accent, fontWeight = FontWeight.Bold)
    }
}

/** The reminder bell on a card (games that haven't started): filled when a reminder is set. */
@Composable
internal fun ReminderBell(ev: SportsEvent, reminded: Boolean, size: Dp = 40.dp) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(NuvioTokens.Radius.md))
            .background(if (reminded) tokens.colors.accent.copy(alpha = 0.22f) else tokens.colors.background.copy(alpha = 0.6f))
            .clickable(onClickLabel = if (reminded) stringResource(Res.string.livetv_calendar_cancel_reminder) else stringResource(Res.string.livetv_sports_remind)) { com.nuvio.app.features.livetv.sports.SportsRepository.toggleReminder(ev) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (reminded) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
            contentDescription = if (reminded) stringResource(Res.string.livetv_sports_reminded) else stringResource(Res.string.livetv_sports_remind),
            tint = if (reminded) tokens.colors.accent else tokens.colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** "▶ Highlights" on a finished game's card: plays its best video (see [playGameHighlights]). */
@Composable
internal fun HighlightsButton(onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.heightIn(min = 32.dp).clip(CircleShape).background(tokens.colors.surfaceElevated).clickable(onClick = onClick)
            .padding(horizontal = NuvioTokens.Space.s10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s4),
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = tokens.colors.textPrimary, modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.livetv_sports_highlights), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold)
    }
}

/** The two scores stacked in a small dark box at a card's right; the loser's dimmed once it's over. */
@Composable
private fun ScoreBox(sides: List<Side>, loser: Side?, sport: Sport, showOffense: Boolean) {
    val tokens = MaterialTheme.nuvio
    val showMarker = showOffense && sides.any { it.onOffense }
    val iconSize = 14.dp
    val rowSpacing = Arrangement.spacedBy(NuvioTokens.Space.s4)
    Box {
        Column(
            modifier = Modifier.padding(start = if (showMarker) iconSize + NuvioTokens.Space.s4 else 0.dp)
                .testTag("sports_score_box").widthIn(min = 44.dp).clip(RoundedCornerShape(NuvioTokens.Radius.md))
                .background(tokens.colors.background.copy(alpha = 0.7f))
                .padding(horizontal = NuvioTokens.Space.s8, vertical = NuvioTokens.Space.s6),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = rowSpacing,
        ) {
            sides.forEach { s ->
                Text(
                    s.score ?: "–",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (s === loser) tokens.colors.textMuted else tokens.colors.textPrimary,
                    fontWeight = if (s === loser) FontWeight.Medium else FontWeight.Black,
                )
            }
        }
        if (showMarker) {
            // Match the score rows' height, padding and gap so ownership lines up after a turnover.
            Column(Modifier.matchParentSize().padding(vertical = NuvioTokens.Space.s6), verticalArrangement = rowSpacing) {
                sides.forEach { s ->
                    Box(Modifier.width(iconSize).weight(1f), contentAlignment = Alignment.Center) {
                        OffenseMarker(s, sport, showOffense, size = iconSize)
                    }
                }
            }
        }
    }
}

@Composable
internal fun OffenseMarker(side: Side, sport: Sport, showOffense: Boolean, size: Dp = 14.dp) {
    if (!showOffense || !side.onOffense) return
    val marker = when (sport) {
        Sport.AMERICAN_FOOTBALL -> Icons.Filled.SportsFootball
        Sport.BASEBALL -> Icons.Filled.SportsBaseball
        Sport.CRICKET -> Icons.Filled.SportsCricket
        else -> return
    }
    Icon(
        marker, contentDescription = if (sport == Sport.AMERICAN_FOOTBALL) stringResource(Res.string.livetv_sports_has_possession, side.team.name) else stringResource(Res.string.livetv_sports_batting, side.team.name),
        modifier = Modifier.size(size).background(Color.Black, CircleShape).padding(1.dp), tint = Color.White,
    )
}

@Composable
private fun TeamLine(side: Side, sport: Sport, showOffense: Boolean, followed: Boolean, dim: Boolean, record: Boolean, logo: Dp = 24.dp, score: String? = null) {
    val tokens = MaterialTheme.nuvio
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
        modifier = Modifier.fillMaxWidth().heightIn(min = logo + 4.dp),
    ) {
        TeamLogo(side.team, logo)
        Text(
            text = side.rankedName,
            style = MaterialTheme.typography.bodyMedium,
            color = if (dim) tokens.colors.textMuted else tokens.colors.textPrimary,
            fontWeight = if (dim) FontWeight.Medium else if (side.winner) FontWeight.Black else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = score != null || (showOffense && side.onOffense)),
        )
        if (followed) Icon(Icons.Filled.Star, contentDescription = stringResource(Res.string.livetv_sports_you_follow_team), tint = Color(0xFFF5C400), modifier = Modifier.size(NuvioTokens.Icon.xs))
        if (record) side.record?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1)
        }
        OffenseMarker(side, sport, showOffense)
        if (score != null) {
            Text(score, style = MaterialTheme.typography.bodyLarge, color = if (dim) tokens.colors.textMuted else tokens.colors.textPrimary, fontWeight = if (dim) FontWeight.Medium else FontWeight.Black)
        }
    }
}

/** The line at the top of a card: LIVE and the clock, the start time and how long until, or the result. */
@Composable
private fun StatusLine(ev: SportsEvent, now: Long, use24h: Boolean, hideScores: Boolean, showScore: Boolean, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val tokens = MaterialTheme.nuvio
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
        when (ev.state) {
            GameState.LIVE -> {
                SportsBadge(stringResource(Res.string.iptv_sports_live), SportsLiveRed)
                Text(if (showScore) cornerStatus(ev, use24h, hideScores) else stringResource(Res.string.livetv_sports_on_now), style = MaterialTheme.typography.labelMedium, color = SportsLiveRed, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            GameState.PRE -> {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = tokens.colors.accent, modifier = Modifier.size(13.dp))
                Text(startLabel(ev, use24h), style = MaterialTheme.typography.labelMedium, color = tokens.colors.accent, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    "· " + (if (ev.hasTime) countdownLabel(ev.startMs, now) else ev.displayNote() ?: stringResource(Res.string.livetv_sports_coming_up)),
                    style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
            }
            GameState.POST -> Text(cornerStatus(ev, use24h, hideScores), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted, fontWeight = FontWeight.SemiBold, maxLines = 1)
            GameState.OFF -> Text(cornerStatus(ev, use24h, hideScores), style = MaterialTheme.typography.labelMedium, color = tokens.colors.textMuted, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/**
 * A game (two teams) or an event (a race, a fight card) as a card in the teams' colours: the state
 * and time at the top, the teams with the score box on the right, how many of your channels show
 * it, and a reminder bell before it starts (or Highlights once it's over). Tap opens the game.
 * [showLeague]: off inside a league's own group.
 */
@Composable
internal fun GameCard(
    ev: SportsEvent,
    follows: SportsFollows,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    /** How many of your channels show it (null: not looked yet). */
    channels: Int?,
    modifier: Modifier = Modifier,
    showLeague: Boolean = true,
    onHighlights: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val showScore = ev.hasScore && !hideScores
    val recording = ev.state != GameState.POST && ev.hasTime && SportsRecordings.forEvent(ev) != null
    val reminded = follows.reminders.any { it.eventId == ev.id }
    val wash = gameWash(sides)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(tokens.shapes.card)
            .background(tokens.colors.surface)
            .let { if (wash != null) it.background(wash) else it }
            .clickable(onClick = onClick)
            .padding(start = NuvioTokens.Space.s12, end = NuvioTokens.Space.s10, top = NuvioTokens.Space.s10, bottom = NuvioTokens.Space.s10),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
    ) {
        StatusLine(ev, now, use24h, hideScores, showScore) {
            if (recording) Icon(Icons.Filled.FiberManualRecord, contentDescription = stringResource(Res.string.livetv_sports_recording_set), tint = SportsLiveRed, modifier = Modifier.size(NuvioTokens.Icon.xs))
            if (showLeague) {
                LeagueMark(league, 16.dp)
                Text(league?.short ?: "", style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
                if (sides.size == 2) {
                    val loser = if (ev.state == GameState.POST && sides.any { it.winner }) sides.firstOrNull { !it.winner } else null
                    sides.forEach { s ->
                        TeamLine(s, sport, !showScore && !hideScores && ev.state == GameState.LIVE, follows.followsTeam(ev.leagueId, s.team.id),
                            dim = showScore && loser === s, record = if (sport == Sport.AMERICAN_FOOTBALL) !hideScores else ev.state == GameState.PRE && !showScore)
                    }
                } else {
                    Text(eventHeadline(ev, league), style = MaterialTheme.typography.bodyLarge, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ev.displaySubtitle()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (ev.standings.isNotEmpty() && !hideScores) {
                        Text(
                            text = ev.standings.take(3).joinToString("   ") { listOf(it.pos, it.name).filter { p -> p.isNotBlank() }.joinToString(" ") },
                            style = MaterialTheme.typography.labelSmall, color = tokens.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
                when {
                    ev.state == GameState.POST || channels == null -> Unit
                    channels == 0 -> Text(stringResource(Res.string.livetv_sports_not_on_channels_narrow), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, textAlign = TextAlign.End)
                    else -> ChannelsBadge(channels)
                }
                if (ev.state == GameState.PRE && ev.hasTime) ReminderBell(ev, reminded)
                if (ev.state == GameState.POST && onHighlights != null) HighlightsButton(onHighlights)
            }
            if (sides.size == 2 && showScore) {
                val loser = if (ev.state == GameState.POST && sides.any { it.winner }) sides.firstOrNull { !it.winner } else null
                ScoreBox(sides, loser, sport, ev.state == GameState.LIVE)
            }
        }
        ev.situation?.takeIf { !hideScores && ev.state == GameState.LIVE }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = tokens.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (ev.state == GameState.LIVE) NuvioProgressBar(progress = progressOf(ev, now), height = NuvioTokens.Space.s3)
    }
}

/**
 * A card for a horizontal row (My Sports), in the same style as [GameCard]: league and when at the
 * top, the two teams with their scores, then your channels, the bell or Highlights.
 */
@Composable
internal fun RowCard(
    ev: SportsEvent,
    follows: SportsFollows,
    now: Long,
    use24h: Boolean,
    hideScores: Boolean,
    modifier: Modifier = Modifier,
    /** How many of your channels show it (null: not looked yet). */
    channels: Int? = null,
    onHighlights: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val showScore = ev.hasScore && !hideScores
    val reminded = follows.reminders.any { it.eventId == ev.id }
    val wash = gameWash(sides, strength = 1.2f)
    Column(
        modifier = modifier
            .width(236.dp)
            .heightIn(min = 148.dp)
            .clip(tokens.shapes.card)
            .background(tokens.colors.surface)
            .let { if (wash != null) it.background(wash) else it }
            .clickable(onClick = onClick)
            .padding(NuvioTokens.Space.s10),
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6)) {
            LeagueMark(league, 16.dp)
            Text(league?.short ?: "", style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (ev.state == GameState.LIVE) SportsBadge(stringResource(Res.string.iptv_sports_live), SportsLiveRed)
            Text(
                text = if (ev.state == GameState.LIVE) (if (showScore) cornerStatus(ev, use24h, hideScores) else stringResource(Res.string.livetv_sports_on_now)) else whenLabel(ev, now, use24h, hideScores),
                style = MaterialTheme.typography.labelSmall,
                color = when (ev.state) { GameState.LIVE -> SportsLiveRed; GameState.PRE -> tokens.colors.accent; else -> tokens.colors.textMuted },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        if (sides.size == 2) {
            val loser = if (ev.state == GameState.POST && sides.any { it.winner }) sides.firstOrNull { !it.winner } else null
            sides.forEach { s ->
                TeamLine(s, sport, !hideScores && ev.state == GameState.LIVE, follows.followsTeam(ev.leagueId, s.team.id),
                    dim = showScore && loser === s, record = sport == Sport.AMERICAN_FOOTBALL && !hideScores,
                    logo = 22.dp, score = if (showScore) s.score ?: "–" else null)
            }
        } else {
            Text(eventHeadline(ev, league), style = MaterialTheme.typography.bodySmall, color = tokens.colors.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(ev.displaySubtitle() ?: ev.displayNote() ?: "", style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f, fill = false))
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8, Alignment.End)) {
            when {
                ev.state == GameState.POST || channels == null -> Unit
                channels == 0 -> Text(stringResource(Res.string.livetv_sports_not_on_channels), style = MaterialTheme.typography.labelSmall, color = tokens.colors.textMuted, modifier = Modifier.weight(1f))
                else -> ChannelsBadge(channels)
            }
            if (ev.state == GameState.PRE && ev.hasTime) ReminderBell(ev, reminded, size = 36.dp)
            if (ev.state == GameState.POST && onHighlights != null) HighlightsButton(onHighlights)
        }
    }
}

/** "7:30 PM" following the Live TV 24-hour setting (composable; see [clockText] off the main thread). */
@Composable
internal fun sportsClock(ms: Long): String = formatClock(ms)
