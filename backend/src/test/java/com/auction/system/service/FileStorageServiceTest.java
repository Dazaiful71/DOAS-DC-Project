package com.auction.system.service;

import com.auction.system.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileStorageServiceTest {
    @Test void sniffsImagesByMagicBytes() {
        assertThat(FileStorageService.sniff(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0})).isEqualTo("jpg");
        assertThat(FileStorageService.sniff(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0, 0, 0, 0, 0})).isEqualTo("png");
        assertThat(FileStorageService.sniff("RIFF0000WEBP".getBytes())).isEqualTo("webp");
        assertThat(FileStorageService.sniff("<html><script>".getBytes())).isNull();
    }

    @Test void rejectsUnsafeImageUrls() {
        assertThat(FileStorageService.requireSafeImageUrl("https://images.unsplash.com/photo-1?w=1")).isNotNull();
        assertThat(FileStorageService.requireSafeImageUrl("/api/files/123e4567-e89b-12d3-a456-426614174000.png")).isNotNull();
        assertThatThrownBy(() -> FileStorageService.requireSafeImageUrl("javascript:alert(1)")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> FileStorageService.requireSafeImageUrl("http://insecure.example/x.png")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> FileStorageService.requireSafeImageUrl("/api/files/../../etc/passwd")).isInstanceOf(ApiException.class);
    }

    @Test void privateIpsAreNotFraudSignals() {
        assertThat(FraudService.isPublic("172.18.0.1")).isFalse();
        assertThat(FraudService.isPublic("192.168.1.4")).isFalse();
        assertThat(FraudService.isPublic("203.0.113.7")).isTrue();
    }
}
