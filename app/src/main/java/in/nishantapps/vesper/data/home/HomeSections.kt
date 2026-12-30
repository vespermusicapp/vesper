package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.insights.SessionMood
import `in`.nishantapps.vesper.ui.localization.appText

internal fun homeSections(m:RoomModel):List<YouTubeSection> {
    return buildList<YouTubeSection> {
        add(YouTubeSection("Speed Dial",m.speedDialRecords,YouTubeEndpoint("vesper-speed-dial"),layout=HomeLayout.GRID))
        add(YouTubeSection("Recently played",m.recentlyPlayedSongs,YouTubeEndpoint("vesper-recent-history"),
            layout=HomeLayout.LIST))
        add(YouTubeSection("Made for you",m.dailyMixRecords,YouTubeEndpoint("vesper-daily-mixes"),
            subtitle=m.dailyMixDate?.let{appText(R.string.ui_updated)+it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))} ?: appText(R.string.ui_daily_rotation),layout=HomeLayout.CAROUSEL))
        add(YouTubeSection("Mood sessions",emptyList(),subtitle=appText(R.string.ui_choose_your_listening_mood),layout=HomeLayout.GRID,
            destinations=SessionMood.entries.map{YouTubeMoodGenre(it.label,it.endpoint,null)}))
        if (m.includesYouTube) {
            addAll(m.remoteHomeSections)
            val grouped = m.remoteHomeSections.flatMap { it.records }.map { it.id }.toSet()
            val remaining = m.remoteHome.filter { it.id !in grouped }
            if (remaining.isNotEmpty()) add(YouTubeSection("More music", remaining, layout = HomeLayout.CAROUSEL))
            m.remoteExplore?.let { page ->
                if (page.newReleaseAlbums.isNotEmpty() && none { it.title.equals("New releases", true) })
                    add(YouTubeSection("New releases", page.newReleaseAlbums,
                        YouTubeEndpoint("FEmusic_new_releases_albums"), appText(R.string.ui_fresh_albums_from_youtube_music), HomeLayout.CAROUSEL))
                if (page.moodsAndGenres.isNotEmpty() && none { it.title.equals("Moods and genres", true) })
                    add(YouTubeSection("Moods and genres", emptyList(), subtitle = appText(R.string.ui_browse_by_sound),
                        layout = HomeLayout.GRID, destinations = page.moodsAndGenres))
            }
        }
        val saved = m.records.filter { it.id in m.liked }
        if (saved.isNotEmpty()) add(YouTubeSection("Your collection", saved, layout = HomeLayout.GRID))
        if (m.localRecords.isNotEmpty()) add(YouTubeSection("On your device", m.localRecords, layout = HomeLayout.LIST))
    }.let { mergeHomeSections(emptyList(), it) }
}
