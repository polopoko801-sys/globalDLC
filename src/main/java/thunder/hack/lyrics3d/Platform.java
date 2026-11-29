package thunder.hack.lyrics3d;

/** Build differences of the original project, reduced to the one flag the renderer reads. */
public final class Platform {
    /**
     * Whether the crisp text pass may write depth so clouds and weather stay behind it. The original turns this
     * on for 1.21.9+ only; our renderer draws in the under-HUD pass with the world's depth buffer already
     * cleared, so it stays off and nothing is written.
     */
    public static final boolean WORLD_DEPTH_WRITE = false;

    private Platform() {
    }
}
