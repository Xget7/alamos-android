package app.alamos.agent

import android.content.Context
import app.alamos.agent.ui.task.RunStrings
import app.alamos.agent.ui.task.RunText

internal fun runStrings(context: Context) = RunStrings { text, args ->
    val id = when (text) {
        RunText.OPEN -> R.string.run_open
        RunText.SELECT -> R.string.run_select
        RunText.SCROLL_TO -> R.string.run_scroll_to
        RunText.READ_ROWS -> R.string.run_read_rows
        RunText.READ_IMAGES -> R.string.run_read_images
        RunText.MATCH -> R.string.run_match
        RunText.EACH_MATCH -> R.string.run_each_match
        RunText.SELECT_ROW -> R.string.run_select_row
        RunText.SELECT_IMAGE -> R.string.run_select_image
        RunText.LONG_PRESS -> R.string.run_long_press
        RunText.DOUBLE_TAP -> R.string.run_double_tap
        RunText.SWIPE -> R.string.run_swipe
        RunText.DRAG -> R.string.run_drag
        RunText.SET_LEVEL -> R.string.run_set_level
        RunText.PRESS_BACK -> R.string.run_press_back
        RunText.PRESS_ENTER -> R.string.run_press_enter
        RunText.REACH -> R.string.run_reach
        RunText.FIND_LABEL -> R.string.run_find_label
        RunText.FIND_TIMEOUT -> R.string.run_find_timeout
        RunText.SHOW -> R.string.run_show
        RunText.ON_MAIN_SCREEN -> R.string.run_on_main_screen
        RunText.PEEK -> R.string.run_peek
        RunText.PREVIEWED -> R.string.run_previewed
        RunText.IS_SELECTED -> R.string.run_is_selected
        RunText.SHOWS_LEVEL -> R.string.run_shows_level
        RunText.LIST_READ -> R.string.run_list_read
        RunText.CALL -> R.string.run_call
        RunText.FUNCTION_RETURNED -> R.string.run_function_returned
        RunText.MATCH_SUMMARY -> R.string.run_match_summary
        RunText.ENTER_TEXT_IN -> R.string.run_enter_text_in
        RunText.ENTER_TEXT -> R.string.run_enter_text
        RunText.UNNAMED_CONTROL -> R.string.run_unnamed_control
        RunText.THE_FIELD -> R.string.run_the_field
        RunText.IS_OPEN -> R.string.run_is_open
        RunText.IS_ON -> R.string.run_is_on
        RunText.IS_OFF -> R.string.run_is_off
        RunText.ON_SCREEN -> R.string.run_on_screen
        RunText.NO_LONGER_ON_SCREEN -> R.string.run_no_longer_on_screen
        RunText.HAS_NEW_TEXT -> R.string.run_has_new_text
        RunText.NOTHING_CONFIRMED -> R.string.run_nothing_confirmed
        RunText.TURN_STOPPED -> R.string.run_turn_stopped
        RunText.NOT_FOUND -> R.string.run_not_found
        RunText.SEVERAL_FOUND -> R.string.run_several_found
        RunText.ACTION_FAILED -> R.string.run_action_failed
        RunText.READ_FAILED -> R.string.run_read_failed
        RunText.TIMEOUT -> R.string.run_timeout
        RunText.APP_LOST -> R.string.run_app_lost
        RunText.NEEDS_CONFIRMATION -> R.string.run_needs_confirmation
        RunText.REFUSED -> R.string.run_refused
        RunText.RUNNER_FAILED -> R.string.run_runner_failed
        RunText.NOT_ALLOWED -> R.string.run_not_allowed
        RunText.DEVICE_LOCKED -> R.string.run_device_locked
        RunText.NO_SESSION -> R.string.run_no_session
        RunText.SCREEN_LIMIT -> R.string.run_screen_limit
        RunText.WAIT_CODE -> R.string.run_wait_code
        RunText.CODE_RECEIVED -> R.string.run_code_received
        RunText.READ_VALUE -> R.string.run_read_value
        RunText.VALUE_READ -> R.string.run_value_read
        RunText.SIGN_IN_NEEDED -> R.string.run_sign_in_needed
        RunText.SYSTEM_REQUEST -> R.string.run_system_request
        RunText.CONSENT_STEP -> R.string.run_consent_step
        RunText.CONSENT_DECLINED -> R.string.run_consent_declined
        RunText.ACCEPT -> R.string.run_accept
        RunText.DECLINE -> R.string.run_decline
        RunText.STEP_PAIR -> R.string.run_step_pair
        RunText.INTERRUPTED -> R.string.run_interrupted
        RunText.REPLY_INTERRUPTED -> R.string.run_reply_interrupted
        RunText.EFFECT_UNKNOWN -> R.string.run_effect_unknown
        RunText.DELEGATED -> R.string.run_delegated
        RunText.REPAIR_TRIED -> R.string.run_repair_tried
        RunText.REPAIR_FAILED -> R.string.run_repair_failed
        RunText.REPAIR_UNAVAILABLE -> R.string.run_repair_unavailable
        RunText.ESCALATED_OFF_SCREEN -> R.string.run_escalated_off_screen
        RunText.ESCALATED_AMBIGUOUS -> R.string.run_escalated_ambiguous
        RunText.ESCALATED_BLOCKED -> R.string.run_escalated_blocked
        RunText.ESCALATED_NO_WAY -> R.string.run_escalated_no_way
        RunText.ESCALATED_UNSAFE -> R.string.run_escalated_unsafe
        RunText.SESSION_CLOSED -> R.string.run_session_closed
        RunText.CHECKING -> R.string.run_checking
        RunText.EXECUTOR_BACK -> R.string.run_executor_back
        RunText.EXECUTOR_FORWARD -> R.string.run_executor_forward
        RunText.EXECUTOR_BACKWARD -> R.string.run_executor_backward
        RunText.EXECUTOR_READ -> R.string.run_executor_read
        RunText.EXECUTOR_CONTINUE -> R.string.run_executor_continue
        RunText.EXECUTOR_REPAIRING -> R.string.run_executor_repairing
        RunText.SUPERVISING -> R.string.run_supervising
        RunText.TAP_TARGET -> R.string.run_tap_target
        RunText.EXECUTOR_REACHING -> R.string.run_executor_reaching
        RunText.EXECUTOR_LOOKING -> R.string.run_executor_looking
        RunText.EXECUTOR_CHOOSING -> R.string.run_executor_choosing
        RunText.STEP_DONE -> R.string.run_step_done
        RunText.STEP_DONE_LATE -> R.string.run_step_done_late
        RunText.STEP_STOPPED -> R.string.run_step_stopped
        RunText.STEP_SKIPPED -> R.string.run_step_skipped
        RunText.STEP_RECONCILED -> R.string.run_step_reconciled
        RunText.CHECK_STOPPED -> R.string.run_check_stopped
        RunText.CHECK_LOCKED -> R.string.run_check_locked
        RunText.PLANNING -> R.string.run_planning
        RunText.PLANNING_READS -> R.string.run_planning_reads
        RunText.STALE_REPLY -> R.string.run_stale_reply
        RunText.HISTORY_UNSAVED -> R.string.run_history_unsaved
        RunText.PLANNING_LOCKED -> R.string.run_planning_locked
        RunText.TURN_ON -> R.string.run_turn_on
        RunText.TURN_OFF -> R.string.run_turn_off
        RunText.TASK -> R.string.run_task
    }
    if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
}
