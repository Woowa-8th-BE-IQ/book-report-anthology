package com.iq.anthology.novel;

import java.util.Objects;

/**
 * 한 인물이 다른 인물을 어떻게 여기는지. 방향이 있다: "가람 → 나래: 짝사랑"과 "나래 → 가람: 단골손님"은 따로다.
 * 양쪽이 어긋날 수 있어야 긴장이 생긴다.
 */
public class Relation {

    public static final int LABEL_MAX = 30;

    private Long id;
    private final Long fromId;
    private final Long toId;
    private String label;

    public Relation(Long id, Long fromId, Long toId, String label) {
        this.id = id;
        this.fromId = Objects.requireNonNull(fromId);
        this.toId = Objects.requireNonNull(toId);
        this.label = Objects.requireNonNull(label);
    }

    void relabel(String label) {
        this.label = label;
    }

    public boolean links(Long fromId, Long toId) {
        return this.fromId.equals(fromId) && this.toId.equals(toId);
    }

    public boolean touches(Long characterId) {
        return fromId.equals(characterId) || toId.equals(characterId);
    }

    public void assignId(Long id) {
        if (this.id != null) {
            throw new IllegalStateException("이미 저장된 관계입니다.");
        }
        this.id = Objects.requireNonNull(id);
    }

    public Long id() {
        return id;
    }

    public Long fromId() {
        return fromId;
    }

    public Long toId() {
        return toId;
    }

    public String label() {
        return label;
    }
}
