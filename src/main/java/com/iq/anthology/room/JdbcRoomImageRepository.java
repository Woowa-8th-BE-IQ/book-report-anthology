package com.iq.anthology.room;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomImageRepository implements RoomImageRepository {

    private final JdbcClient jdbc;

    public JdbcRoomImageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public RoomImage save(RoomImage image) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO room_image (anthology_id, contributor_id, content, byte_size, width, height, created_at)
                        VALUES (:anthologyId, :contributorId, :content, :byteSize, :width, :height, :createdAt)
                        """)
                .param("anthologyId", image.anthologyId())
                .param("contributorId", image.contributorId())
                .param("content", image.content())
                .param("byteSize", image.content().length)
                .param("width", image.width())
                .param("height", image.height())
                .param("createdAt", image.createdAt())
                .update(keyHolder, "id");
        image.assignId(keyHolder.getKeyAs(Long.class));
        return image;
    }

    @Override
    public Optional<RoomImage> find(Long anthologyId, Long imageId) {
        return jdbc.sql("SELECT * FROM room_image WHERE id = :id AND anthology_id = :anthologyId")
                .param("id", imageId)
                .param("anthologyId", anthologyId)
                .query((rs, rowNum) -> new RoomImage(rs.getLong("id"), rs.getLong("anthology_id"),
                        rs.getLong("contributor_id"), rs.getBytes("content"), rs.getInt("width"), rs.getInt("height"),
                        rs.getObject("created_at", LocalDateTime.class)))
                .optional();
    }

    @Override
    public int countByAnthology(Long anthologyId) {
        return jdbc.sql("SELECT COUNT(*) FROM room_image WHERE anthology_id = :anthologyId")
                .param("anthologyId", anthologyId)
                .query(Integer.class)
                .single();
    }

    @Override
    public long totalBytes() {
        return jdbc.sql("SELECT COALESCE(SUM(byte_size), 0) FROM room_image").query(Long.class).single();
    }

    @Override
    public void delete(Long imageId) {
        jdbc.sql("DELETE FROM room_image WHERE id = :id").param("id", imageId).update();
    }

    @Override
    public void deleteByContributor(Long contributorId) {
        jdbc.sql("DELETE FROM room_image WHERE contributor_id = :contributorId")
                .param("contributorId", contributorId)
                .update();
    }
}
