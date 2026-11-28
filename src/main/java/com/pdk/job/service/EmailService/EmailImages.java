package com.pdk.job.service.EmailService;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.springframework.core.io.ClassPathResource;

final class EmailImages {
    // Owner originals are under photos/. The older initial badges under photos/icons/ are retained as history.
    private static final Map<String, String> FILES = Map.of(
            "logo", "Get Job Now Logo.jpg", "linkedin", "linkedin.png", "github", "github.png",
            "leetcode", "leetcode.png", "hackerrank", "hackerrank.png", "geeksforgeeks", "geeksforgeeks.png",
            "instagram", "instagram.jpg", "youtube", "youtube.jpg", "whatsapp", "whatsapp.jpg", "email", "email.png");

    private EmailImages() {}

    static String image(List<EmailTemplate.InlineAsset> assets, String key, String alt, int size, boolean circular)
            throws IOException {
        String path = "photos/" + FILES.get(key);
        var resource = new ClassPathResource(path);
        if (!resource.exists()) {
            return "";
        }
        byte[] bytes = resource.getContentAsByteArray();
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                return "";
            }
            var reader = readers.next();
            try {
                reader.setInput(stream);
                String type = switch (reader.getFormatName()) {
                    case "png" -> "image/png";
                    case "JPEG" -> "image/jpeg";
                    default -> null;
                };
                if (type == null) {
                    return "";
                }
                double aspect = (double) reader.getWidth(0) / reader.getHeight(0);
                int width = Math.max(1, (int) Math.round(size * (circular ? Math.min(1, aspect) : aspect)));
                int height = circular ? Math.max(1, (int) Math.round(size / Math.max(1, aspect))) : size;
                String cid = key + "@get-job-now";
                assets.add(new EmailTemplate.InlineAsset(cid, path, type, bytes));
                boolean roundImage = width == height;
                String image = "<img src=\"cid:" + cid + "\" alt=\"" + EmailTemplate.escape(alt) + "\" width=\""
                        + width + "\" height=\"" + height + "\" style=\"vertical-align:middle;border:0"
                        + (roundImage ? ";border-radius:50%" : "") + "\">";
                if (!circular || roundImage) {
                    return image;
                }
                // Fit wide artwork inside the circle without cropping the original.
                return "<span style=\"display:inline-block;width:" + size + "px;height:" + size
                        + "px;line-height:" + size + "px;text-align:center;vertical-align:middle;"
                        + "background:#f4f4f4;border-radius:50%\">" + image + "</span>";
            } catch (IOException invalidImage) {
                return "";
            } finally {
                reader.dispose();
            }
        }
    }
}
