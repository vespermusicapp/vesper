package `in`.nishantapps.vesper.ui.localization

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import `in`.nishantapps.vesper.R

/** Only application-owned labels are looked up here; never pass song metadata, lyrics, or user text. */
internal fun uiStringId(label:String):Int?=when(label) {
    "Settings"->R.string.ui_settings
    "Home"->R.string.ui_home
    "Search"->R.string.ui_search
    "Library"->R.string.ui_library
    "Account"->R.string.ui_account
    "Connected services"->R.string.ui_connected_services
    "Appearance"->R.string.ui_appearance
    "Player, lyrics and Liquid Glass"->R.string.ui_player_lyrics_and_liquid_glass
    "Playback"->R.string.ui_playback
    "Audio quality, EQ and transitions"->R.string.ui_audio_quality_eq_and_transitions
    "Storage & downloads"->R.string.ui_storage_downloads
    "Offline music and download settings"->R.string.ui_offline_music_and_download_settings
    "Customization"->R.string.ui_customization
    "Home shelves and player gestures"->R.string.ui_home_shelves_and_player_gestures
    "Extensions"->R.string.ui_extensions
    "Manage installed extensions"->R.string.ui_manage_installed_extensions
    "Integrations"->R.string.ui_integrations
    "AI assistants and connected apps"->R.string.ui_ai_assistants_and_connected_apps
    "Library & insights"->R.string.ui_library_insights
    "Saved music and listening statistics"->R.string.ui_saved_music_and_listening_statistics
    "About"->R.string.ui_about
    "Updates, changelog and version"->R.string.ui_updates_changelog_and_version
    "Search settings"->R.string.ui_search_settings
    "Clear settings search"->R.string.ui_clear_settings_search
    "No matching settings"->R.string.ui_no_matching_settings
    "Back to Settings"->R.string.ui_back_to_settings
    "Language"->R.string.ui_language
    "App language"->R.string.ui_app_language
    "Choose the interface language"->R.string.ui_choose_the_interface_language
    "System default"->R.string.ui_system_default
    "Some screens may still appear in English."->R.string.ui_some_screens_may_still_appear_in_english
    "Language changes apply to the interface, not song titles or lyrics."->R.string.ui_language_changes_apply_to_the_interface_not_song_titles_or_lyrics
    "Apply"->R.string.ui_apply
    "Cancel"->R.string.ui_cancel
    "Done"->R.string.ui_done
    "Checking account…"->R.string.ui_checking_account
    "Connected"->R.string.ui_connected
    "Saved account · reconnect if needed"->R.string.ui_saved_account_reconnect_if_needed
    "Not connected"->R.string.ui_not_connected
    "Manage account"->R.string.ui_manage_account
    "Sign in"->R.string.ui_sign_in
    "Customize Home"->R.string.ui_customize_home
    "Reorder shelves, change layouts and manage widgets"->R.string.ui_reorder_shelves_change_layouts_and_manage_widgets
    "Compact cards"->R.string.ui_compact_cards
    "Fit more artwork on screen"->R.string.ui_fit_more_artwork_on_screen
    "Artist names and subtitles"->R.string.ui_artist_names_and_subtitles
    "Show secondary text on Home"->R.string.ui_show_secondary_text_on_home
    "Play buttons"->R.string.ui_play_buttons
    "Show quick playback controls on cards"->R.string.ui_show_quick_playback_controls_on_cards
    "Reset Home layout"->R.string.ui_reset_home_layout
    "Restore the default shelf order and visibility"->R.string.ui_restore_the_default_shelf_order_and_visibility
    "Player gestures"->R.string.ui_player_gestures
    "Typography"->R.string.ui_typography
    "App font"->R.string.ui_app_font
    "Player & background"->R.string.ui_player_background
    "Player settings"->R.string.ui_player_settings
    "Player appearance and additional controls"->R.string.ui_player_appearance_and_additional_controls
    "Player layout"->R.string.ui_player_layout
    "Mini-player style"->R.string.ui_mini_player_style
    "Lyrics appearance"->R.string.ui_lyrics_appearance
    "Font, size, alignment, blur and highlight"->R.string.ui_font_size_alignment_blur_and_highlight
    "Background"->R.string.ui_background
    "Motion-reactive fluid"->R.string.ui_motion_reactive_fluid
    "Respond to the movement of your phone"->R.string.ui_respond_to_the_movement_of_your_phone
    "Auto-hide navigation"->R.string.ui_auto_hide_navigation
    "Hide the navigation after 5 seconds of inactivity while playing"->R.string.ui_hide_the_navigation_after_5_seconds_of_inactivity_while_playing
    "Audio"->R.string.ui_audio
    "Playback settings"->R.string.ui_playback_settings
    "Quality, equalizer, stereo balance and playback controls"->R.string.ui_quality_equalizer_stereo_balance_and_playback_controls
    "Downloads"->R.string.ui_downloads
    "Manage downloads"->R.string.ui_manage_downloads
    "Download quality"->R.string.ui_download_quality
    "Download liked songs"->R.string.ui_download_liked_songs
    "Keep a copy of every song you like"->R.string.ui_keep_a_copy_of_every_song_you_like
    "Smart downloads"->R.string.ui_smart_downloads
    "Save the songs you replay most"->R.string.ui_save_the_songs_you_replay_most
    "Wi-Fi only"->R.string.ui_wi_fi_only
    "Avoid mobile data for downloads"->R.string.ui_avoid_mobile_data_for_downloads
    "AI & integrations"->R.string.ui_ai_integrations
    "Native UI extensions"->R.string.ui_native_ui_extensions
    "Manage extensions"->R.string.ui_manage_extensions
    "Install and arrange native UI extensions"->R.string.ui_install_and_arrange_native_ui_extensions
    "Listening insights"->R.string.ui_listening_insights
    "Listening time, top songs, artists and albums"->R.string.ui_listening_time_top_songs_artists_and_albums
    "Saved records"->R.string.ui_saved_records
    "Music on device"->R.string.ui_music_on_device
    "Check for updates"->R.string.ui_check_for_updates
    "Find the latest stable Vesper release"->R.string.ui_find_the_latest_stable_vesper_release
    "Changelog"->R.string.ui_changelog
    "Preview the previous release"->R.string.ui_preview_the_previous_release
    "See what is new in Vesper"->R.string.ui_see_what_is_new_in_vesper
    "Replay introduction"->R.string.ui_replay_introduction
    "See the Vesper spotlight tour again"->R.string.ui_see_the_vesper_spotlight_tour_again
    "Recently played"->R.string.ui_recently_played
    "Made for you"->R.string.ui_made_for_you
    "Speed Dial"->R.string.ui_speed_dial
    "Mood sessions"->R.string.ui_mood_sessions
    "Choose your listening mood"->R.string.ui_choose_your_listening_mood
    "Your collection"->R.string.ui_your_collection
    "On your device"->R.string.ui_on_your_device
    "More music"->R.string.ui_more_music
    "New releases"->R.string.ui_new_releases
    "Moods and genres"->R.string.ui_moods_and_genres
    "View all"->R.string.ui_view_all
    "Refresh"->R.string.ui_refresh
    "More"->R.string.ui_more
    "Edit"->R.string.ui_edit
    "No downloads"->R.string.ui_no_downloads
    "No music on device"->R.string.ui_no_music_on_device
    "History"->R.string.ui_history
    "Playlists"->R.string.ui_playlists
    "Saved"->R.string.ui_saved
    "All"->R.string.ui_all
    "Songs"->R.string.ui_songs
    "Albums"->R.string.ui_albums
    "Artists"->R.string.ui_artists
    "Videos"->R.string.ui_videos
    "Search history"->R.string.ui_search_history
    "Clear history"->R.string.ui_clear_history
    "Find music"->R.string.ui_find_music
    "Add to library"->R.string.ui_add_to_library
    "Songs, artists, albums…"->R.string.ui_songs_artists_albums
    "Clear all"->R.string.ui_clear_all
    "Retry"->R.string.ui_retry
    "Couldn't load music"->R.string.ui_couldn_t_load_music
    "Check your connection and try again."->R.string.ui_check_your_connection_and_try_again
    "Previous"->R.string.ui_previous
    "Next"->R.string.ui_next
    "Play"->R.string.ui_play
    "Pause"->R.string.ui_pause
    "Queue"->R.string.ui_queue
    "Lyrics"->R.string.ui_lyrics
    "Shuffle"->R.string.ui_shuffle
    "Repeat"->R.string.ui_repeat
    "Search Google Fonts"->R.string.ui_search_google_fonts
    "Review font license"->R.string.ui_review_font_license
    "Font license"->R.string.ui_font_license
    "Read the complete license below. No font files are downloaded until you accept."->R.string.ui_read_the_complete_license_below_no_font_files_are_downloaded_until_you_accept
    "Decline"->R.string.ui_decline
    "Accept & download"->R.string.ui_accept_download
    "Downloading…"->R.string.ui_downloading
    "View accepted license"->R.string.ui_view_accepted_license
    "Use system default"->R.string.ui_use_system_default
    "Back"->R.string.ui_back
    "On device"->R.string.ui_on_device
    "Saved music"->R.string.ui_saved_music
    "Featured"->R.string.ui_featured
    "Community"->R.string.ui_community
    "Recent searches"->R.string.ui_recent_searches
    "No listening history yet"->R.string.ui_no_listening_history_yet
    "Songs you play will appear here."->R.string.ui_songs_you_play_will_appear_here
    "Daily mixes and personalized recommendations"->R.string.ui_daily_mixes_and_personalized_recommendations
    "No playlists yet"->R.string.ui_no_playlists_yet
    "New playlist"->R.string.ui_new_playlist
    "Import playlist"->R.string.ui_import_playlist
    "Import music"->R.string.ui_import_music
    "Download audio"->R.string.ui_download_audio
    "Pin music from a song or album menu to keep it here."->R.string.ui_pin_music_from_a_song_or_album_menu_to_keep_it_here
    "Songs you play appear here."->R.string.ui_songs_you_play_appear_here
    "Creating your mixes…"->R.string.ui_creating_your_mixes
    "Play or save some music to build your mixes."->R.string.ui_play_or_save_some_music_to_build_your_mixes
    "No history matches these filters."->R.string.ui_no_history_matches_these_filters
    "Clear search"->R.string.ui_clear_search
    "Version"->R.string.ui_version
    "Android 16 or newer required."->R.string.ui_android_16_or_newer_required
    "Player"->R.string.ui_player
    "Play music video"->R.string.ui_play_music_video
    "Back to audio"->R.string.ui_back_to_audio
    "Finding music video"->R.string.ui_finding_music_video
    "Music video"->R.string.ui_music_video
    "Now playing"->R.string.ui_now_playing
    "Close lyrics"->R.string.ui_close_lyrics
    "Minimize player"->R.string.ui_minimize_player
    "Song options"->R.string.ui_song_options
    "Save song"->R.string.ui_save_song
    "Remove saved song"->R.string.ui_remove_saved_song
    "Repeat one"->R.string.ui_repeat_one
    "Repeat all"->R.string.ui_repeat_all
    "Repeat off"->R.string.ui_repeat_off
    "Account changed. Retry playback."->R.string.ui_account_changed_retry_playback
    "Account playback request failed ("->R.string.ui_account_playback_request_failed
    "Account stream resolution failed ("->R.string.ui_account_stream_resolution_failed
    "Add to playlist"->R.string.ui_add_to_playlist
    "Album options"->R.string.ui_album_options
    "All sections"->R.string.ui_all_sections
    "Clear insights"->R.string.ui_clear_insights
    "Clear listening history"->R.string.ui_clear_listening_history_6ba06772d
    "Collection sort"->R.string.ui_collection_sort
    "Could not prepare the audio stream."->R.string.ui_could_not_prepare_the_audio_stream
    "Couldn't create update storage."->R.string.ui_couldn_t_create_update_storage
    "Couldn't save the update."->R.string.ui_couldn_t_save_the_update
    "Delete playlist"->R.string.ui_delete_playlist_3fef62169
    "Edit playlist"->R.string.ui_edit_playlist
    "Equalizer preset"->R.string.ui_equalizer_preset
    "Export playlist"->R.string.ui_export_playlist
    "Feedback"->R.string.ui_feedback
    "Find in collection"->R.string.ui_find_in_collection
    "GitHub couldn't provide the update file."->R.string.ui_github_couldn_t_provide_the_update_file
    "InnerTubeX could not resolve a playable audio stream."->R.string.ui_innertubex_could_not_resolve_a_playable_audio_stream
    "Insights"->R.string.ui_insights
    "Invalid release version."->R.string.ui_invalid_release_version
    "Invalid track ID."->R.string.ui_invalid_track_id
    "Invalid video ID."->R.string.ui_invalid_video_id
    "Library layout"->R.string.ui_library_layout
    "Manage playlist songs"->R.string.ui_manage_playlist_songs
    "Native anonymous player is not used for a connected account."->R.string.ui_native_anonymous_player_is_not_used_for_a_connected_account
    "Native playback is unavailable for this track."->R.string.ui_native_playback_is_unavailable_for_this_track
    "No authorized clear audio was returned. Open this track in YouTube Music."->R.string.ui_no_authorized_clear_audio_was_returned_open_this_track_in_yout
    "No authorized media formats were returned."->R.string.ui_no_authorized_media_formats_were_returned
    "No lower-quality audio format is available."->R.string.ui_no_lower_quality_audio_format_is_available
    "No matching music video found."->R.string.ui_no_matching_music_video_found
    "No supported tokenless stream is available for this track right now. Retry or open in YouTube Music."->R.string.ui_no_supported_tokenless_stream_is_available_for_this_track_righ
    "Not enough space for the update."->R.string.ui_not_enough_space_for_the_update
    "Options"->R.string.ui_options
    "Personal mix"->R.string.ui_personal_mix
    "Playback quality"->R.string.ui_playback_quality
    "Playlist options"->R.string.ui_playlist_options
    "Playlist songs"->R.string.ui_playlist_songs
    "Reconnect your YouTube Music account to refresh session information."->R.string.ui_reconnect_your_youtube_music_account_to_refresh_session_inform
    "Reconnect your YouTube Music account."->R.string.ui_reconnect_your_youtube_music_account
    "Related music"->R.string.ui_related_music
    "Share"->R.string.ui_share
    "Software update"->R.string.ui_software_update
    "Sync playlists"->R.string.ui_sync_playlists
    "The APK does not match the advertised Vesper release."->R.string.ui_the_apk_does_not_match_the_advertised_vesper_release
    "The APK is not newer than the installed version."->R.string.ui_the_apk_is_not_newer_than_the_installed_version
    "The audio URL did not pass the player's safety checks."->R.string.ui_the_audio_url_did_not_pass_the_player_s_safety_checks
    "The audio representation changed. Retry playback."->R.string.ui_the_audio_representation_changed_retry_playback
    "The audio transport changed. Retry playback."->R.string.ui_the_audio_transport_changed_retry_playback
    "The download failed its integrity check. Please retry."->R.string.ui_the_download_failed_its_integrity_check_please_retry
    "The downloaded file is not a valid APK."->R.string.ui_the_downloaded_file_is_not_a_valid_apk
    "The music account changed. Select the song again."->R.string.ui_the_music_account_changed_select_the_song_again
    "The release APK is not available."->R.string.ui_the_release_apk_is_not_available
    "The release APK is too large."->R.string.ui_the_release_apk_is_too_large
    "The release APK size is invalid."->R.string.ui_the_release_apk_size_is_invalid
    "The release checksum is invalid."->R.string.ui_the_release_checksum_is_invalid
    "The release download link is incomplete."->R.string.ui_the_release_download_link_is_incomplete
    "The release download link is not trusted."->R.string.ui_the_release_download_link_is_not_trusted
    "The release has no verification checksum."->R.string.ui_the_release_has_no_verification_checksum
    "The saved update is no longer valid. Download it again."->R.string.ui_the_saved_update_is_no_longer_valid_download_it_again
    "This APK uses a different signing key. It cannot update the installed build."->R.string.ui_this_apk_uses_a_different_signing_key_it_cannot_update_the_ins
    "This account response requires a supported SABR authorization flow. Open in YouTube Music."->R.string.ui_this_account_response_requires_a_supported_sabr_authorization
    "This track is age-restricted."->R.string.ui_this_track_is_age_restricted
    "This video has no playable streams."->R.string.ui_this_video_has_no_playable_streams
    "This video is not available."->R.string.ui_this_video_is_not_available
    "Too many release download redirects."->R.string.ui_too_many_release_download_redirects
    "Unexpected media server."->R.string.ui_unexpected_media_server
    "Video preparation canceled."->R.string.ui_video_preparation_canceled
    "What's new"->R.string.ui_what_s_new
    "YouTube Music account"->R.string.ui_youtube_music_account
    "YouTube Music did not return a supported tokenless audio stream."->R.string.ui_youtube_music_did_not_return_a_supported_tokenless_audio_strea
    "YouTube Music player returned HTTP "->R.string.ui_youtube_music_player_returned_http
    "YouTube Music session expired. Reconnect your account."->R.string.ui_youtube_music_session_expired_reconnect_your_account
    "YouTube player request failed (HTTP "->R.string.ui_youtube_player_request_failed_http
    "YouTube player request failed. Check your connection and retry."->R.string.ui_youtube_player_request_failed_check_your_connection_and_retry
    "30 days"->R.string.ui_30_days
    "365 days"->R.string.ui_365_days
    "7 days"->R.string.ui_7_days
    "A daily selection of your saved music."->R.string.ui_a_daily_selection_of_your_saved_music
    "AAC"->R.string.ui_aac
    "Album"->R.string.ui_album
    "Any time"->R.string.ui_any_time
    "Apple Music TTML via iTunes metadata lookup"->R.string.ui_apple_music_ttml_via_itunes_metadata_lookup
    "Artist"->R.string.ui_artist
    "Ascending"->R.string.ui_ascending
    "Audio link"->R.string.ui_audio_link
    "Automatic"->R.string.ui_automatic
    "Balanced"->R.string.ui_balanced
    "Balanced, about 160 kbps"->R.string.ui_balanced_about_160_kbps
    "Best available, up to 256 kbps"->R.string.ui_best_available_up_to_256_kbps
    "Better Lyrics"->R.string.ui_better_lyrics
    "Both services"->R.string.ui_both_services
    "Chill"->R.string.ui_chill
    "Choose a song"->R.string.ui_choose_a_song
    "Clear"->R.string.ui_clear
    "Community TTML / LRC"->R.string.ui_community_ttml_lrc
    "Community enhanced LRC"->R.string.ui_community_enhanced_lrc
    "Connecting…"->R.string.ui_connecting
    "Custom"->R.string.ui_custom
    "Custom order"->R.string.ui_custom_order
    "Daily mix"->R.string.ui_daily_mix
    "Damaged file"->R.string.ui_damaged_file
    "Data saver"->R.string.ui_data_saver_5b444f242
    "Default ordering"->R.string.ui_default_ordering
    "Descending"->R.string.ui_descending
    "Disconnected"->R.string.ui_disconnected
    "Downloaded"->R.string.ui_downloaded
    "Downloading"->R.string.ui_downloading_040d0d9ad
    "Earlier"->R.string.ui_earlier
    "Energy"->R.string.ui_energy
    "Explore your taste"->R.string.ui_explore_your_taste
    "FLAC"->R.string.ui_flac
    "Failed"->R.string.ui_failed
    "Familiar songs and fresh picks from your library and available catalog."->R.string.ui_familiar_songs_and_fresh_picks_from_your_library_and_available
    "Favorite rotation"->R.string.ui_favorite_rotation
    "Feel-good music"->R.string.ui_feel_good_music
    "File missing"->R.string.ui_file_missing
    "Fill"->R.string.ui_fill
    "Fit"->R.string.ui_fit
    "Flat"->R.string.ui_flat
    "Focus"->R.string.ui_focus
    "Gentle"->R.string.ui_gentle
    "HQ"->R.string.ui_hq
    "Happy"->R.string.ui_happy
    "High"->R.string.ui_high
    "In order"->R.string.ui_in_order
    "Incomplete file"->R.string.ui_incomplete_file
    "KuGou"->R.string.ui_kugou
    "LQ"->R.string.ui_lq
    "Legacy mirrors · availability varies"->R.string.ui_legacy_mirrors_availability_varies
    "Less-played songs from artists you listen to or save."->R.string.ui_less_played_songs_from_artists_you_listen_to_or_save
    "Liked song"->R.string.ui_liked_song
    "Line timing via Better Lyrics"->R.string.ui_line_timing_via_better_lyrics
    "Loading lyrics…"->R.string.ui_loading_lyrics
    "Loading…"->R.string.ui_loading
    "Local audio"->R.string.ui_local_audio
    "Low"->R.string.ui_low
    "Lyrics unavailable · tap to retry"->R.string.ui_lyrics_unavailable_tap_to_retry
    "LyricsPlus"->R.string.ui_lyricsplus
    "MP3"->R.string.ui_mp3
    "MQ"->R.string.ui_mq
    "Manual"->R.string.ui_manual
    "Match"->R.string.ui_match
    "Medium"->R.string.ui_medium
    "Music for concentration"->R.string.ui_music_for_concentration
    "My status"->R.string.ui_my_status
    "Name"->R.string.ui_name
    "Night"->R.string.ui_night
    "Not verified"->R.string.ui_not_verified
    "OPUS"->R.string.ui_opus
    "On repeat"->R.string.ui_on_repeat
    "On-device audio"->R.string.ui_on_device_audio
    "Paused"->R.string.ui_paused_bcc7daa0c
    "Paxsenix"->R.string.ui_paxsenix
    "Playback & queue"->R.string.ui_playback_queue
    "Playback control"->R.string.ui_playback_control
    "Playlist"->R.string.ui_playlist
    "Playlist management"->R.string.ui_playlist_management
    "Podcasts"->R.string.ui_podcasts
    "QQ Music"->R.string.ui_qq_music
    "Quality unknown"->R.string.ui_quality_unknown
    "Queued"->R.string.ui_queued
    "Quiet"->R.string.ui_quiet
    "Quiet evening listening"->R.string.ui_quiet_evening_listening
    "Read-only"->R.string.ui_read_only
    "Recent"->R.string.ui_recent
    "Rediscover"->R.string.ui_rediscover
    "Reflective"->R.string.ui_reflective
    "Sample rate unknown"->R.string.ui_sample_rate_unknown
    "Share link"->R.string.ui_share_link
    "Share music clip"->R.string.ui_share_music_clip
    "SimpMusic"->R.string.ui_simpmusic
    "Slow down"->R.string.ui_slow_down
    "Smallest files, about 64 kbps"->R.string.ui_smallest_files_about_64_kbps
    "Smart download"->R.string.ui_smart_download
    "Smart shuffle"->R.string.ui_smart_shuffle
    "Song"->R.string.ui_song_fea4b5cef
    "Songs you used to listen to that haven't been played recently."->R.string.ui_songs_you_used_to_listen_to_that_haven_t_been_played_recently
    "Sort by"->R.string.ui_sort_by
    "Spotify"->R.string.ui_spotify
    "TTML · public cached results"->R.string.ui_ttml_public_cached_results
    "Thoughtful listening"->R.string.ui_thoughtful_listening
    "Title"->R.string.ui_title
    "Today"->R.string.ui_today
    "Track"->R.string.ui_track
    "Unison"->R.string.ui_unison
    "Unknown"->R.string.ui_unknown
    "Unreadable file"->R.string.ui_unreadable_file
    "Upbeat listening"->R.string.ui_upbeat_listening
    "Verified"->R.string.ui_verified
    "Vocals"->R.string.ui_vocals
    "Waiting for Wi-Fi"->R.string.ui_waiting_for_wi_fi
    "Warm"->R.string.ui_warm
    "Word timing via Better Lyrics"->R.string.ui_word_timing_via_better_lyrics
    "Year"->R.string.ui_year
    "Yesterday"->R.string.ui_yesterday
    "YouTube Music"->R.string.ui_youtube_music_8f8af6c32
    "Your most-listened tracks, weighted toward recent listening."->R.string.ui_your_most_listened_tracks_weighted_toward_recent_listening
    else->null
}

@Composable
internal fun uiText(label:String):String=uiStringId(label)?.let{stringResource(it)} ?: label
