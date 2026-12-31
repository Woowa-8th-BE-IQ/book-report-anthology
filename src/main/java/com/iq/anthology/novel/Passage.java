package com.iq.anthology.novel;

import com.iq.anthology.support.Texts;
import java.time.LocalDateTime;
import java.util.Objects;

/** 소설의 한 대목. 한 사람이 한 번에 쓴 만큼이다. order는 소설 안의 차례(1부터). */
public class Passage {

    public static final int BODY_MAX = 2000;

    private Long id;
    private final int order;
    private final Long contributorId;
    private String body;
    private final LocalDateTime createdAt;

    public Passage(Long id, int order, Long contributorId, String body, LocalDateTime createdAt) {
        this.id = id;
        this.order = order;
        this.contributorId = Objects.requireNonNull(contributorId);
        this.body = Objects.requireNonNull(body);
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    static Passage write(int order, Long contributorId, String body, LocalDateTime now) {
        return new Passage(null, order, contributorId, checked(body), now);
    }

    void rewrite(String body) {
        this.body = checked(body);
    }

    private static String checked(String body) {
        return Texts.required(body, "대목", 1, BODY_MAX);
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 대목입니다.");
        }
        this.id = Objects.requireNonNull(id);
    }

    public boolean isWrittenBy(Long contributorId) {
        return this.contributorId.equals(contributorId);
    }

    public Long id() {
        return id;
    }

    public int order() {
        return order;
    }

    public Long contributorId() {
        return contributorId;
    }

    public String body() {
        return body;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}
