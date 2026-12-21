package `in`.nishantapps.vesper.integration.mcp

import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.core.model.Track
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.playlists.NativePlaylist
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.McpToolError
import vesper.mcp.json
import java.util.Base64

internal class McpLibraryTools(private val room: RoomModel) {
    private val trackResults = linkedMapOf<String, SongMenuTarget>()

    suspend fun execute(tool: String, args: JSONObject): String {
        fun playlist() = room.nativePlaylists.firstOrNull { it.id == args.getString("playlist_id") }
            ?: throw McpToolError("Playlist not found.", "playlist_not_found")
        fun track() = findTrack(args.getString("track_id"))
        fun requireSuccess(success: Boolean, message: String, diagnostic: String = "tool_rejected") {
            if (!success) throw McpToolError(message, diagnostic)
        }
        return when (tool) {
            "search_tracks" -> {
                val query = args.getString("query").trim()
                requireSuccess(query.isNotEmpty(), "Enter a title or artist.")
                val records = room.searchQueueSongs(query, args.optBoolean("online")).take(20)
                val tracks = records.mapNotNull { record ->
                    val track = record.tracks.singleOrNull() ?: return@mapNotNull null
                    trackResults.remove(track.id)
                    trackResults[track.id] = SongMenuTarget(record, track)
                    trackInfo(track, record.artist)
                }
                while (trackResults.size > 100) trackResults.remove(trackResults.keys.first())
                json("tracks" to JSONArray(tracks)).toString()
            }
            "play_track" -> {
                val found = track()
                room.play(found.song)
                json("requested" to found.track.id, "title" to found.track.title).toString()
            }
            "enqueue_track" -> {
                val found = track()
                val before = room.currentRecord
                requireSuccess(before != null && before.tracks.isNotEmpty(), "Start playback before adding to the queue.")
                room.enqueueSong(found, args.optBoolean("play_next"))
                requireSuccess(room.currentRecord?.tracks?.any { it.id == found.track.id } == true,
                    "Track could not be queued.")
                val updated = room.currentRecord?.tracks.orEmpty()
                val index = updated.indexOfFirst { it.id == found.track.id }
                json("track_id" to found.track.id,
                    "queue_index" to index,
                    "plays_next" to (index == room.trackIndex + 1)).toString()
            }
            "move_queue_track" -> {
                val id = args.getString("track_id")
                requireSuccess(room.moveMcpUpcomingTrack(id, args.getInt("position")), "Could not move that upcoming track.")
                json("moved" to id).toString()
            }
            "remove_queue_track" -> {
                val id = args.getString("track_id")
                requireSuccess(room.removeMcpUpcomingTrack(id), "Could not remove that upcoming track.")
                json("removed" to id).toString()
            }
            "list_playlists" -> page(args, room.nativePlaylists, "playlists", ::playlistInfo)
            "get_playlist" -> {
                val selected = playlist()
                json("playlist" to playlistInfo(selected), "tracks" to
                    JSONObject(page(args, selected.tracks, "items") { trackInfo(it) })).toString()
            }
            "create_playlist" -> {
                val id = room.createPlaylist(args.getString("title"), args.optString("description"))
                    ?: throw McpToolError("Could not create that playlist.")
                playlistInfo(room.nativePlaylists.first { it.id == id }).toString()
            }
            "update_playlist" -> {
                val selected = playlist()
                requireSuccess(args.has("title") || args.has("description"), "Supply a title or description.")
                requireSuccess(room.renamePlaylist(selected.id, args.optString("title", selected.title),
                    args.optString("description", selected.description)), "Could not update that playlist.")
                playlistInfo(playlist()).toString()
            }
            "add_playlist_track" -> {
                val selected = playlist()
                val found = track()
                requireSuccess(room.addPlaylistSong(selected.id, found),
                    "Track is unavailable, already added, or the playlist is full.", "playlist_add_rejected")
                json("playlist_id" to selected.id, "added" to found.track.id).toString()
            }
            "remove_playlist_track" -> {
                val selected = playlist()
                val id = args.getString("track_id")
                requireSuccess(selected.tracks.any { it.id == id }, "Track not found in that playlist.")
                room.removePlaylistSong(selected.id, id)
                requireSuccess(playlist().tracks.none { it.id == id }, "Could not remove that track.")
                json("playlist_id" to selected.id, "removed" to id).toString()
            }
            "move_playlist_track" -> {
                val selected = playlist()
                val from = selected.tracks.indexOfFirst { it.id == args.getString("track_id") }
                val to = args.getInt("position")
                requireSuccess(from in selected.tracks.indices && to in selected.tracks.indices
                    && (from == to || room.movePlaylistSong(selected.id, from, to)), "Could not move that track.")
                json("playlist_id" to selected.id, "position" to to).toString()
            }
            "play_playlist" -> {
                val selected = playlist()
                val record = room.nativePlaylistRecords.firstOrNull { it.id == selected.id }
                    ?: throw McpToolError("Playlist not found.")
                requireSuccess(record.tracks.isNotEmpty(), "The playlist is empty.")
                room.play(record, shuffled = args.optBoolean("shuffle"))
                json("requested" to selected.id, "title" to selected.title).toString()
            }
            "delete_playlist" -> {
                val selected = playlist()
                requireSuccess(args.getBoolean("confirm"), "Confirm deletion first.")
                room.deletePlaylist(selected.id)
                requireSuccess(room.nativePlaylists.none { it.id == selected.id }, "Could not delete that playlist.")
                json("deleted" to selected.id).toString()
            }
            "upload_playlist_cover" -> {
                val selected = playlist()
                val bytes = runCatching { Base64.getDecoder().decode(args.getString("image_base64")) }
                    .getOrNull() ?: throw McpToolError("Supply raw base64 image data.")
                requireSuccess(bytes.size in 1..20 * 1024, "Artwork must be 20 KiB or smaller.")
                requireSuccess(room.uploadMcpPlaylistCover(selected.id, bytes),
                    "Use a valid JPEG, PNG, or WebP at most 4096 pixels per side.")
                json("playlist_id" to selected.id, "has_custom_cover" to true).toString()
            }
            "remove_playlist_cover" -> {
                val selected = playlist()
                requireSuccess(room.removePlaylistCover(selected.id), "Could not remove that cover.")
                json("playlist_id" to selected.id, "has_custom_cover" to false).toString()
            }
            else -> throw McpToolError("Unknown library tool.")
        }
    }

    private fun findTrack(id: String): SongMenuTarget {
        val active = room.currentRecord
        active?.tracks?.firstOrNull { it.id == id }?.let { return SongMenuTarget(active, it) }
        trackResults[id]?.let { return it }
        for (record in room.records + room.nativePlaylistRecords) {
            record.tracks.firstOrNull { it.id == id }?.let { return SongMenuTarget(record, it) }
        }
        throw McpToolError("Track not found. Search for it first.", "track_not_found")
    }

    private fun trackInfo(track: Track, fallback: String? = null) =
        json("id" to track.id, "title" to track.title, "artist" to (track.artist ?: fallback))

    private fun playlistInfo(playlist: NativePlaylist) =
        json("id" to playlist.id, "title" to playlist.title, "description" to playlist.description,
            "track_count" to playlist.tracks.size, "has_custom_cover" to (playlist.cover != null))

    private fun <T> page(args: JSONObject, items: List<T>, name: String, transform: (T) -> JSONObject): String {
        val start = args.optInt("offset").coerceAtMost(items.size)
        val limit = args.optInt("limit", 20).coerceIn(1, 40)
        val end = (start + limit).coerceAtMost(items.size)
        return json(name to JSONArray(items.subList(start, end).map(transform)),
            "next_offset" to end.takeIf { it < items.size }).toString()
    }
}

