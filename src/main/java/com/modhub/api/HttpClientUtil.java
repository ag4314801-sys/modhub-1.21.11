package com.modhub.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

public final class HttpClientUtil {
    public static final String USER_AGENT = "ModHub-Fabric/1.21.11 (Mozilla/5.0)";

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final int MAX_REDIRECTS = 5;

    public interface ProgressCallback {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    private HttpClientUtil() {
    }

    public static String urlEncode(String value) {
        if (value == null) {
            return "";
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public static JsonElement getJson(String urlString, Map<String, String> extraHeaders) throws IOException {
        HttpURLConnection conn = openConnectionFollowingRedirects(urlString, extraHeaders, "application/json");
        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                String errorBody = readStreamQuietly(conn.getErrorStream());
                if ((status == 401 || status == 403) && isCurseForgeUrl(urlString)) {
                    throw new IOException("CurseForge " + status
                            + ": Check API key in Settings or regenerate key at console.curseforge.com"
                            + (errorBody.isEmpty() ? "" : " (" + truncate(errorBody, 100) + ")"));
                }
                throw new IOException("HTTP " + status + " for " + urlString
                        + (errorBody.isEmpty() ? "" : ": " + truncate(errorBody, 180)));
            }
            try (InputStream is = conn.getInputStream();
                 InputStreamReader isr = new InputStreamReader(is, StandardCharsets.UTF_8);
                 BufferedReader reader = new BufferedReader(isr)) {
                return JsonParser.parseReader(reader);
            }
        } finally {
            conn.disconnect();
        }
    }

    public static byte[] downloadBytes(String urlString, int maxBytes) throws IOException {
        HttpURLConnection conn = openConnectionFollowingRedirects(urlString, null, "image/*,*/*;q=0.8");
        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + " fetching image " + urlString);
            }
            long contentLength = conn.getContentLengthLong();
            if (contentLength > maxBytes) {
                throw new IOException("Image exceeds size limit: " + contentLength);
            }
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                int total = 0;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) {
                        throw new IOException("Image stream exceeded size limit.");
                    }
                    out.write(buffer, 0, read);
                }
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }

    public static void downloadFile(
            String urlString,
            Path targetFile,
            Map<String, String> extraHeaders,
            ProgressCallback callback
    ) throws IOException {
        Path parent = targetFile.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        Path tempFile = targetFile.resolveSibling(targetFile.getFileName().toString() + ".modhub.tmp");
        HttpURLConnection conn = openConnectionFollowingRedirects(urlString, extraHeaders, "*/*");
        try {
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                String errorBody = readStreamQuietly(conn.getErrorStream());
                if ((status == 401 || status == 403) && isCurseForgeUrl(urlString)) {
                    throw new IOException("CurseForge " + status
                            + ": Check API key in Settings or regenerate key at console.curseforge.com"
                            + (errorBody.isEmpty() ? "" : " (" + truncate(errorBody, 100) + ")"));
                }
                throw new IOException("Download failed with HTTP " + status + " from " + urlString
                        + (errorBody.isEmpty() ? "" : ": " + truncate(errorBody, 140)));
            }

            long totalBytes = conn.getContentLengthLong();
            long downloadedBytes = 0L;
            byte[] buffer = new byte[16384];

            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 OutputStream out = Files.newOutputStream(tempFile)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    downloadedBytes += read;
                    if (callback != null) {
                        callback.onProgress(downloadedBytes, totalBytes);
                    }
                }
            }

            Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
            if (callback != null) {
                callback.onProgress(downloadedBytes, totalBytes > 0 ? totalBytes : downloadedBytes);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
            }
            throw e;
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openConnectionFollowingRedirects(
            String urlString,
            Map<String, String> extraHeaders,
            String acceptHeader
    ) throws IOException {
        String currentUrl = urlString;
        for (int redirectCount = 0; redirectCount <= MAX_REDIRECTS; redirectCount++) {
            URL url = URI.create(currentUrl).toURL();
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", acceptHeader);

            if (extraHeaders != null) {
                for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        conn.setRequestProperty(entry.getKey(), entry.getValue());
                    }
                }
            }

            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307
                    || status == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.trim().isEmpty()) {
                    throw new IOException("Redirect without Location header for " + currentUrl);
                }
                URI resolved = URI.create(currentUrl).resolve(location);
                currentUrl = resolved.toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects for " + urlString);
    }

    private static boolean isCurseForgeUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase();
        return lower.contains("curseforge.com") || lower.contains("forgecdn.net");
    }

    private static String readStreamQuietly(InputStream stream) {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null && sb.length() < 512) {
                sb.append(line).append(' ');
            }
        } catch (IOException ignored) {
        }
        return sb.toString().trim();
    }

    private static String truncate(String text, int maxLen) {
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen) + "...";
    }
}
