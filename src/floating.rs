use crate::voice_session::voice_bridge;

voice_bridge! {
    state: FLOATING_STATE,
    class: FloatingOverlayService,
    cleanup_clears_context: true,
    start_clears_context: false,
    with_ephemeral_context
}
