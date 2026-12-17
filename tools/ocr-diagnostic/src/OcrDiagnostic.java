import dev.frostguard.api.domain.OcrSettingsData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.vision.ocr.OcrEngine;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

public final class OcrDiagnostic {
    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("Usage: IMAGE X1 Y1 X2 Y2 (bottom/right exclusive)");
            System.exit(2);
        }
        BufferedImage image = ImageIO.read(Path.of(args[0]).toFile());
        if (image == null) {
            throw new IllegalArgumentException("Unsupported image: " + args[0]);
        }
        int x1 = Integer.parseInt(args[1]);
        int y1 = Integer.parseInt(args[2]);
        int x2 = Integer.parseInt(args[3]);
        int y2 = Integer.parseInt(args[4]);
        if (x1 < 0 || y1 < 0 || x2 <= x1 || y2 <= y1 || x2 > image.getWidth() || y2 > image.getHeight()) {
            throw new IllegalArgumentException("Crop must be nonempty and inside the image");
        }
        byte[] rgba = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int offset = (y * image.getWidth() + x) * 4;
                rgba[offset] = (byte) (rgb >>> 16);
                rgba[offset + 1] = (byte) (rgb >>> 8);
                rgba[offset + 2] = (byte) rgb;
                rgba[offset + 3] = (byte) 255;
            }
        }
        RawImageData frame = RawImageData.capture(rgba, image.getWidth(), image.getHeight(), 32);
        PointData from = new PointData(x1, y1);
        PointData to = new PointData(x2, y2);
        System.out.println("Image: " + image.getWidth() + "x" + image.getHeight() + "; crop: "
                + x1 + "," + y1 + " to " + x2 + "," + y2);
        System.out.println("DEFAULT (language overload, single line): "
                + quote(OcrEngine.recognizeText(frame, from, to, "eng")));
        for (OcrSettingsData.TextLayout layout : OcrSettingsData.TextLayout.values()) {
            OcrSettingsData config = OcrSettingsData.assembler().textLayout(layout).build();
            System.out.println(layout + ": " + quote(OcrEngine.recognizeText(frame, from, to, config)));
        }
    }

    private static String quote(String text) {
        return "\"" + text.replace("\"", "\\\"") + "\"";
    }
}
