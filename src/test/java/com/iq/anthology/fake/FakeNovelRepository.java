package com.iq.anthology.fake;

import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.NovelRepository;
import com.iq.anthology.novel.Passage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/** 사본을 돌려준다. 저장을 빠뜨리면 다시 읽었을 때 바뀐 것이 없다. */
public class FakeNovelRepository implements NovelRepository {

    private final Map<Long, Novel> rows = new LinkedHashMap<>();
    private final AtomicLong ids = new AtomicLong(1);
    private final AtomicLong passageIds = new AtomicLong(100);

    @Override
    public Novel save(Novel novel) {
        novel.assignId(ids.getAndIncrement());
        novel.passages().forEach(passage -> passage.assignId(passageIds.getAndIncrement()));
        rows.put(novel.id(), copy(novel, novel.passages()));
        return novel;
    }

    @Override
    public Passage addPassage(Long novelId, Passage passage) {
        passage.assignId(passageIds.getAndIncrement());
        Novel stored = rows.get(novelId);
        List<Passage> passages = new ArrayList<>(stored.passages());
        if (passages.stream().anyMatch(each -> each.order() == passage.order())) {
            throw new IllegalStateException("같은 차례의 대목이 이미 있다");
        }
        passages.add(copy(passage));
        rows.put(novelId, copy(stored, passages));
        return passage;
    }

    @Override
    public void updatePassage(Passage passage) {
        rows.replaceAll((id, novel) -> copy(novel, novel.passages().stream()
                .map(each -> each.id().equals(passage.id()) ? copy(passage) : each).toList()));
    }

    @Override
    public void updateState(Novel novel) {
        rows.put(novel.id(), copy(novel, rows.get(novel.id()).passages()));
    }

    @Override
    public List<Novel> findByAnthologyId(Long anthologyId) {
        return rows.values().stream().filter(novel -> novel.anthologyId().equals(anthologyId))
                .sorted(Comparator.comparing(Novel::id).reversed())
                .map(novel -> copy(novel, novel.passages())).toList();
    }

    @Override
    public Optional<Novel> findById(Long novelId) {
        return Optional.ofNullable(rows.get(novelId)).map(novel -> copy(novel, novel.passages()));
    }

    @Override
    public Optional<Novel> lockById(Long novelId) {
        return findById(novelId);
    }

    @Override
    public int deleteByWriter(Long contributorId) {
        int before = rows.size();
        rows.values().removeIf(novel -> novel.isWriter(contributorId));
        return before - rows.size();
    }

    private static Novel copy(Novel novel, List<Passage> passages) {
        return new Novel(novel.id(), novel.anthologyId(), novel.title(), novel.starterId(), novel.partnerId(),
                novel.status(), novel.endProposedBy(), novel.createdAt(), novel.finishedAt(),
                passages.stream().map(FakeNovelRepository::copy).toList());
    }

    private static Passage copy(Passage passage) {
        return new Passage(passage.id(), passage.order(), passage.contributorId(), passage.body(),
                passage.createdAt());
    }
}
