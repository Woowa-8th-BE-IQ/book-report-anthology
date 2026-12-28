package com.iq.anthology.room;

import com.iq.anthology.support.DomainException;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 모임방에 보낸 사진 한 장. 말에 붙어 다니고(말에는 id와 크기만 둔다), 바이트는 여기에 둔다.
 *
 * <p>보내는 화면이 긴 변 1280px 안팎의 JPEG로 줄여서 보낸다. 서버는 JPEG만, 정해진 크기까지만 받는다.
 * 다른 형식(SVG 등)을 받지 않으므로 내려 줄 때 그림 말고 다른 것으로 해석될 일이 없다.
 */
public class RoomImage {

    /** 한 장의 최대 크기. 화면은 400KB 안으로 줄여 보낸다. */
    public static final int MAX_BYTES = 600_000;
    public static final int MAX_SIDE = 4096;
    /** 문집 하나가 보관하는 사진 수. */
    public static final int MAX_PER_ANTHOLOGY = 300;
    /** 서비스 전체가 보관하는 사진 용량. DB 무료 용량(0.5GB)을 사진이 다 쓰지 않게 한다. */
    public static final long MAX_TOTAL_BYTES = 300L * 1024 * 1024;
    public static final String CONTENT_TYPE = "image/jpeg";

    private Long id;
    private final Long anthologyId;
    private final Long contributorId;
    private final byte[] content;
    private final int width;
    private final int height;
    private final LocalDateTime createdAt;

    public RoomImage(Long id, Long anthologyId, Long contributorId, byte[] content, int width, int height,
                     LocalDateTime createdAt) {
        this.id = id;
        this.anthologyId = Objects.requireNonNull(anthologyId);
        this.contributorId = Objects.requireNonNull(contributorId);
        this.content = Objects.requireNonNull(content);
        this.width = width;
        this.height = height;
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    public static RoomImage of(Long anthologyId, Long contributorId, byte[] content, int width, int height,
                               LocalDateTime now) {
        if (content == null || content.length == 0) {
            throw DomainException.rule("사진을 골라 주세요.");
        }
        if (content.length > MAX_BYTES) {
            throw DomainException.rule("사진이 너무 커요. (최대 " + MAX_BYTES / 1000 + "KB)");
        }
        if (!isJpeg(content) || width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
            throw DomainException.rule("사진을 읽을 수 없어요. 다른 사진으로 해 보세요.");
        }
        return new RoomImage(null, anthologyId, contributorId, content, width, height, now);
    }

    /** JPEG는 FF D8 FF로 시작하고 FF D9로 끝난다. */
    static boolean isJpeg(byte[] content) {
        int n = content.length;
        return n > 4 && (content[0] & 0xFF) == 0xFF && (content[1] & 0xFF) == 0xD8 && (content[2] & 0xFF) == 0xFF
                && (content[n - 2] & 0xFF) == 0xFF && (content[n - 1] & 0xFF) == 0xD9;
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 사진입니다.");
        }
        this.id = id;
    }

    public Long id() {
        return id;
    }

    public Long anthologyId() {
        return anthologyId;
    }

    public Long contributorId() {
        return contributorId;
    }

    public byte[] content() {
        return content;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}
