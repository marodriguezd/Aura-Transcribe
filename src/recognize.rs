use crate::voice_session::voice_bridge;

voice_bridge! {
    state: RECOG_STATE,
    class: RecognizeActivity,
    cleanup_clears_context: false,
    start_clears_context: true
}
