package com.iq.anthology.novel;

import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.support.DomainException;
import com.iq.anthology.support.Texts;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 소설의 인물 수첩: 등장인물과 그 사이의 관계. 관계도 판에 그려진다.
 *
 * <ul>
 *   <li>소설을 쓰는 두 사람만 고친다. 다른 참여자는 본다.</li>
 *   <li>완결한 소설의 수첩은 고치지 않는다(책에 실린 그대로 둔다).</li>
 *   <li>인물은 소설에 12명까지, 이름은 겹치지 않는다.</li>
 *   <li>관계는 방향마다 하나. 같은 방향에 다시 적으면 고쳐 쓴다. 자기 자신과는 잇지 않는다.</li>
 *   <li>인물을 지우면 그 인물에 닿은 관계도 함께 사라진다.</li>
 * </ul>
 */
public class Cast {

    public static final int CHARACTERS_MAX = 12;

    private final Novel novel;
    private final List<Character> characters;
    private final List<Relation> relations;

    public Cast(Novel novel, List<Character> characters, List<Relation> relations) {
        this.novel = Objects.requireNonNull(novel);
        this.characters = new ArrayList<>(characters);
        this.relations = new ArrayList<>(relations);
    }

    public Character add(Contributor writer, String name, String summary, String traits, String want, String fear,
                         double x, double y) {
        requireEditable(writer);
        if (characters.size() >= CHARACTERS_MAX) {
            throw DomainException.rule("등장인물은 " + CHARACTERS_MAX + "명까지 둘 수 있어요.");
        }
        Character character = Character.create(name, summary, traits, want, fear, x, y);
        requireUniqueName(character, null);
        characters.add(character);
        return character;
    }

    public Character describe(Contributor writer, Long characterId, String name, String summary, String traits,
                              String want, String fear) {
        requireEditable(writer);
        Character character = character(characterId);
        character.describe(name, summary, traits, want, fear);
        requireUniqueName(character, characterId);
        return character;
    }

    public Character move(Contributor writer, Long characterId, double x, double y) {
        requireEditable(writer);
        Character character = character(characterId);
        character.moveTo(x, y);
        return character;
    }

    /** 인물을 지운다. 그 인물에 닿은 관계도 함께 지운다. 지워진 관계를 돌려준다. */
    public List<Relation> remove(Contributor writer, Long characterId) {
        requireEditable(writer);
        Character character = character(characterId);
        List<Relation> gone = relations.stream().filter(relation -> relation.touches(characterId)).toList();
        relations.removeAll(gone);
        characters.remove(character);
        return gone;
    }

    /** from이 to를 어떻게 여기는지 적는다. 같은 방향에 이미 있으면 고쳐 쓴다. */
    public Relation relate(Contributor writer, Long fromId, Long toId, String label) {
        requireEditable(writer);
        character(fromId);
        character(toId);
        if (fromId.equals(toId)) {
            throw DomainException.rule("자기 자신과는 이을 수 없어요. 다른 인물을 골라 주세요.");
        }
        String checked = Texts.required(label, "관계", 1, Relation.LABEL_MAX);
        Optional<Relation> existing = relations.stream().filter(relation -> relation.links(fromId, toId)).findFirst();
        if (existing.isPresent()) {
            existing.get().relabel(checked);
            return existing.get();
        }
        Relation relation = new Relation(null, fromId, toId, checked);
        relations.add(relation);
        return relation;
    }

    public Relation unrelate(Contributor writer, Long relationId) {
        requireEditable(writer);
        Relation relation = relations.stream().filter(each -> Objects.equals(each.id(), relationId)).findFirst()
                .orElseThrow(() -> DomainException.notFound("없는 관계예요."));
        relations.remove(relation);
        return relation;
    }

    /** 이 사람이 수첩을 고칠 수 있는가. */
    public boolean editableBy(Contributor contributor) {
        return !novel.isFinished() && novel.isWriter(contributor.id());
    }

    public Character character(Long characterId) {
        return characters.stream().filter(each -> Objects.equals(each.id(), characterId)).findFirst()
                .orElseThrow(() -> DomainException.notFound("없는 인물이에요."));
    }

    private void requireEditable(Contributor writer) {
        if (novel.isFinished()) {
            throw DomainException.rule("완결한 소설의 인물은 고칠 수 없어요.");
        }
        if (!novel.isWriter(writer.id())) {
            throw DomainException.forbidden("소설을 쓰는 두 사람만 인물을 고칠 수 있어요.");
        }
    }

    private void requireUniqueName(Character character, Long exceptId) {
        boolean taken = characters.stream()
                .anyMatch(each -> each != character && !Objects.equals(each.id(), exceptId)
                        && each.name().equals(character.name()));
        if (taken) {
            throw DomainException.conflict("이미 있는 이름이에요: " + character.name());
        }
    }

    public Novel novel() {
        return novel;
    }

    public List<Character> characters() {
        return List.copyOf(characters);
    }

    public List<Relation> relations() {
        return List.copyOf(relations);
    }

    public boolean isEmpty() {
        return characters.isEmpty();
    }
}
