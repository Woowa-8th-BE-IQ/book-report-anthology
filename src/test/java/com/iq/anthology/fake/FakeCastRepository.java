package com.iq.anthology.fake;

import com.iq.anthology.novel.Cast;
import com.iq.anthology.novel.CastRepository;
import com.iq.anthology.novel.Character;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.Relation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** 사본을 돌려준다. 저장을 빠뜨리면 다시 읽었을 때 바뀐 것이 없다. */
public class FakeCastRepository implements CastRepository {

    private final Map<Long, Long> novelOfCharacter = new LinkedHashMap<>();
    private final Map<Long, Character> characters = new LinkedHashMap<>();
    private final Map<Long, Long> novelOfRelation = new LinkedHashMap<>();
    private final Map<Long, Relation> relations = new LinkedHashMap<>();
    private final AtomicLong ids = new AtomicLong(1);

    @Override
    public Cast find(Novel novel) {
        List<Character> people = new ArrayList<>();
        characters.forEach((id, each) -> {
            if (novelOfCharacter.get(id).equals(novel.id())) {
                people.add(copy(each));
            }
        });
        List<Relation> lines = new ArrayList<>();
        relations.forEach((id, each) -> {
            if (novelOfRelation.get(id).equals(novel.id())) {
                lines.add(new Relation(each.id(), each.fromId(), each.toId(), each.label()));
            }
        });
        return new Cast(novel, people, lines);
    }

    @Override
    public Character saveCharacter(Long novelId, Character character) {
        character.assignId(ids.getAndIncrement());
        novelOfCharacter.put(character.id(), novelId);
        characters.put(character.id(), copy(character));
        return character;
    }

    @Override
    public void updateCharacter(Character character) {
        characters.put(character.id(), copy(character));
    }

    @Override
    public void deleteCharacter(Long characterId) {
        characters.remove(characterId);
        novelOfCharacter.remove(characterId);
        relations.values().removeIf(relation -> relation.touches(characterId));
    }

    @Override
    public Relation saveRelation(Long novelId, Relation relation) {
        if (relation.id() == null) {
            relation.assignId(ids.getAndIncrement());
            novelOfRelation.put(relation.id(), novelId);
        }
        relations.put(relation.id(), new Relation(relation.id(), relation.fromId(), relation.toId(), relation.label()));
        return relation;
    }

    @Override
    public void deleteRelation(Long relationId) {
        relations.remove(relationId);
        novelOfRelation.remove(relationId);
    }

    private static Character copy(Character character) {
        return new Character(character.id(), character.name(), character.summary(), character.traits(),
                character.want(), character.fear(), character.x(), character.y());
    }
}
