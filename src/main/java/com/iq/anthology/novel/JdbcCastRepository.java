package com.iq.anthology.novel;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCastRepository implements CastRepository {

    /** 성격 키워드는 한 칸에 줄바꿈으로 나눠 둔다(키워드에는 쉼표·줄바꿈이 들어가지 않는다). */
    private static final String TRAIT_SEPARATOR = "\n";

    private final JdbcClient jdbc;
    private final Clock clock;

    public JdbcCastRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Cast find(Novel novel) {
        List<Character> characters = jdbc.sql("SELECT * FROM novel_character WHERE novel_id = :novelId ORDER BY id")
                .param("novelId", novel.id())
                .query((rs, rowNum) -> new Character(rs.getLong("id"), rs.getString("name"), rs.getString("summary"),
                        traits(rs.getString("traits")), rs.getString("want"), rs.getString("fear"),
                        rs.getDouble("pos_x"), rs.getDouble("pos_y")))
                .list();
        List<Relation> relations = jdbc.sql("SELECT * FROM novel_relation WHERE novel_id = :novelId ORDER BY id")
                .param("novelId", novel.id())
                .query((rs, rowNum) -> new Relation(rs.getLong("id"), rs.getLong("from_id"), rs.getLong("to_id"),
                        rs.getString("label")))
                .list();
        return new Cast(novel, characters, relations);
    }

    @Override
    public Character saveCharacter(Long novelId, Character character) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO novel_character (novel_id, name, summary, traits, want, fear, pos_x, pos_y, created_at)
                        VALUES (:novelId, :name, :summary, :traits, :want, :fear, :x, :y, :createdAt)
                        """)
                .param("novelId", novelId)
                .param("name", character.name())
                .param("summary", character.summary())
                .param("traits", String.join(TRAIT_SEPARATOR, character.traits()))
                .param("want", character.want())
                .param("fear", character.fear())
                .param("x", character.x())
                .param("y", character.y())
                .param("createdAt", LocalDateTime.now(clock))
                .update(keyHolder, "id");
        character.assignId(keyHolder.getKeyAs(Long.class));
        return character;
    }

    @Override
    public void updateCharacter(Character character) {
        jdbc.sql("""
                        UPDATE novel_character
                           SET name = :name, summary = :summary, traits = :traits, want = :want, fear = :fear,
                               pos_x = :x, pos_y = :y
                         WHERE id = :id
                        """)
                .param("name", character.name())
                .param("summary", character.summary())
                .param("traits", String.join(TRAIT_SEPARATOR, character.traits()))
                .param("want", character.want())
                .param("fear", character.fear())
                .param("x", character.x())
                .param("y", character.y())
                .param("id", character.id())
                .update();
    }

    @Override
    public void deleteCharacter(Long characterId) {
        jdbc.sql("DELETE FROM novel_relation WHERE from_id = :id OR to_id = :id").param("id", characterId).update();
        jdbc.sql("DELETE FROM novel_character WHERE id = :id").param("id", characterId).update();
    }

    @Override
    public Relation saveRelation(Long novelId, Relation relation) {
        if (relation.id() != null) {
            jdbc.sql("UPDATE novel_relation SET label = :label WHERE id = :id")
                    .param("label", relation.label())
                    .param("id", relation.id())
                    .update();
            return relation;
        }
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO novel_relation (novel_id, from_id, to_id, label) VALUES (:novelId, :fromId, :toId, :label)")
                .param("novelId", novelId)
                .param("fromId", relation.fromId())
                .param("toId", relation.toId())
                .param("label", relation.label())
                .update(keyHolder, "id");
        relation.assignId(keyHolder.getKeyAs(Long.class));
        return relation;
    }

    @Override
    public void deleteRelation(Long relationId) {
        jdbc.sql("DELETE FROM novel_relation WHERE id = :id").param("id", relationId).update();
    }

    private static List<String> traits(String stored) {
        return stored == null || stored.isBlank() ? List.of()
                : Arrays.stream(stored.split(TRAIT_SEPARATOR)).filter(word -> !word.isBlank()).toList();
    }
}
