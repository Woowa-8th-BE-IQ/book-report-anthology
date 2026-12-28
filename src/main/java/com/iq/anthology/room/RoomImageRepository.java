package com.iq.anthology.room;

import java.util.Optional;

public interface RoomImageRepository {

    RoomImage save(RoomImage image);

    /** 이 문집의 사진 한 장. 다른 문집의 사진이면 비어 있다. */
    Optional<RoomImage> find(Long anthologyId, Long imageId);

    int countByAnthology(Long anthologyId);

    /** 보관 중인 모든 사진의 크기 합. */
    long totalBytes();

    void delete(Long imageId);

    void deleteByContributor(Long contributorId);
}
