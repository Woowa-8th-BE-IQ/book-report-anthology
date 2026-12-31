package com.iq.anthology.web;

import com.iq.anthology.anthology.Anthology;
import com.iq.anthology.anthology.Contributor;
import com.iq.anthology.novel.Novel;
import com.iq.anthology.novel.Passage;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/** 소설 화면에 그릴 것. 누가 쓸 차례인지, 내가 무엇을 할 수 있는지를 화면이 묻지 않게 미리 정리한다. */
public record NovelView(Anthology anthology, Contributor me, Novel novel) {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy년 M월 d일");

    public Long id() {
        return novel.id();
    }

    /** 소설의 지금 모습을 한 줄로. 화면이 이 값이 달라졌는지 가끔 물어본다. */
    public String mark() {
        return NovelController.mark(novel);
    }

    public String title() {
        return novel.title();
    }

    /** "가람 × 나래". 짝이 아직 없으면 "가람 × ?". */
    public String authors() {
        return name(novel.starterId()) + " × " + (novel.partnerId() == null ? "?" : name(novel.partnerId()));
    }

    public List<Part> parts() {
        return novel.passages().stream().map(passage -> new Part(passage.id(), passage.order(), passage.body(),
                name(passage.contributorId()), passage.isWrittenBy(novel.starterId()) ? "a" : "b",
                passage.isWrittenBy(me.id()))).toList();
    }

    public int passageCount() {
        return novel.passages().size();
    }

    public int letters() {
        return novel.passages().stream().mapToInt(passage -> passage.body().codePointCount(0, passage.body().length()))
                .sum();
    }

    public boolean finished() {
        return novel.isFinished();
    }

    public String finishedOn() {
        return novel.finishedAt() == null ? null : novel.finishedAt().format(DAY);
    }

    public boolean writer() {
        return novel.isWriter(me.id());
    }

    /** 지금 내가 이어 쓸 수 있다. */
    public boolean myTurn() {
        return novel.canContinue(me);
    }

    /** 방금 쓴 대목을 고칠 수 있다. */
    public boolean canRevise() {
        return novel.canRevise(me);
    }

    public Passage last() {
        return novel.last();
    }

    /** 다음에 쓸 사람의 이름. 짝이 아직 없으면 비어 있다. */
    public String waitingFor() {
        return novel.nextWriterId().map(this::name).orElse(null);
    }

    /** 짝이 아직 없다(처음 이어 쓰는 사람이 짝이 된다). */
    public boolean partnerOpen() {
        return novel.partnerId() == null;
    }

    public boolean endProposedByMe() {
        return me.id().equals(novel.endProposedBy());
    }

    public boolean endProposedByOther() {
        return novel.endProposedBy() != null && !endProposedByMe() && writer();
    }

    public String endProposer() {
        return novel.endProposedBy() == null ? null : name(novel.endProposedBy());
    }

    /** 끝내자고 말할 수 있다(둘이 한 번씩은 썼고, 아직 아무도 말하지 않았다). */
    public boolean canProposeEnd() {
        return writer() && !finished() && novel.partnerId() != null && novel.endProposedBy() == null
                && passageCount() >= Novel.MIN_PASSAGES_TO_END;
    }

    /** 목록에 붙일 한마디: 내 차례, 상대 차례, 완결. */
    public String state() {
        if (finished()) {
            return "완결";
        }
        if (endProposedByOther()) {
            return "끝낼지 답할 차례";
        }
        if (myTurn()) {
            return partnerOpen() && !writer() ? "이어 쓰면 짝이 돼요" : "내 차례";
        }
        return Optional.ofNullable(waitingFor()).map(name -> name + "님 차례").orElse("짝을 기다리는 중");
    }

    /** 목록에서 눈에 띄게 할지(내가 뭔가 할 차례). */
    public boolean calls() {
        return !finished() && (myTurn() && writer() || endProposedByOther());
    }

    /** 목록의 맛보기: 첫 대목의 앞부분. */
    public String opening() {
        String flat = novel.passages().getFirst().body().strip().replaceAll("\\s+", " ");
        int[] points = flat.codePoints().toArray();
        return points.length <= 90 ? flat : new String(points, 0, 90) + "…";
    }

    private String name(Long contributorId) {
        return anthology.contributors().stream().filter(each -> each.id().equals(contributorId)).findFirst()
                .map(Contributor::nickname).orElse("떠난 사람");
    }

    /** 한 대목. side는 시작한 사람이 a, 짝이 b(색을 달리한다). */
    public record Part(Long id, int order, String body, String writer, String side, boolean mine) {
    }
}
