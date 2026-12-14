package com.auction.system.service;

import com.auction.system.common.ApiException;
import com.auction.system.config.AppProperties;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Image uploads on a volume shared by all nodes. Files are identified by their magic bytes (the
 * client's Content-Type is not trusted), renamed to a random id, and resolved inside the upload root only.
 */
@Service
public class FileStorageService {
    private static final Pattern SAFE_NAME = Pattern.compile("^[a-f0-9\\-]{36}\\.(jpg|png|webp|gif)$");
    private static final Map<String, String> MIME = Map.of("jpg", "image/jpeg", "png", "image/png", "webp", "image/webp", "gif", "image/gif");
    private static final Pattern SAFE_URL = Pattern.compile("^(/api/files/[a-f0-9\\-]{36}\\.(jpg|png|webp|gif)|https://[\\w.-]+(:\\d+)?/[^\\s\"'<>]*)$");

    private final Path root;

    public FileStorageService(AppProperties props) throws IOException {
        this.root = Path.of(props.uploads().dir()).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    public record Stored(String name, String url, String mime, byte[] bytes) {}

    public Stored store(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ApiException.badRequest("EMPTY", "No file uploaded");
        try {
            byte[] bytes = file.getBytes();
            String ext = sniff(bytes);
            if (ext == null) throw ApiException.badRequest("UNSUPPORTED", "Only JPEG, PNG, WebP or GIF images are allowed");
            String name = UUID.randomUUID() + "." + ext;
            Files.write(resolve(name), bytes);
            return new Stored(name, "/api/files/" + name, MIME.get(ext), bytes);
        } catch (IOException e) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "IO", "Could not store the file");
        }
    }

    public Resource load(String name) {
        Path p = resolve(name);
        if (!Files.exists(p)) throw ApiException.notFound("File");
        return new PathResource(p);
    }

    public String mime(String name) { return MIME.getOrDefault(name.substring(name.lastIndexOf('.') + 1), "application/octet-stream"); }

    public byte[] read(String name) throws IOException { return Files.readAllBytes(resolve(name)); }

    public void delete(String name) {
        try { Files.deleteIfExists(resolve(name)); } catch (IOException ignored) { }
    }

    private Path resolve(String name) {
        if (!SAFE_NAME.matcher(name).matches()) throw ApiException.badRequest("BAD_NAME", "Invalid file name");
        Path p = root.resolve(name).normalize();
        if (!p.startsWith(root)) throw ApiException.badRequest("BAD_NAME", "Invalid file name");
        return p;
    }

    static String sniff(byte[] b) {
        if (b.length < 12) return null;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "gif";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "webp";
        return null;
    }

    /** Listing images must be our own uploads or https URLs; blocks javascript:/data: and other schemes. */
    public static String requireSafeImageUrl(String url) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return null;
        if (!SAFE_URL.matcher(u).matches()) throw ApiException.badRequest("BAD_IMAGE_URL", "Images must be uploaded files or https links");
        return u;
    }

    public InputStream open(String name) throws IOException { return Files.newInputStream(resolve(name)); }
}
