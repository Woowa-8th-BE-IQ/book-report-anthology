package com.iq.anthology.web;

import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.novel.Cast;
import com.iq.anthology.novel.Character;
import com.iq.anthology.novel.Relation;
import java.util.List;

/** 인물 수첩 화면에 그릴 것. 관계는 이름으로 풀어 둔다. */
public record CastView(Cast cast, Contributor me) {

    public List<Character> characters() {
        return cast.characters();
    }

    public boolean empty() {
        return cast.isEmpty();
    }

    public boolean editable() {
        return cast.editableBy(me);
    }

    /** 인물을 더 둘 수 있는가. */
    public boolean roomForMore() {
        return cast.characters().size() < Cast.CHARACTERS_MAX;
    }

    public List<Line> lines() {
        return cast.relations().stream().map(relation -> new Line(relation.id(), relation.fromId(), relation.toId(),
                name(relation.fromId()), name(relation.toId()), relation.label())).toList();
    }

    /** 이 인물이 다른 인물을 어떻게 여기는지. */
    public List<Line> linesFrom(Long characterId) {
        return lines().stream().filter(line -> line.fromId().equals(characterId)).toList();
    }

    private String name(Long characterId) {
        return cast.characters().stream().filter(each -> each.id().equals(characterId)).findFirst()
                .map(Character::name).orElse("?");
    }

    /** 관계 한 줄: from → to : label. */
    public record Line(Long id, Long fromId, Long toId, String from, String to, String label) {

        static Line of(Relation relation, String from, String to) {
            return new Line(relation.id(), relation.fromId(), relation.toId(), from, to, relation.label());
        }
    }
}
