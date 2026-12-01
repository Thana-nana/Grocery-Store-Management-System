package grocerystore.model.product;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

public final class ProductPhoto {
    public static final int MAX_REQUEST_BYTES = 256 * 1024;
    private static final int MAX_PHOTO_BYTES = 180 * 1024;
    private static final int MAX_DIMENSION = 400;
    private static final String JPEG_PREFIX = "data:image/jpeg;base64,";

    private ProductPhoto() {}

    public static void validate(String dataUrl) {
        // An omitted image preserves the current photo. An empty string removes it.
        if (dataUrl == null || dataUrl.isEmpty()) return;
        if (!dataUrl.startsWith(JPEG_PREFIX) ||
                dataUrl.length() - JPEG_PREFIX.length() > (MAX_PHOTO_BYTES + 2) / 3 * 4) {
            throw new IllegalArgumentException("Choose a JPEG photo within the size limit.");
        }
        byte[] photo;
        try {
            photo = Base64.getDecoder().decode(dataUrl.substring(JPEG_PREFIX.length()));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("The product photo is invalid.");
        }
        if (photo.length == 0 || photo.length > MAX_PHOTO_BYTES) {
            throw new IllegalArgumentException("The product photo is too large or empty.");
        }
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(photo))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IllegalArgumentException("The product photo is invalid.");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if (!reader.getFormatName().equalsIgnoreCase("JPEG")
                        || reader.getWidth(0) > MAX_DIMENSION || reader.getHeight(0) > MAX_DIMENSION) {
                    throw new IllegalArgumentException("The photo must be a JPEG at most 400 pixels on each side.");
                }
                reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException invalid) {
            throw new IllegalArgumentException("The product photo is invalid.");
        }
    }
}
