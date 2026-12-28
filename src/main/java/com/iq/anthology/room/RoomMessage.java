package com.iq.anthology.room;

import com.iq.anthology.support.Texts;
import java.time.LocalDateTime;
import java.util.Objects;

/** 모임방에 남긴 말 한 마디. 사진이 붙을 수 있고, 사진만 보낼 때는 말이 비어 있다. */
public class RoomMessage {

    public static final int BODY_MAX = 500;

    private Long id;
    private final Long anthologyId;
    private final Long contributorId;
    private final String body;
    private final Picture picture;
    private final LocalDateTime createdAt;

    /** 말에 붙은 사진. 바이트는 {@link RoomImage}에 있고 말에는 id와 크기만 둔다. */
    public record Picture(Long id, int width, int height) {
    }

    public RoomMessage(Long id, Long anthologyId, Long contributorId, String body, LocalDateTime createdAt) {
        this(id, anthologyId, contributorId, body, null, createdAt);
    }

    public RoomMessage(Long id, Long anthologyId, Long contributorId, String body, Picture picture,
                       LocalDateTime createdAt) {
        this.id = id;
        this.anthologyId = Objects.requireNonNull(anthologyId);
        this.contributorId = Objects.requireNonNull(contributorId);
        this.body = Objects.requireNonNull(body);
        this.picture = picture;
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    public static RoomMessage say(Long anthologyId, Long contributorId, String body, LocalDateTime now) {
        return new RoomMessage(null, anthologyId, contributorId, Texts.required(body, "말", 1, BODY_MAX), now);
    }

    /** 사진을 보낸다. 곁들이는 말은 없어도 된다. */
    public static RoomMessage show(Long anthologyId, Long contributorId, String caption, Picture picture,
                                   LocalDateTime now) {
        return new RoomMessage(null, anthologyId, contributorId, caption(caption), Objects.requireNonNull(picture),
                now);
    }

    /** 사진에 곁들이는 말. 없으면 빈 문자열. */
    public static String caption(String caption) {
        String body = Texts.optional(caption, "말", BODY_MAX);
        return body == null ? "" : body;
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 말입니다.");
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

    public String body() {
        return body;
    }

    /** 붙은 사진. 없으면 null. */
    public Picture picture() {
        return picture;
    }

    /** 사진을 그릴 수 없는 곳(책, 책갈피 모음, 알림)에 쓸 글. 사진은 "(사진)"으로 적는다. */
    public String readable() {
        if (picture == null) {
            return body;
        }
        return body.isEmpty() ? "(사진)" : "(사진) " + body;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}
