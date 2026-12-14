package com.auction.system.web;

import com.auction.system.security.CurrentUser;
import com.auction.system.service.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class FileController {
    private final FileStorageService files;

    @PostMapping(value = "/api/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, String> upload(@RequestPart("file") MultipartFile file) {
        CurrentUser.require();
        var stored = files.store(file);
        return Map.of("url", stored.url(), "name", stored.name());
    }

    @GetMapping("/api/files/{name}")
    public ResponseEntity<Resource> get(@PathVariable String name) {
        Resource r = files.load(name);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(files.mime(name)))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(r);
    }
}
