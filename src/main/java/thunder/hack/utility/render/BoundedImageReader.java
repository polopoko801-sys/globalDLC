package thunder.hack.utility.render;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * BK's {@code BoundedImageReader}: downsample while decoding, before the full-resolution pixels are
 * ever allocated. Used for album art and custom capes, where a 4K image would otherwise allocate tens of
 * megabytes just to be scaled down to a 40 px card.
 */
public final class BoundedImageReader {
    private BoundedImageReader() {
    }

    public static BufferedImage read(File file, int maxDimension) throws IOException {
        if (maxDimension < 1) throw new IllegalArgumentException("Invalid image limit");
        try (ImageInputStream input = ImageIO.createImageInputStream(file)) {
            if (input == null) throw new IOException("Cannot open image");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unsupported image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1) throw new IOException("Invalid image dimensions");
                int sample = (int) Math.max(1,
                        ((long) Math.max(width, height) + maxDimension - 1) / maxDimension);
                var parameters = reader.getDefaultReadParam();
                parameters.setSourceSubsampling(sample, sample, 0, 0);
                return reader.read(0, parameters);
            } finally {
                reader.dispose();
            }
        }
    }
}
