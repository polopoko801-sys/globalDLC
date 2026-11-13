package thunder.hack.bk.utility.game;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;

import java.io.File;
import java.nio.file.Files;
import java.util.function.Consumer;

/**
 * BK's webhook screenshot. On 1.21.11 the frame is read back asynchronously, so the PNG bytes arrive through a
 * callback (null when the capture fails). Every native image is closed.
 */
public final class ScreenshotHelper {
    private ScreenshotHelper() {
    }

    public static void takeScreenshotBytes(Consumer<byte[]> done) {
        try {
            var fb = MinecraftClient.getInstance().getFramebuffer();
            if (fb == null) {
                done.accept(null);
                return;
            }
            ScreenshotRecorder.takeScreenshot(fb, image -> {
                byte[] bytes = null;
                File tmp = null;
                try (image) {
                    tmp = File.createTempFile("gombal_shot_", ".png");
                    image.writeTo(tmp);
                    bytes = Files.readAllBytes(tmp.toPath());
                } catch (Exception ignored) {
                } finally {
                    if (tmp != null) tmp.delete();
                }
                done.accept(bytes);
            });
        } catch (Exception failure) {
            done.accept(null);
        }
    }
}
