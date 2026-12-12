package thunder.hack.market.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.function.Consumer;

/**
 * Zrzut ekranu do webhooka. W 1.21.11 odczyt tekstury ramki idzie przez {@link ScreenshotRecorder},
 * który oddaje obraz na wątku renderowania, więc wynik wraca przez callback.
 */
public final class ScreenshotHelper {
    private ScreenshotHelper() {
    }

    public static void takeScreenshotBytes(Consumer<byte[]> callback) {
        MinecraftClient client = MinecraftClient.getInstance();
        var framebuffer = client.getFramebuffer();
        if (framebuffer == null || framebuffer.textureWidth <= 0 || framebuffer.textureHeight <= 0) {
            callback.accept(null);
            return;
        }
        try {
            ScreenshotRecorder.takeScreenshot(framebuffer, image -> {
                byte[] bytes = null;
                if (image != null) {
                    File tmp = null;
                    try {
                        tmp = File.createTempFile("gombal_shot_", ".png");
                        bytes = encode(image, tmp);
                    } catch (IOException ignored) {
                    } finally {
                        if (tmp != null) tmp.delete();
                    }
                }
                callback.accept(bytes);
            });
        } catch (Exception failure) {
            callback.accept(null);
        }
    }

    /** Takes ownership of source even if output creation/write fails. */
    static byte[] encode(NativeImage source, File output) throws IOException {
        try (source; NativeImage flipped = new NativeImage(source.getWidth(), source.getHeight(), false)) {
            int w = source.getWidth(), h = source.getHeight();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
                flipped.setColorArgb(x, h - 1 - y, source.getColorArgb(x, y));
            flipped.writeTo(output);
            return Files.readAllBytes(output.toPath());
        }
    }
}
