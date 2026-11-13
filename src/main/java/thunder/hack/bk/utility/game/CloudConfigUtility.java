package thunder.hack.bk.utility.game;

import java.util.concurrent.CompletableFuture;

/** BK's cloud config upload has no backend here: sharing always reports failure (a null result). */
public final class CloudConfigUtility {
    private CloudConfigUtility() {
    }

    public static final class Result {
        public String key;
        public String deletionKey;
    }

    public static CompletableFuture<Result> uploadConfig(String name, String content) {
        return CompletableFuture.completedFuture(null);
    }
}
