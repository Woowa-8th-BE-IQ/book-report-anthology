package com.iq.anthology.novel;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcNovelRepository implements NovelRepository {

    private final JdbcClient jdbc;

    public JdbcNovelRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Novel save(Novel novel) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO novel (anthology_id, title, starter_id, partner_id, status, end_proposed_by,
                                           created_at, finished_at)
                        VALUES (:anthologyId, :title, :starterId, :partnerId, :status, :endProposedBy,
                                :createdAt, :finishedAt)
                        """)
                .param("anthologyId", novel.anthologyId())
                .param("title", novel.title())
                .param("starterId", novel.starterId())
                .param("partnerId", novel.partnerId())
                .param("status", novel.status().name())
                .param("endProposedBy", novel.endProposedBy())
                .param("createdAt", novel.createdAt())
                .param("finishedAt", novel.finishedAt())
                .update(keyHolder, "id");
        novel.assignId(keyHolder.getKeyAs(Long.class));
        novel.passages().forEach(passage -> addPassage(novel.id(), passage));
        return novel;
    }

    @Override
    public Passage addPassage(Long novelId, Passage passage) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO novel_passage (novel_id, passage_order, contributor_id, body, created_at)
                        VALUES (:novelId, :order, :contributorId, :body, :createdAt)
                        """)
                .param("novelId", novelId)
                .param("order", passage.order())
                .param("contributorId", passage.contributorId())
                .param("body", passage.body())
                .param("createdAt", passage.createdAt())
                .update(keyHolder, "id");
        passage.assignId(keyHolder.getKeyAs(Long.class));
        return passage;
    }

    @Override
    public void updatePassage(Passage passage) {
        jdbc.sql("UPDATE novel_passage SET body = :body WHERE id = :id")
                .param("body", passage.body())
                .param("id", passage.id())
                .update();
    }

    @Override
    public void updateState(Novel novel) {
        jdbc.sql("""
                        UPDATE novel
                           SET partner_id = :partnerId, status = :status, end_proposed_by = :endProposedBy,
                               finished_at = :finishedAt
                         WHERE id = :id
                        """)
                .param("partnerId", novel.partnerId())
                .param("status", novel.status().name())
                .param("endProposedBy", novel.endProposedBy())
                .param("finishedAt", novel.finishedAt())
                .param("id", novel.id())
                .update();
    }

    @Override
    public List<Novel> findByAnthologyId(Long anthologyId) {
        List<Row> rows = jdbc.sql("SELECT * FROM novel WHERE anthology_id = :anthologyId ORDER BY id DESC")
                .param("anthologyId", anthologyId)
                .query(JdbcNovelRepository::row)
                .list();
        return withPassages(rows);
    }

    @Override
    public Optional<Novel> findById(Long novelId) {
        return jdbc.sql("SELECT * FROM novel WHERE id = :id")
                .param("id", novelId)
                .query(JdbcNovelRepository::row)
                .optional()
                .map(row -> withPassages(List.of(row)).getFirst());
    }

    @Override
    public Optional<Novel> lockById(Long novelId) {
        return jdbc.sql("SELECT * FROM novel WHERE id = :id FOR UPDATE")
                .param("id", novelId)
                .query(JdbcNovelRepository::row)
                .optional()
                .map(row -> withPassages(List.of(row)).getFirst());
    }

    @Override
    public int deleteByWriter(Long contributorId) {
        List<Long> ids = jdbc.sql("SELECT id FROM novel WHERE starter_id = :id OR partner_id = :id")
                .param("id", contributorId)
                .query(Long.class)
                .list();
        if (ids.isEmpty()) {
            return 0;
        }
        jdbc.sql("DELETE FROM novel_relation WHERE novel_id IN (:ids)").param("ids", ids).update();
        jdbc.sql("DELETE FROM novel_character WHERE novel_id IN (:ids)").param("ids", ids).update();
        jdbc.sql("DELETE FROM novel_passage WHERE novel_id IN (:ids)").param("ids", ids).update();
        jdbc.sql("DELETE FROM novel WHERE id IN (:ids)").param("ids", ids).update();
        return ids.size();
    }

    private List<Novel> withPassages(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<Passage>> passages = passagesOf(rows.stream().map(Row::id).toList());
        return rows.stream().map(row -> row.toNovel(passages.getOrDefault(row.id(), List.of()))).toList();
    }

    private Map<Long, List<Passage>> passagesOf(Collection<Long> novelIds) {
        Map<Long, List<Passage>> byNovel = new HashMap<>();
        jdbc.sql("SELECT * FROM novel_passage WHERE novel_id IN (:ids) ORDER BY novel_id, passage_order")
                .param("ids", novelIds)
                .query((rs, rowNum) -> {
                    byNovel.computeIfAbsent(rs.getLong("novel_id"), id -> new ArrayList<>()).add(new Passage(
                            rs.getLong("id"), rs.getInt("passage_order"), rs.getLong("contributor_id"),
                            rs.getString("body"), rs.getObject("created_at", LocalDateTime.class)));
                    return rowNum;
                })
                .list();
        return byNovel;
    }

    private static Row row(ResultSet rs, int rowNum) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("anthology_id"), rs.getString("title"), rs.getLong("starter_id"),
                rs.getObject("partner_id", Long.class), NovelStatus.valueOf(rs.getString("status")),
                rs.getObject("end_proposed_by", Long.class), rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("finished_at", LocalDateTime.class));
    }

    private record Row(Long id, Long anthologyId, String title, Long starterId, Long partnerId, NovelStatus status,
                       Long endProposedBy, LocalDateTime createdAt, LocalDateTime finishedAt) {

        Novel toNovel(List<Passage> passages) {
            return new Novel(id, anthologyId, title, starterId, partnerId, status, endProposedBy, createdAt,
                    finishedAt, passages);
        }
    }
}
