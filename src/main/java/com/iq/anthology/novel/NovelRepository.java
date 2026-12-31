package com.iq.anthology.novel;

import java.util.List;
import java.util.Optional;

public interface NovelRepository {

    /** 소설과 첫 대목을 함께 저장한다. */
    Novel save(Novel novel);

    Passage addPassage(Long novelId, Passage passage);

    void updatePassage(Passage passage);

    /** 짝·상태·끝내자는 말·완결 시각을 저장한다. */
    void updateState(Novel novel);

    List<Novel> findByAnthologyId(Long anthologyId);

    Optional<Novel> findById(Long novelId);

    /** 차례가 겹치지 않게 소설을 잠그고 읽는다. */
    Optional<Novel> lockById(Long novelId);

    /** 이 사람이 쓰던 소설을 모두 지운다(문집에서 나가거나 내보내질 때). 지운 소설 수를 돌려준다. */
    int deleteByWriter(Long contributorId);
}
