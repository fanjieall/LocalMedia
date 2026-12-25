package lab.tvmedia;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * Blocking HTTP helper for the OpenAI-compatible AMD Token Factory endpoint.
 * All methods must be called off the main thread.
 */
public final class AiClient {

    private AiClient() { }

    /** POSTs a JSON body and returns the raw response payload. */
    public static String post(String url, String apiKey, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(25000);
            connection.setReadTimeout(90000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            boolean ok = code >= 200 && code < 300;
            InputStream stream = ok ? connection.getInputStream() : connection.getErrorStream();
            String payload = read(stream);
            if (!ok) {
                throw new IOException("HTTP " + code + " " + truncate(payload));
            }
            return payload;
        } finally {
            connection.disconnect();
        }
    }

    /** Extracts choices[0].message.content text from a chat.completions response. */
    public static String chatContent(String responseJson) {
        String json = AiText.extractJson(responseJson);
        if (json == null) return null;
        int choices = json.indexOf("\"choices\"");
        String scope = choices >= 0 ? json.substring(choices) : json;
        return AiText.findString(scope, "content");
    }

    /**
     * Decodes an image and returns it as a base64 JPEG scaled so the longest
     * edge is at most maxPixel, or null when it cannot be read.
     */
    public static String encodeJpeg(ContentResolver resolver, String location, int maxPixel) {
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(resolver, Uri.parse(location));
            Bitmap bitmap = ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
                int width = info.getSize().getWidth();
                int height = info.getSize().getHeight();
                double scale = Math.min(1.0, (double) maxPixel / Math.max(1, Math.max(width, height)));
                decoder.setTargetSize(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 72, bytes);
            return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            return null;
        }
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) return "";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try (InputStream input = stream) {
            int length;
            while ((length = input.read(buffer)) > 0) bytes.write(buffer, 0, length);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String truncate(String value) {
        if (value == null) return "";
        return value.length() <= 200 ? value : value.substring(0, 200);
    }
}
