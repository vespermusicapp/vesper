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
    "AI playback access"->R.string.ui_ai_playback_access
    "Allow supported Android assistants to control playback and read the current queue."->R.string.ui_allow_supported_android_assistants_to_control_playback_and_read_the_current_queue
    "Android assistants"->R.string.ui_android_assistants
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
    "Updating Android registration…"->R.string.ui_updating_android_registration
    "Available to authorized Android assistants."->R.string.ui_available_to_authorized_android_assistants
    "AI access disabled."->R.string.ui_ai_access_disabled
    "Android registration is not ready. Reopen Settings to retry."->R.string.ui_android_registration_is_not_ready_reopen_settings_to_retry
    "Off by default. No account credentials or listening history are shared."->R.string.ui_off_by_default_no_account_credentials_or_listening_history_are_shared
    "Android 16 or newer required."->R.string.ui_android_16_or_newer_required
    "Player"->R.string.ui_player
    "Now playing"->R.string.ui_now_playing
    "Close lyrics"->R.string.ui_close_lyrics
    "Minimize player"->R.string.ui_minimize_player
    "Song options"->R.string.ui_song_options
    "Save song"->R.string.ui_save_song
    "Remove saved song"->R.string.ui_remove_saved_song
    "Repeat one"->R.string.ui_repeat_one
    "Repeat all"->R.string.ui_repeat_all
    "Repeat off"->R.string.ui_repeat_off
    else->null
}

@Composable
internal fun uiText(label:String):String=uiStringId(label)?.let{stringResource(it)} ?: label
