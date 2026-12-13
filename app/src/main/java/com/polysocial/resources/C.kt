// Contributors: OpenAI Codex (removed the unused Events action tag, #381).
// Contributors: OpenAI Codex (public bio test tag, #449).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: OpenAI Codex (Organization navigation tag, #140).
// Contributors: Claude (app shell and tab test tags, #41; loading state tag, #43; Create Event
// tags, #46; "+" button, #110; app bar action tags, #84; error state tags, #74; Create Event
// organizer row tags, #134; error state secondary link, #208).
// Contributors: OpenAI Codex (map event-detail tags, #50); Claude (removed them once the map opened
// the event detail, #112).
// Contributors: OpenAI Codex (Profile privacy navigation and action tags, #103).
// Contributors: Claude Opus 5.5 (My friend code tags, #339); Konstantinos Perdikeas (directed,
// reviewed and owns them).
// Contributors: OpenAI Codex (group and chat privacy notice tags, #241).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's check-in tag, #473); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (Edit event's capacity warning tag, #407).
// Contributors: Claude Opus 5.5 (student profile tags, #368); Konstantinos Perdikeas (directed,
// reviewed and owns them).
// Contributors: OpenAI Codex (profile username test tag, #451).
// Contributors: Gemini 4 Neon (high) (Search chats test tags, #646; Create event discard
// confirmation tags, #647), under Lucas Pinto Ricardo's supervision and approval.
// Contributors: Claude (Opus 5.5, Anthropic) (the Chats icon's dot tag, #458).
package com.polysocial.resources

// Like R, but C
object C {
  object Tag {
    const val greeting_robo = "second_screen_greeting"

    const val second_screen_container = "second_screen_container"

    const val app_shell = "app_shell"
    const val app_bar_title = "app_bar_title"
    const val bottom_nav = "bottom_nav"
    const val loading_state = "loading_state"
    const val error_state = "error_state"
    const val error_retry = "error_retry"
    const val error_secondary = "error_secondary"
    const val profile_privacy_entry = "profile_privacy_entry"
    const val profile_friend_code_entry = "profile_friend_code_entry"
    const val friend_code_screen = "friend_code_screen"
    const val friend_code_heading = "friend_code_heading"
    const val friend_code_close = "friend_code_close"
    const val friend_code_content = "friend_code_content"
    const val friend_code_qr = "friend_code_qr"
    const val friend_code_name = "friend_code_name"
    const val friend_code_details = "friend_code_details"
    const val friend_code_info = "friend_code_info"
    const val friend_code_error = "friend_code_error"
    const val friend_code_scan = "friend_code_scan"
    const val scan_friend_screen = "scan_friend_screen"
    const val scan_friend_close = "scan_friend_close"
    const val scan_friend_camera = "scan_friend_camera"
    const val scan_friend_loading = "scan_friend_loading"
    const val scan_friend_torch = "scan_friend_torch"
    const val scan_friend_camera_off = "scan_friend_camera_off"
    const val scan_friend_open_settings = "scan_friend_open_settings"
    const val scan_friend_back_to_my_code = "scan_friend_back_to_my_code"
    const val scan_friend_problem = "scan_friend_problem"
    const val scan_friend_problem_title = "scan_friend_problem_title"
    const val scan_friend_scan_again = "scan_friend_scan_again"
    const val scan_friend_card = "scan_friend_card"
    const val scan_friend_button = "scan_friend_button"
    const val scan_friend_note = "scan_friend_note"
    const val profile_friends_count = "profile_friends_count"
    const val profile_friends_status = "profile_friends_status"
    const val profile_friends_retry = "profile_friends_retry"
    const val profile_friends_private = "profile_friends_private"
    const val profile_friend_row = "profile_friend_row"
    const val student_profile_name = "student_profile_name"
    const val student_profile_username = "student_profile_username"
    const val student_profile_details = "student_profile_details"
    const val student_profile_bio = "student_profile_bio"
    const val student_profile_interest = "student_profile_interest"
    const val student_profile_screen = "student_profile_screen"
    const val student_profile_back = "student_profile_back"
    const val student_profile_loading = "student_profile_loading"
    const val student_profile_error = "student_profile_error"
    const val student_profile_not_found = "student_profile_not_found"
    const val profile_photo = "profile_photo"
    const val profile_my_profile_entry = "profile_my_profile_entry"
    const val my_profile_screen = "my_profile_screen"
    const val my_profile_back = "my_profile_back"
    const val my_profile_edit = "my_profile_edit"
    const val my_profile_not_ready = "my_profile_not_ready"
    const val friend_code_back_to_profile = "friend_code_back_to_profile"
    const val privacy_screen = "privacy_screen"
    const val privacy_heading = "privacy_heading"
    const val privacy_back = "privacy_back"
    const val privacy_matching = "privacy_matching"
    const val privacy_download = "privacy_download"
    const val privacy_full_notice = "privacy_full_notice"
    const val privacy_delete = "privacy_delete"
    const val privacy_snackbar = "privacy_snackbar"
    const val privacy_notice_screen = "privacy_notice_screen"
    const val privacy_notice_heading = "privacy_notice_heading"
    const val privacy_notice_date = "privacy_notice_date"
    const val privacy_contact = "privacy_contact"
    const val privacy_groups = "privacy_groups"
    const val privacy_chats = "privacy_chats"
    const val privacy_photos = "privacy_photos"
    const val privacy_notice_photos = "privacy_notice_photos"
    const val privacy_notice_groups = "privacy_notice_groups"
    const val privacy_notice_chats = "privacy_notice_chats"
    const val privacy_notice_check_in = "privacy_notice_check_in"

    const val app_bar_action_search_chats = "app_bar_action_search_chats"

    const val search_chats_screen = "search_chats_screen"
    const val search_chats_back = "search_chats_back"
    const val search_chats_input = "search_chats_input"
    const val search_chats_clear = "search_chats_clear"
    const val search_chats_empty_query = "search_chats_empty_query"
    const val search_chats_no_matches = "search_chats_no_matches"
    const val search_chats_clear_action = "search_chats_clear_action"
    const val search_chats_results = "search_chats_results"
    const val search_chats_offline_banner = "search_chats_offline_banner"

    const val nav_item_events = "nav_item_events"
    const val nav_item_map = "nav_item_map"
    const val nav_item_chats = "nav_item_chats"
    const val nav_chats_unread_dot = "nav_chats_unread_dot"
    const val nav_item_profile = "nav_item_profile"
    const val nav_item_organization = "nav_item_organization"

    const val screen_events = "screen_events"
    const val screen_map = "screen_map"
    const val screen_chats = "screen_chats"
    const val screen_profile = "screen_profile"

    const val create_event_button = "create_event_button"
    const val create_event_screen = "create_event_screen"
    const val create_event_close = "create_event_close"
    const val create_event_organized_by = "create_event_organized_by"
    const val create_event_organizer_loading = "create_event_organizer_loading"
    const val create_event_organizer_avatar = "create_event_organizer_avatar"
    const val create_event_verified_badge = "create_event_verified_badge"
    const val create_event_title = "create_event_title"
    const val create_event_description = "create_event_description"
    const val create_event_date = "create_event_date"
    const val create_event_start = "create_event_start"
    const val create_event_end = "create_event_end"
    const val create_event_end_next_day = "create_event_end_next_day"
    const val create_event_location = "create_event_location"
    const val create_event_capacity = "create_event_capacity"
    const val create_event_capacity_warning = "create_event_capacity_warning"
    const val create_event_private = "create_event_private"
    const val create_event_public = "create_event_public"
    const val create_event_submit = "create_event_submit"
    const val create_event_failure = "create_event_failure"
    const val create_event_dialog_confirm = "create_event_dialog_confirm"
    const val create_event_dialog_dismiss = "create_event_dialog_dismiss"
    const val create_event_dialog_clear = "create_event_dialog_clear"
    const val create_event_discard_confirm = "create_event_discard_confirm"
    const val create_event_discard_keep = "create_event_discard_keep"
    const val event_created_screen = "event_created_screen"
    const val event_created_view_event = "event_created_view_event"
    const val event_created_back_to_map = "event_created_back_to_map"

    /** The chip for [category], e.g. `create_event_category_STUDY`. */
    fun createEventCategory(category: String) = "create_event_category_$category"

    /** The inline error with this name, e.g. `create_event_error_MISSING_TITLE`. */
    fun createEventError(error: String) = "create_event_error_$error"
  }
}
